# -*- coding: utf-8 -*-
"""Demu 刷步 - 快捷指令（iOS Shortcuts）专用接口

为什么单独一套接口：
1. 快捷指令是纯 HTTP 客户端，读 JSON、拼 Authorization 头都要额外 action，
   所以这里只返回**纯文本**，第一行固定以「成功」/「失败」开头，快捷指令用
   文本包含判断即可分支，一个 action 搞定。
2. 旧版快捷指令把「API 地址 / 版本号 / 故障公告」藏在飞书文档第 52、53 行里按
   行号读取，改一次排版就全断。这里统一走 /api/shortcut/status，
   公告改成改一个 JSON 文件，不用动快捷指令、不用重新发 iCloud 链接。
3. JWT 只有 7 天，塞进快捷指令每周都要重登。这里另外签发一份**长期快捷指令令牌**
   （只存 sha256 摘要，可吊销），在 /shortcut/ 页面用 Demu 账户换取，
   粘贴一次即可长期使用。
"""
import hashlib
import json
import os
import random
import secrets
import threading
import time
from datetime import date, timedelta, timezone

from app.tzutil import day_start_utc, today_cst, today_cst_str, to_cst_date
from urllib.parse import unquote
from pathlib import Path
from typing import Annotated, Optional

import requests
from fastapi import APIRouter, Depends, Query, Request
from pydantic import BaseModel
from fastapi.responses import PlainTextResponse
from sqlalchemy.orm import Session

from app.billing import (FREE_CREDIT, FREE_DAYS, FREE_REQUESTS, FORCE_REBIND_FEE, balance,
                         bind_check_and_charge, force_rebind_check_and_charge, paid_credit,
                         release_request, reserve_request, request_due, settle_request)
from app.config import BASE_DIR, MAX_STEPS, MIN_STEPS
from app.database import (AccountDailyUsage, AppConfig, PointLog, ShortcutToken,
                         StepLog, ZeppAccount, utcnow)
from app.deps import CurrentUser, get_current_user, get_db
from app.security import decrypt_zepp_secret, encrypt_zepp_secret, zepp_fingerprint
from app.zepp_client import submit_steps as _submit, verify_zepp
from demu_auth.security import decode_token, mask_account
from app.timeutil import bj_iso

router = APIRouter(prefix="/api/shortcut", tags=["shortcut"])

STATUS_FILE = Path(BASE_DIR).parent / "data" / "shortcut_status.json"

DEFAULT_STATUS = {
    "service": "ok",              # ok / degraded / down
    "version": "0.6.9-beta",
    "notice": "",                 # 多行公告，degraded/down 时展示给用户
    "update_url": "",             # 有新版本时引导用户打开的链接
    "updated_at": "",
}


# ---------- 防滥用：进程内限速 + 同账号冷却 ----------
_RATE: dict[str, list[float]] = {}
_RATE_LOCK = threading.Lock()
_COOLDOWN: dict[int, float] = {}
_COOLDOWN_LOCK = threading.Lock()
RUN_COOLDOWN = 30          # 同一 Zepp Life 账号两次刷步至少间隔（秒），防并发轰炸把号刷封
TOKEN_DAYS = 180           # 快捷指令令牌有效期（到期提示重新获取）


def _rate_ok(key: str, limit: int, window: int) -> bool:
    """滑动窗口限速：window 秒内同一 key 最多 limit 次"""
    now = time.time()
    with _RATE_LOCK:
        hits = [x for x in _RATE.get(key, []) if now - x < window]
        if len(hits) >= limit:
            _RATE[key] = hits
            return False
        hits.append(now)
        _RATE[key] = hits
        return True


def _cooldown_left(account_id: int) -> int:
    with _COOLDOWN_LOCK:
        left = int(RUN_COOLDOWN - (time.time() - _COOLDOWN.get(account_id, 0)))
    return left if left > 0 else 0


def _mark_run(account_id: int) -> None:
    with _COOLDOWN_LOCK:
        _COOLDOWN[account_id] = time.time()


def _client_ip(request: Request) -> str:
    fwd = request.headers.get("x-forwarded-for", "")
    return fwd.split(",")[0].strip() if fwd else (request.client.host if request.client else "?")


def _text(msg: str, status: int = 200) -> PlainTextResponse:
    """纯文本响应：快捷指令「显示结果」直接可读，不用解析 JSON。

    这里故意全部返回 200（含失败）：iOS 快捷指令默认「不允许错误」，4xx 会弹英文系统错误、
    看不到中文原因；所以失败也走 200 + 「[失败]」开头的文本，由快捷指令判断「包含 失败」后提示并停止，
展示前再把 [成功]/[失败] 这行识别语替换掉。
    """
    return PlainTextResponse(msg, status_code=status, media_type="text/plain; charset=utf-8")


def _safe_label(acc) -> str:
    """安全取显示名：解密失败（换了 DEMU_ZEPP_ENC_KEY / 库里是旧密文）时不要炸成 500。"""
    if acc.note:
        return acc.note
    try:
        return mask_account(decrypt_zepp_secret(acc.zepp_user))
    except Exception:
        return f"账号 {acc.id}（凭据无法解密，请重新绑定）"


RANDOM_DEFAULT = (18000, 25000)   # 与网页端 / APP 同一套默认随机区间


def _parse_range(vmin, vmax) -> tuple[int, int, str]:
    """解析随机区间：不传就用默认；越界或反了就报错（快捷指令里没有前端校验）"""
    try:
        lo = int(vmin) if vmin not in (None, "", 0) else RANDOM_DEFAULT[0]
        hi = int(vmax) if vmax not in (None, "", 0) else RANDOM_DEFAULT[1]
    except (TypeError, ValueError):
        return 0, 0, "[失败]\n随机范围必须为数字"
    if not (MIN_STEPS <= lo <= MAX_STEPS) or not (MIN_STEPS <= hi <= MAX_STEPS):
        return 0, 0, f"[失败]\n随机范围必须在 {MIN_STEPS:,} ~ {MAX_STEPS:,} 步之间"
    if lo > hi:
        return 0, 0, "[失败]\n随机范围下限不能大于上限"
    return lo, hi, ""


def _load_status() -> dict:
    data = dict(DEFAULT_STATUS)
    try:
        if STATUS_FILE.exists():
            data.update(json.loads(STATUS_FILE.read_text(encoding="utf-8")))
    except Exception:
        pass
    data["min_steps"] = int(data.get("min_steps") or MIN_STEPS)
    data["max_steps"] = int(data.get("max_steps") or MAX_STEPS)
    return data


def _hash(raw: str) -> str:
    return hashlib.sha256(raw.encode("utf-8")).hexdigest()


def _looks_like_token(raw: str) -> bool:
    """粗筛令牌格式：真令牌是 token_urlsafe(24) 或 JWT，全为 ASCII 可见字符。

    「[失败] 账号或密码错误」这类被快捷指令误存进 DemuToken.txt 的报错文本，
    含全角竖线/中文，必然不通过 —— 提前拦住，避免后续每个接口都回一句看不懂的「令牌无效」。
    """
    if not (16 <= len(raw) <= 4096):
        return False
    return all(33 <= ord(c) <= 126 for c in raw)


def _resolve_user(request: Request, token: Optional[str], db: Session):
    """鉴权：先按长期快捷指令令牌查库，再退回 JWT。

    路径：?token=xxx（快捷指令最省 action） → Authorization: Bearer xxx。
    """
    raw = (token or "").strip()
    if not raw:
        auth = request.headers.get("Authorization", "")
        if auth.startswith("Bearer "):
            raw = auth.removeprefix("Bearer ").strip()
    if not raw:
        return None, "[失败]\n请求未携带令牌，请先在快捷指令中登录"

    if not _looks_like_token(raw):
        return None, (
            "[失败]\n本地保存的内容不是令牌，请删除 Shortcuts/DemuToken.txt 后重新运行"
        )

    row = (
        db.query(ShortcutToken)
        .filter(ShortcutToken.token_hash == _hash(raw), ShortcutToken.revoked.is_(False))
        .first()
    )
    if row:
        created = row.created_at
        if created is not None:
            age_days = (utcnow() - created.replace(tzinfo=created.tzinfo or utcnow().tzinfo)).days
            if age_days > TOKEN_DAYS:
                return None, f"[失败]\n令牌已过期（有效期 {TOKEN_DAYS} 天），请访问 step.handemu.com/shortcut/ 获取新令牌"
        row.last_used_at = utcnow()
        db.commit()
        return row.user_id, None

    payload = decode_token(raw)  # 兼容直接用 7 天 JWT 调（网页自测用）
    if not payload:
        return None, "[失败]\n令牌无效，请访问 step.handemu.com/shortcut/ 重新获取"
    try:
        uid = int(payload.get("sub", 0))
    except (TypeError, ValueError):
        return None, "[失败]\n令牌校验失败，请重新登录"
    if uid <= 0:
        return None, "[失败]\n令牌校验失败，请重新登录"
    return uid, None


# ---------- 令牌管理（网页用，Bearer JWT） ----------

ACCOUNT_BASE = os.getenv("DEMU_ACCOUNT_BASE", "https://account.handemu.com")


def _mint(db: Session, user_id: int, label: str = "iOS 快捷指令") -> str:
    """签发一条长期快捷指令令牌（只存 sha256 摘要）。"""
    raw = secrets.token_urlsafe(24)
    db.add(ShortcutToken(user_id=user_id, token_hash=_hash(raw), label=label))
    db.commit()
    return raw


async def _params(request: Request) -> dict:
    """三种传参都认：JSON 体 / urlencoded 表单体 / URL 上的 query。

    原因：iOS 快捷指令里「请求体 JSON」要逐行填键值，很多人会卡住；
    所以这几个接口允许把参数直接拼在 URL 上（请求体留空），或改用「表单」。
    表单体自己解析，不依赖 python-multipart。
    """
    data: dict = {}
    ctype = (request.headers.get("content-type") or "").lower()
    try:
        raw = await request.body()
    except Exception:
        raw = b""
    try:
        if "application/json" in ctype and raw:
            body = json.loads(raw.decode("utf-8", "ignore") or "{}")
            if isinstance(body, dict):
                data.update(body)
        elif ("urlencoded" in ctype or "form-data" in ctype) and raw:
            text = raw.decode("utf-8", "ignore")
            for part in text.split("&"):
                if not part:
                    continue
                k, _, v = part.partition("=")
                data[unquote(k.replace("+", " "))] = unquote(v.replace("+", " "))
    except Exception:
        pass
    for k, v in request.query_params.items():
        if not data.get(k):
            data[k] = v
    return data


class ShortcutLoginIn(BaseModel):
    identifier: str
    password: str
    label: str = "iOS 快捷指令"


@router.post("/login")
async def shortcut_login(request: Request, db: Session = Depends(get_db)):
    """快捷指令内直接登录：邮箱/用户名 + 密码 → 长期令牌（纯文本）。

    存在的意义：用户不必再去网页登录、复制、粘贴令牌。
    快捷指令把登录结果（这串 ds_ 开头的令牌）存到自己的文件里，下次直接复用；
    只有返回 `[失败]`（令牌失效）时才需要重新登录。
    """
    if not _rate_ok("login:" + _client_ip(request), 8, 600):
        return _text("[失败]\n操作过于频繁，请 10 分钟后重试")
    p = await _params(request)
    identifier = (p.get("identifier") or p.get("email") or "").strip()
    password = p.get("password") or ""
    label = p.get("label") or "iOS 快捷指令"
    if not identifier or not password:
        return _text("[失败]\n账号和密码均为必填项")
    try:
        resp = requests.post(
            f"{ACCOUNT_BASE}/api/auth/login",
            json={"identifier": identifier, "password": password},
            timeout=12,
        )
    except Exception as exc:
        return _text(f"[失败]\n无法连接账号服务（{type(exc).__name__}），请稍后重试")
    if resp.status_code != 200:
        detail = ""
        try:
            detail = (resp.json().get("detail") or resp.json().get("message") or "")
        except Exception:
            pass
        return _text(f"[失败]\n{detail or '账号或密码错误'}，本次未消耗额度")

    try:
        jwt = (resp.json() or {}).get("token") or ""
    except Exception:
        jwt = ""
    payload = decode_token(jwt) if jwt else None
    try:
        uid = int((payload or {}).get("sub", 0))
    except (TypeError, ValueError):
        uid = 0
    if uid <= 0:
        return _text("[失败]\n认证通过但未返回账户信息，请重试")

    return _text(_mint(db, uid, label[:40]))


@router.post("/token")
async def create_token(request: Request, user: CurrentUser = Depends(get_current_user), db: Session = Depends(get_db)):
    """网页端：JWT 登录后签发一条长期快捷指令令牌，可选带标签区分设备/指令。"""
    p = await _params(request)
    label = (p.get("label") or "iOS 快捷指令").strip()[:64] or "iOS 快捷指令"
    raw = _mint(db, user.id, label)
    row = db.query(ShortcutToken).filter(ShortcutToken.token_hash == _hash(raw)).first()
    return {
        "token": raw,
        "label": label,
        "created_at": bj_iso(row.created_at) if row else None,
    }


@router.get("/token")
def list_tokens(user: CurrentUser = Depends(get_current_user), db: Session = Depends(get_db)):
    rows = (
        db.query(ShortcutToken)
        .filter(ShortcutToken.user_id == user.id, ShortcutToken.revoked.is_(False))
        .order_by(ShortcutToken.id.desc())
        .all()
    )
    return {"items": [
        {
            "id": r.id,
            "label": r.label,
            "created_at": bj_iso(r.created_at),
            "last_used_at": bj_iso(r.last_used_at),
        }
        for r in rows
    ]}


@router.delete("/token/{token_id}")
def revoke_token(token_id: int, user: CurrentUser = Depends(get_current_user), db: Session = Depends(get_db)):
    row = db.query(ShortcutToken).filter(
        ShortcutToken.id == token_id, ShortcutToken.user_id == user.id).first()
    if not row:
        return {"ok": False, "detail": "令牌不存在"}
    row.revoked = True
    db.commit()
    return {"ok": True}


# ---------- 状态 / 账号 / 刷步（快捷指令用，纯文本） ----------

@router.get("/status")
def status(request: Request):
    """服务状态 / 版本 / 公告 / 端点（无需鉴权）。

    改公告只需改服务器上的 data/shortcut_status.json，后端实时读取，
    不用重建镜像，也不用动快捷指令。

    `endpoint` 是「端点下发」——快捷指令只把入口域名写死一次，真正的 API
    根地址从这里取。以后换域名/换机器只改服务端（或环境变量
    PUBLIC_BASE_URL），快捷指令一个字符都不用动。
    """
    data = _load_status()
    # Caddy 是 TLS 终点，后端看到的是 http，这里按转发头还原真实协议/主机
    scheme = (request.headers.get("x-forwarded-proto") or request.url.scheme).split(",")[0].strip()
    host = (request.headers.get("x-forwarded-host")
            or request.headers.get("host") or request.url.netloc)
    base = (os.getenv("PUBLIC_BASE_URL") or f"{scheme}://{host}").rstrip("/")
    data["endpoint"] = base
    data["accounts_url"] = f"{base}/api/shortcut/accounts"
    data["run_url"] = f"{base}/api/shortcut/run"
    return data


@router.get("/accounts")
def accounts(request: Request, token: Optional[str] = Query(default=None), db: Session = Depends(get_db)):
    """账号清单，给快捷指令做「从列表选择」：每行 `id|名称`，首行固定 `all|全部账号`。"""
    uid, err = _resolve_user(request, token, db)
    if err:
        return _text(err)
    rows = db.query(ZeppAccount).filter(ZeppAccount.user_id == uid).order_by(ZeppAccount.id).all()
    if not rows:
        return _text("[失败]\n尚未绑定 Zepp Life 账号，请先在 App 或网页中添加")
    lines = ["all|全部账号"]
    for r in rows:
        label = _safe_label(r)
        lines.append(f"{r.id}|{label}")
    return _text("\n".join(lines))


@router.get("/settings")
def get_settings(
    request: Request,
    token: Optional[str] = Query(default=None),
    account: Optional[str] = Query(default=None),
    db: Session = Depends(get_db),
):
    """查看账号当前设置：`id|名称|下限|上限`。带 account=id 则只回一条。"""
    uid, err = _resolve_user(request, token, db)
    if err:
        return _text(err)
    rows = db.query(ZeppAccount).filter(ZeppAccount.user_id == uid).order_by(ZeppAccount.id).all()
    if account and account.strip() not in ("", "all"):
        ids = {int(x) for x in account.replace("，", ",").split(",") if x.strip().isdigit()}
        rows = [r for r in rows if r.id in ids]
    if not rows:
        return _text("[失败]\n未找到指定账号，请核对账号 ID 或使用「全部账号」")
    lines = []
    for r in rows:
        label = _safe_label(r)
        lines.append(f"{r.id}|{label}|{r.random_min}|{r.random_max}")
    return _text("\n".join(lines))


@router.post("/settings")
async def set_settings(
    request: Request,
    token: Optional[str] = Query(default=None),
    db: Session = Depends(get_db),
):
    """保存刷步设置到服务端（随机区间 / 备注）——快捷指令里改完，网页和 APP 立刻能看到同一份。"""
    uid, err = _resolve_user(request, token, db)
    if err:
        return _text(err)
    p = await _params(request)

    account_id = p.get("account_id") or p.get("account") or ""
    if str(account_id).strip() in ("", "all"):
        return _text("[失败]\n缺少 account 参数，请先调用 /accounts 获取账号列表")
    try:
        aid = int(str(account_id).strip())
    except ValueError:
        return _text("[失败]\n账号 ID 必须为数字")
    acc = db.query(ZeppAccount).filter(ZeppAccount.id == aid, ZeppAccount.user_id == uid).first()
    if acc is None:
        return _text("[失败]\n账号不存在，或不属于当前账户")

    has_range = p.get("random_min") not in (None, "") or p.get("random_max") not in (None, "")
    if has_range:
        lo, hi, err2 = _parse_range(p.get("random_min"), p.get("random_max"))
        if err2:
            return _text(err2)
        acc.random_min, acc.random_max = lo, hi
    note = (p.get("note") or "").strip()
    if note:
        acc.note = note[:64]
    db.commit()

    label = _safe_label(acc)
    return _text(
        f"[成功]\n账号 {label} 设置已保存\n"
        f"随机 {acc.random_min}~{acc.random_max} 步｜网页和 APP 已同步"
    )


@router.get("/run")
def run(
    request: Request,
    token: Optional[str] = Query(default=None),
    account: str = Query(default="all"),
    mode: str = Query(default="fixed"),
    steps: Optional[int] = Query(default=None),
    db: Session = Depends(get_db),
) -> PlainTextResponse:
    """刷步。account=all 或账号 id（多个用逗号），mode=fixed|random。"""
    uid, err = _resolve_user(request, token, db)
    if err:
        return _text(err)

    st = _load_status()
    if st.get("service") == "down":
        return _text(f"[失败]\n服务维护中：{st.get('notice') or '请稍后重试'}")

    if mode not in ("fixed", "random"):
        return _text("[失败]\nmode 仅支持 fixed（固定）与 random（随机）")
    if mode == "fixed" and steps is None:
        return _text("[失败]\n固定模式缺少 steps 参数")
    if steps is not None and not (MIN_STEPS <= steps <= MAX_STEPS):
        return _text(f"[失败]\n步数必须在 {MIN_STEPS:,} ~ {MAX_STEPS:,} 之间")

    rows = db.query(ZeppAccount).filter(ZeppAccount.user_id == uid).order_by(ZeppAccount.id).all()
    if account.strip() != "all":
        ids = {int(x) for x in account.replace("，", ",").split(",") if x.strip().isdigit()}
        rows = [r for r in rows if r.id in ids]
    if not rows:
        return _text("[失败]\n未匹配到账号，请先在 App 或网页绑定 Zepp Life 账号")

    results, ok_count = [], 0
    for acc in rows:
        label = _safe_label(acc)
        # 区间可能为 NULL（早期库/手工写入的行），先兜底再算，别让 randint 把整个请求打成 500
        lo = acc.random_min or RANDOM_DEFAULT[0]
        hi = acc.random_max or RANDOM_DEFAULT[1]
        if lo > hi:
            lo, hi = hi, lo
        plan = random.randint(lo, hi) if mode == "random" else steps

        # 同账号冷却：30 秒内重复刷会被 Zepp 判异常，也能挡住并发轰炸
        left = _cooldown_left(acc.id)
        if left > 0:
            results.append(f"{label}：刚刷过，{left} 秒后再点")
            continue

        # 占位 + 预扣（并发安全：先原子计次并落盘，再按新次数算费）
        ok_bill, bill_msg, due = reserve_request(db, uid, acc.id)
        if not ok_bill:
            results.append(f"{label}：{bill_msg}")
            continue
        _mark_run(acc.id)

        try:
            zepp_user = decrypt_zepp_secret(acc.zepp_user)
            zepp_password = decrypt_zepp_secret(acc.zepp_password)
            msg, ok = _submit(zepp_user, zepp_password, plan)
        except Exception as exc:
            msg, ok = f"刷步调用异常：{type(exc).__name__}", False

        if ok:
            ok_count += 1
            results.append(f"- {label} {plan:,} 步")
        else:
            release_request(db, uid, acc.id, due)   # 失败退次退分
            results.append(f"- {label}：{msg[:120]}（本次未扣费）")

        db.add(StepLog(
            user_id=uid,
            account_id=acc.id,
            account_label=label,
            account_name=(acc.note or None),
            steps=plan,
            success=ok,
            source="shortcut",
            message=msg[:500],
        ))
        if ok:
            from app.trial_guard import settle_deferred
            settle_deferred(db, uid)
    db.commit()

    total = len(rows)
    bal = balance(db, uid)
    if ok_count == total:
        head = (f"[成功]\n刷步完成，余额 {bal} 积分" if total == 1
                else f"[成功]\n{total} 个账号刷步完成，余额 {bal} 积分")
    elif ok_count == 0:
        head = f"[失败]\n全部账号刷步失败，余额 {bal} 积分，本次未扣费"
    else:
        head = f"[成功]\n{ok_count}/{total} 个账号刷步完成，余额 {bal} 积分，失败部分未扣费"
    tail = f"\n服务提示：{st['notice']}" if st.get("service") == "degraded" and st.get("notice") else ""
    return _text("\n".join([head, *results]) + tail)


# ---------- 查积分 / 查记录（快捷指令里直接看，不用开网页） ----------

@router.get("/me")
def me(request: Request, token: Optional[str] = Query(default=None), db: Session = Depends(get_db)):
    """账户概览：余额、今日用量与额度、账号数、令牌到期、今日消耗。纯文本。"""
    uid, err = _resolve_user(request, token, db)
    if err:
        return _text(err)

    today = today_cst_str()
    bal = balance(db, uid)
    accts = db.query(ZeppAccount).filter(ZeppAccount.user_id == uid).all()
    usages = (
        db.query(AccountDailyUsage)
        .filter(AccountDailyUsage.date == today, AccountDailyUsage.account_id.in_([a.id for a in accts] or [0]))
        .all()
    )
    used = sum(u.count for u in usages)
    today_cost = -sum(
        p.delta for p in db.query(PointLog).filter(PointLog.user_id == uid).all()
        if p.delta < 0 and p.created_at is not None and to_cst_date(p.created_at) == today_cst()
    )
    lines = [
        f"[成功]\n余额：{bal} 积分，账号数：{len(accts)}",
        f"今日合计：{used} 次，消耗：{today_cost} 积分，额度按每个账号各 {FREE_REQUESTS} 次计算",
    ]
    for a in accts:
        u = next((x for x in usages if x.account_id == a.id), None)
        cnt = u.count if u else 0
        label = _safe_label(a)
        left_credit = max(0, FREE_CREDIT - paid_credit(db, a.id))
        extra = f"，免日费还差 {left_credit} 积分" if left_credit > 0 else "，已免日费"
        lines.append(f"- {label}：今日 {cnt}/{FREE_REQUESTS} 次{extra}")
    tok = (
        db.query(ShortcutToken)
        .filter(ShortcutToken.user_id == uid, ShortcutToken.revoked.is_(False))
        .order_by(ShortcutToken.id.desc())
        .first()
    )
    if tok and tok.created_at is not None:
        expire = tok.created_at.replace(tzinfo=None) + timedelta(days=TOKEN_DAYS)
        lines.append(f"- 令牌：{tok.label or '未命名'}，有效期至 {expire.strftime('%Y-%m-%d')}")
    return _text("\n".join(lines))


@router.get("/logs")
def logs(
    request: Request,
    token: Optional[str] = Query(default=None),
    limit: int = Query(default=10),
    db: Session = Depends(get_db),
):
    """最近刷步记录：`MM-DD HH:MM 主号 23,690 步` / `... × 失败原因`。纯文本。"""
    uid, err = _resolve_user(request, token, db)
    if err:
        return _text(err)
    limit = max(1, min(int(limit or 10), 50))
    rows = (
        db.query(StepLog)
        .filter(StepLog.user_id == uid, StepLog.source == "shortcut")
        .order_by(StepLog.id.desc())
        .limit(limit)
        .all()
    )
    if not rows:
        return _text("[成功]\n暂无刷步记录，运行快捷指令即可开始")
    lines = [f"[成功]\n最近 {len(rows)} 条记录"]
    for r in rows:
        ts = (r.created_at.strftime("%m-%d %H:%M") if r.created_at else "?")
        if r.success:
            lines.append(f"- {ts} {r.account_label or '账号'} {r.steps:,} 步")
        else:
            lines.append(f"- {ts} {r.account_label or '账号'}：{(r.message or '失败原因未记录')[:40]}")
    bal = balance(db, uid)
    lines.append(f"余额：{bal} 积分")
    return _text("\n".join(lines))


# ---------- 快捷指令内注册 / 绑定 Zepp Life 账号（让新用户全程不用开网页） ----------

class SignupSendIn(BaseModel):
    email: str


class SignupIn(BaseModel):
    email: str
    password: str
    username: str
    code: str


class BindIn(BaseModel):
    zepp_user: str
    zepp_password: str
    note: str = ""


@router.post("/signup/send")
async def shortcut_signup_send(request: Request):
    """注册第一步：向邮箱发 6 位验证码（转发账户服务）。"""
    if not _rate_ok("signup:" + _client_ip(request), 3, 600):
        return _text("[失败]\n验证码发送过于频繁，请 10 分钟后重试")
    p = await _params(request)
    email = (p.get("email") or "").strip()
    if "@" not in email:
        return _text("[失败]\n邮箱格式不正确")
    try:
        r = requests.post(f"{ACCOUNT_BASE}/api/auth/send-code", json={"email": email}, timeout=12)
    except Exception as exc:
        return _text(f"[失败]\n验证码发送失败（{type(exc).__name__}），请稍后重试")
    if r.status_code != 200:
        try:
            detail = r.json().get("detail") or ""
        except Exception:
            detail = ""
        return _text(f"[失败]\n{detail or '验证码发送失败'}，请稍后重试")
    return _text("[成功]\n验证码已发送至邮箱，10 分钟内有效")


@router.post("/signup")
async def shortcut_signup(request: Request, db: Session = Depends(get_db)):
    """注册第二步：验证码 + 密码 + 用户名 → 直接返回长期快捷指令令牌（不用再登录）。"""
    p = await _params(request)
    email = (p.get("email") or "").strip()
    password = p.get("password") or ""
    username = (p.get("username") or "").strip().lower()
    code = (p.get("code") or "").strip()
    if not email or "@" not in email:
        return _text("[失败]\n邮箱格式不正确")
    if not password:
        return _text("[失败]\n密码不能为空")
    if not username:
        return _text("[失败]\n用户名不能为空（4-16 位小写字母、数字或下划线）")
    if not code:
        return _text("[失败]\n验证码不能为空（邮箱中的 6 位数字）")
    try:
        r = requests.post(
            f"{ACCOUNT_BASE}/api/auth/register",
            json={"email": email, "password": password,
                  "username": username, "code": code},
            timeout=15,
        )
    except Exception as exc:
        return _text(f"[失败]\n无法连接注册服务（{type(exc).__name__}），请稍后重试")
    if r.status_code not in (200, 201):
        try:
            detail = r.json().get("detail") or ""
        except Exception:
            detail = ""
        return _text(f"[失败]\n{detail or '注册失败'}")

    # 注册成功 → 立刻登录换令牌
    try:
        lg = requests.post(
            f"{ACCOUNT_BASE}/api/auth/login",
            json={"identifier": email, "password": password},
            timeout=12,
        )
        jwt = (lg.json() or {}).get("token") or ""
    except Exception:
        jwt = ""
    payload = decode_token(jwt) if jwt else None
    try:
        uid = int((payload or {}).get("sub", 0))
    except (TypeError, ValueError):
        uid = 0
    if uid <= 0:
        return _text("[失败]\n账号已注册，但自动登录失败，请使用邮箱和密码登录")
    return _text(_mint(db, uid, "iOS 快捷指令（注册）"))


@router.post("/bind")
async def shortcut_bind(
    request: Request,
    token: Optional[str] = Query(default=None),
    db: Session = Depends(get_db),
):
    """快捷指令内绑定 Zepp Life 账号（扣 5 积分）。返回首行「成功」+ 账号 id，可直接拿去刷步。"""
    uid, err = _resolve_user(request, token, db)
    if err:
        return _text(err)
    p = await _params(request)
    zepp_user = (p.get("zepp_user") or "").strip()
    zepp_password = p.get("zepp_password") or ""
    note = (p.get("note") or "").strip()
    if len(zepp_user) < 3:
        return _text("[失败]\nZepp Life 账号长度至少 3 位")
    if not zepp_password:
        return _text("[失败]\nZepp Life 密码不能为空")

    # 绑号时可顺手把随机范围定好（不传就按网页端同一套默认值 18000~25000）
    lo, hi, range_err = _parse_range(p.get("random_min"), p.get("random_max"))
    if range_err:
        return _text(range_err)

    # 一个 Zepp 账号只能绑在一个 Demu 账户下：先查归属，再验证凭据、扣费
    fp = zepp_fingerprint(zepp_user)
    mine = db.query(ZeppAccount).filter(ZeppAccount.user_id == uid,
                                        ZeppAccount.zepp_fp == fp).first()
    if mine is not None:
        return _text("[失败]\n这个 Zepp Life 账号你已经绑定过了，不用重复添加")
    other = db.query(ZeppAccount).filter(ZeppAccount.zepp_fp == fp,
                                         ZeppAccount.user_id != uid).first()
    force = str(p.get("force_rebind") or "").strip().lower() in ("1", "true", "yes", "on")
    if other is not None and not force:
        from app.afdian import account_email
        try:
            mail = account_email(other.user_id) or ""
            label = (mail.split("@")[0][:1] + "***@" + mail.split("@")[1]) if "@" in mail else "另一个账户"
        except Exception:
            label = "另一个账户"
        return _text(f"[失败]\n该 Zepp Life 账号已绑定在另一个 Demu 账户（{label}）下\n"
                     f"· 登录那个账户即可继续刷步\n"
                     f"· 或在 App/网页里消耗 {FORCE_REBIND_FEE} 积分强制换绑（本次未扣费）")

    msg, ok = verify_zepp(zepp_user, zepp_password)
    if not ok:
        return _text(f"[失败]\nZepp Life 验证失败：{msg}，本次未扣费")

    from app.afdian import account_email
    try:
        mail = account_email(uid)
    except Exception:
        mail = ""
    ctx = dict(ip=_client_ip(request), device_id=(request.headers.get("x-device-id") or "").strip(), email=mail)
    if other is not None:
        ok_bind, bind_msg = force_rebind_check_and_charge(db, uid, **ctx)
        if ok_bind:
            from app.routers.accounts import _detach_account_from_rules
            _detach_account_from_rules(db, other.user_id, other.id)
            db.delete(other)
            db.flush()
    else:
        ok_bind, bind_msg = bind_check_and_charge(db, uid, **ctx)
    if not ok_bind:
        return _text(f"[失败]\n{bind_msg}，本次未扣费")

    acc = ZeppAccount(
        user_id=uid,
        note=note or None,
        zepp_user=encrypt_zepp_secret(zepp_user),
        zepp_password=encrypt_zepp_secret(zepp_password),
        zepp_fp=fp,
        random_min=lo,
        random_max=hi,
    )
    db.add(acc)
    try:
        db.commit()
    except Exception:
        db.rollback()
        return _text("[失败]\n该 Zepp Life 账号刚被另一个账户抢先绑定，请重试")
    db.refresh(acc)
    try:
        from app.trial_guard import attach_zepp
        attach_zepp(db, uid, fp)
        db.commit()
    except Exception:
        db.rollback()
    label = acc.note or mask_account(zepp_user)
    return _text(
        f"[成功]\n已绑定账号 {label}\n"
        f"账号ID={acc.id}｜随机 {lo}~{hi} 步｜余额 {balance(db, uid)}")


# ---------- 兑换码 / 充值引导 / 订单登记 / 每日战报 ----------

@router.post("/redeem")
async def shortcut_redeem(request: Request, db: Session = Depends(get_db)):
    """兑换码入账：粘个码就行，成功直接把新余额告诉用户。"""
    p = await _params(request)
    uid, err = _resolve_user(request, p.get("token"), db)
    if err:
        return _text(err)
    if not _rate_ok(f"redeem:{uid}", 8, 600):
        return _text("[失败]\n操作过于频繁，请 10 分钟后重试")
    code = (p.get("code") or "").strip()
    if not code:
        return _text("[失败]\n缺少兑换码，请输入后再试")
    from app.billing import redeem_code
    ok, msg = redeem_code(db, uid, code)
    if not ok:
        db.rollback()
        return _text(f"[失败]\n{msg}，请勿包含空格，且不可重复使用")
    db.commit()
    return _text(f"[成功]\n{msg}，当前余额 {balance(db, uid)} 积分")


@router.get("/recharge")
def shortcut_recharge(request: Request, token: Optional[str] = Query(default=None),
                      db: Session = Depends(get_db)):
    """充值引导：给出爱发电地址 + 这个人的绑定码/邮箱，让他复制粘贴不费脑。"""
    uid, err = _resolve_user(request, token, db)
    if err:
        return _text(err)
    from app import afdian
    from app.routers.points import DEFAULT_AFDIAN_URL
    row = db.get(AppConfig, "afdian_url")
    url = (getattr(row, "value", None) or "").strip() or DEFAULT_AFDIAN_URL
    code = afdian.recharge_code(uid)
    email = afdian._mask_email(afdian.account_email(uid, db) or "")
    lines = [
        "[成功]\n充值方式如下",
        f"充值地址：{url}",
        f"留言中填写绑定码 {code} 或注册邮箱 {email or '（未设置）'}，系统将自动匹配账户",
        "支付完成后登记订单号（订单号）即可自动到账",
        f"当前余额：{balance(db, uid)} 积分",
    ]
    return _text("\n".join(lines))


@router.post("/order")
async def shortcut_order(request: Request, db: Session = Depends(get_db)):
    """爱发电订单号登记：当场去对账，能确认付款就直接入账。"""
    p = await _params(request)
    uid, err = _resolve_user(request, p.get("token"), db)
    if err:
        return _text(err)
    if not _rate_ok(f"order:{uid}", 6, 600):
        return _text("[失败]\n提交过于频繁，请 10 分钟后重试")
    order_no = (p.get("order_no") or p.get("order") or "").strip()
    if len(order_no) < 10:
        return _text("[失败]\n订单号格式不正确，请完整复制爱发电订单页中的订单号")
    from app.billing import create_order
    ok, msg, order = create_order(db, uid, order_no, "afdian")
    if not ok:
        db.rollback()
        return _text(f"[失败]\n{msg}，请更换订单号或前往网页「我的订单」查看")
    db.commit()
    auto = ""
    try:
        from app import afdian
        if afdian.enabled():
            paid, note, _pts = afdian.auto_verify(db, order.order_no)
            if paid:
                db.commit()
                auto = note
    except Exception:
        db.rollback()
    if auto:
        return _text(f"[成功]\n{auto}，当前余额 {balance(db, uid)} 积分")
    return _text(f"[成功]\n订单号已提交，核对后将记入积分流水，当前余额 {balance(db, uid)} 积分")


@router.get("/digest")
def shortcut_digest(request: Request, token: Optional[str] = Query(default=None),
                    db: Session = Depends(get_db)):
    """每日战报：昨天刷得怎么样 + 今天还剩多少额度，适合挂定时自动化。"""
    uid, err = _resolve_user(request, token, db)
    if err:
        return _text(err)
    a_start = day_start_utc() - timedelta(days=1)
    t_start = day_start_utc()
    rows = (
        db.query(StepLog)
        .filter(StepLog.user_id == uid, StepLog.created_at >= a_start, StepLog.created_at < t_start)
        .all()
    )
    good = [r for r in rows if r.success]
    bad = [r for r in rows if not r.success]
    total = sum((r.steps or 0) for r in good)
    labels = {r.account_label or "账号" for r in good}
    today = today_cst_str()
    accts = db.query(ZeppAccount).filter(ZeppAccount.user_id == uid).all()
    usages = (
        db.query(AccountDailyUsage)
        .filter(AccountDailyUsage.date == today,
                AccountDailyUsage.account_id.in_([a.id for a in accts] or [0]))
        .all()
    )
    used = sum(u.count for u in usages)
    if not rows:
        head = "[成功]\n昨日无刷步记录，今日运行快捷指令即可开始"
    elif total <= 0:
        head = f"[成功]\n昨日 {len(good)} 个账号已刷步，但未记录步数"
    else:
        head = f"[成功]\n昨日 {len(labels)} 个账号刷步完成，共 {total:,} 步"
    lines = [head]
    if bad:
        first = (bad[0].message or "原因没记下来")[:24]
        lines.append(f"另有 {len(bad)} 次失败（{first}）")
    lines.append(f"今日已用 {used} 次，每个账号各 {FREE_REQUESTS} 次额度，余额 {balance(db, uid)} 积分")
    if accts:
        lines.append("账号：" + "、".join(_safe_label(a) for a in accts[:4]))
    return _text("\n".join(lines))
