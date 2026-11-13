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
import json
import secrets
from urllib.parse import unquote
from pathlib import Path
from typing import Annotated, Optional

import requests
from fastapi import APIRouter, Depends, Query, Request
from pydantic import BaseModel
from fastapi.responses import PlainTextResponse
from sqlalchemy.orm import Session

from app.billing import balance, bind_check_and_charge, request_due, settle_request
from app.config import BASE_DIR, MAX_STEPS, MIN_STEPS
from app.database import ShortcutToken, StepLog, ZeppAccount, utcnow
from app.deps import CurrentUser, get_current_user, get_db
from app.security import decrypt_zepp_secret, encrypt_zepp_secret
from app.zepp_client import submit_steps as _submit, verify_zepp
from demu_auth.security import decode_token, mask_account

router = APIRouter(prefix="/api/shortcut", tags=["shortcut"])

STATUS_FILE = Path(BASE_DIR).parent / "data" / "shortcut_status.json"

DEFAULT_STATUS = {
    "service": "ok",              # ok / degraded / down
    "version": "0.6.9-beta",
    "notice": "",                 # 多行公告，degraded/down 时展示给用户
    "update_url": "",             # 有新版本时引导用户打开的链接
    "updated_at": "",
}


def _text(msg: str) -> PlainTextResponse:
    """纯文本响应：快捷指令「显示结果」直接可读，不用解析 JSON。"""
    return PlainTextResponse(msg, media_type="text/plain; charset=utf-8")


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
        return None, "失败｜缺少 token，请在快捷指令里填入 Demu 令牌"

    row = (
        db.query(ShortcutToken)
        .filter(ShortcutToken.token_hash == _hash(raw), ShortcutToken.revoked.is_(False))
        .first()
    )
    if row:
        row.last_used_at = utcnow()
        db.commit()
        return row.user_id, None

    payload = decode_token(raw)  # 兼容直接用 7 天 JWT 调（网页自测用）
    if not payload:
        return None, "失败｜令牌无效或已吊销，请在 step.handemu.com/shortcut/ 重新获取"
    try:
        uid = int(payload.get("sub", 0))
    except (TypeError, ValueError):
        return None, "失败｜令牌无效，请重新获取"
    if uid <= 0:
        return None, "失败｜令牌无效，请重新获取"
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
    只有返回 `失败｜...`（令牌失效）时才需要重新登录。
    """
    p = await _params(request)
    identifier = (p.get("identifier") or p.get("email") or "").strip()
    password = p.get("password") or ""
    label = p.get("label") or "iOS 快捷指令"
    if not identifier or not password:
        return _text("失败｜缺少 identifier 或 password")
    try:
        resp = requests.post(
            f"{ACCOUNT_BASE}/api/auth/login",
            json={"identifier": identifier, "password": password},
            timeout=12,
        )
    except Exception as exc:
        return _text(f"失败｜登录请求失败（{type(exc).__name__}）")
    if resp.status_code != 200:
        detail = ""
        try:
            detail = (resp.json().get("detail") or resp.json().get("message") or "")
        except Exception:
            pass
        return _text(f"失败｜{detail or '账号或密码不对（%d）' % resp.status_code}")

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
        return _text("失败｜登录成功但没有拿到账户信息，请稍后重试")

    return _text(_mint(db, uid, label[:40]))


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
            "created_at": r.created_at.isoformat() if r.created_at else None,
            "last_used_at": r.last_used_at.isoformat() if r.last_used_at else None,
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
        return _text("失败｜还没有绑定 Zepp Life 账号，请先在 App 或网页端添加")
    lines = ["all|全部账号"]
    for r in rows:
        label = r.note or mask_account(decrypt_zepp_secret(r.zepp_user))
        lines.append(f"{r.id}|{label}")
    return _text("\n".join(lines))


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
        return _text(f"失败｜服务维护中\n{st.get('notice') or '请稍后再试'}")

    if mode not in ("fixed", "random"):
        return _text("失败｜mode 只能是 fixed 或 random")
    if mode == "fixed" and steps is None:
        return _text("失败｜固定步数模式需要传 steps")
    if steps is not None and not (MIN_STEPS <= steps <= MAX_STEPS):
        return _text(f"失败｜步数需要在 {MIN_STEPS} ~ {MAX_STEPS} 之间")

    rows = db.query(ZeppAccount).filter(ZeppAccount.user_id == uid).order_by(ZeppAccount.id).all()
    if account.strip() != "all":
        ids = {int(x) for x in account.replace("，", ",").split(",") if x.strip().isdigit()}
        rows = [r for r in rows if r.id in ids]
    if not rows:
        return _text("失败｜没有匹配的账号，请先在 App 或网页端绑定 Zepp Life 账号")

    results, ok_count = [], 0
    for acc in rows:
        label = acc.note or mask_account(decrypt_zepp_secret(acc.zepp_user))
        plan = random.randint(acc.random_min, acc.random_max) if mode == "random" else steps

        ok_bill, bill_msg, due = request_due(db, uid, acc.id)
        if not ok_bill:
            results.append(f"{label} × {bill_msg}")
            continue

        try:
            zepp_user = decrypt_zepp_secret(acc.zepp_user)
            zepp_password = decrypt_zepp_secret(acc.zepp_password)
            msg, ok = _submit(zepp_user, zepp_password, plan)
        except Exception as exc:
            msg, ok = f"刷步调用异常：{type(exc).__name__}", False

        if ok:
            settle_request(db, uid, acc.id, due)
            ok_count += 1
            results.append(f"{label} {plan:,} 步")
        else:
            results.append(f"{label} × {msg[:120]}")

        db.add(StepLog(
            user_id=uid,
            account_id=acc.id,
            account_label=label,
            steps=plan,
            success=ok,
            source="shortcut",
            message=msg[:500],
        ))
    db.commit()

    total = len(rows)
    bal = balance(db, uid)
    head = f"成功｜{ok_count}/{total} 已刷｜余额 {bal}"
    if ok_count == 0:
        head = f"失败｜0/{total} 没刷上｜余额 {bal}"
    tail = f"\n提示：{st['notice']}" if st.get("service") == "degraded" and st.get("notice") else ""
    return _text("\n".join([head, *results]) + tail)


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
    p = await _params(request)
    email = (p.get("email") or "").strip()
    if "@" not in email:
        return _text("失败｜邮箱格式不正确")
    try:
        r = requests.post(f"{ACCOUNT_BASE}/api/auth/send-code", json={"email": email}, timeout=12)
    except Exception as exc:
        return _text(f"失败｜发送失败（{type(exc).__name__}）")
    if r.status_code != 200:
        try:
            detail = r.json().get("detail") or ""
        except Exception:
            detail = ""
        return _text(f"失败｜{detail or '发送失败（%d）' % r.status_code}")
    return _text("成功｜验证码已发到邮箱，10 分钟内有效")


@router.post("/signup")
async def shortcut_signup(request: Request, db: Session = Depends(get_db)):
    """注册第二步：验证码 + 密码 + 用户名 → 直接返回长期快捷指令令牌（不用再登录）。"""
    p = await _params(request)
    email = (p.get("email") or "").strip()
    password = p.get("password") or ""
    username = (p.get("username") or "").strip().lower()
    code = (p.get("code") or "").strip()
    if not email or "@" not in email:
        return _text("失败｜邮箱格式不正确")
    if not password:
        return _text("失败｜缺少 password")
    if not username:
        return _text("失败｜缺少 username（4-16 位小写字母/数字/下划线）")
    if not code:
        return _text("失败｜缺少 code（邮箱里的 6 位验证码）")
    try:
        r = requests.post(
            f"{ACCOUNT_BASE}/api/auth/register",
            json={"email": email, "password": password,
                  "username": username, "code": code},
            timeout=15,
        )
    except Exception as exc:
        return _text(f"失败｜注册请求失败（{type(exc).__name__}）")
    if r.status_code not in (200, 201):
        try:
            detail = r.json().get("detail") or ""
        except Exception:
            detail = ""
        return _text(f"失败｜{detail or '注册失败（%d）' % r.status_code}")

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
        return _text("失败｜注册成功但自动登录失败，请用邮箱密码登录一次")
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
        return _text("失败｜请填写 Zepp Life 账号（至少 3 位）")
    if not zepp_password:
        return _text("失败｜请填写 Zepp Life 密码")

    msg, ok = verify_zepp(zepp_user, zepp_password)
    if not ok:
        return _text(f"失败｜Zepp Life 验证失败：{msg}")

    ok_bind, bind_msg = bind_check_and_charge(db, uid)
    if not ok_bind:
        return _text(f"失败｜{bind_msg}")

    acc = ZeppAccount(
        user_id=uid,
        note=note or None,
        zepp_user=encrypt_zepp_secret(zepp_user),
        zepp_password=encrypt_zepp_secret(zepp_password),
        random_min=MIN_STEPS,
        random_max=MAX_STEPS,
    )
    db.add(acc)
    db.commit()
    db.refresh(acc)
    label = acc.note or mask_account(zepp_user)
    return _text(f"成功｜已绑定 {label}\n账号ID={acc.id}｜余额 {balance(db, uid)}")
