# -*- coding: utf-8 -*-
"""Demu 刷步 - 老版快捷指令付费用户补发

背景：2022 版「运动刷步助手」用 ikey 激活码授权，那套体系已停用；
当年用户通过微信/支付宝付款拿激活码（也有爱发电），订单号即当年支付记录里的交易单号。
迁移方案（用户 2026-11-14 定）：
1. 老用户先注册/登录 Demu 账户；
2. 在 /legacy/ 页面（或 App）提交当年付款的订单号（微信交易单号 / 支付宝订单号）；
3. 校验该订单在补发名单里且未被领过 → 直接按 6 元档（30 积分）入账（一单一次）；
4. 入账后该订单号立即锁定，任何账户都不能再用它兑换；
5. 后续走新计费体系。

后台导入：管理员把订单号清单 POST 到 /api/admin/legacy/import，
支持 {orders:[{order_no, amount_cny}]} 或 {text:"单号,金额\n..."} 两种格式，
重复导入幂等（已存在单号跳过）。
"""
import logging
import random
import re
import time
import unicodedata
from collections import defaultdict

from fastapi import Request

from fastapi import APIRouter, Depends, HTTPException, Request
from pydantic import BaseModel, Field
from sqlalchemy.orm import Session

from app.afdian import points_for_amount
from app.billing import credit
from app import admin_otp
from app.database import LegacyOrder, RedeemCode, utcnow
from app.deps import CurrentUser, get_current_user, get_db
from app.routers.points import _require_admin
from datetime import timezone
from app.timeutil import bj_iso

router = APIRouter(tags=["legacy"])

ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"  # 去易混字符 0/O/1/I
# 2022 版旧订单一律按 6 元档（30 积分）补发；单笔 2 元的旧激活码也按 6 元档给
LEGACY_DEFAULT_POINTS = 30
LEGACY_REASON = "老用户补发·原快捷指令订单"

# 进程内限速：同一账户 10 分钟最多试 6 次（挡批量探测单号）
_TRY_WINDOW = 600
_TRY_MAX = 6
_tries: dict[int, list[float]] = defaultdict(list)


def _throttle(user_id: int) -> None:
    now = time.time()
    q = [t for t in _tries[user_id] if now - t < _TRY_WINDOW]
    if len(q) >= _TRY_MAX:
        raise HTTPException(status_code=429, detail="兑换尝试太频繁，请 10 分钟后再试")
    q.append(now)
    _tries[user_id] = q


class ClaimIn(BaseModel):
    order_no: str = Field(min_length=4, max_length=64)


class LegacyItem(BaseModel):
    order_no: str = Field(min_length=4, max_length=64)
    amount_cny: float = Field(default=0, ge=0)
    points: int = Field(default=0, ge=0)
    remark: str = Field(default="", max_length=128)


class ImportIn(BaseModel):
    orders: list[LegacyItem] | None = None
    text: str | None = None  # 每行「单号」或「单号,金额」
    code: str = ""           # 管理员邮箱验证码（敏感操作二次校验）


class ExportIn(BaseModel):
    code: str = ""


def _norm(order_no: str) -> str:
    """单号归一化：全角转半角，只保留字母和数字。

    微信账单里的交易单号是 32 位、且会折成两行显示，用户复制过来时经常带着
    换行、零宽空格、全角数字或连字符；这些字符用 strip/空格替换清不掉，
    会让看起来一模一样的单号比对失败（已出现过领取失败反馈）。
    微信/支付宝/爱发电的单号本身只含数字，所以只保留 [0-9A-Za-z] 是安全的。
    """
    s = unicodedata.normalize("NFKC", order_no or "")
    return re.sub(r"[^0-9A-Za-z]", "", s)


def _new_code() -> str:
    return "".join(random.choices(ALPHABET, k=16))


# ---------- 用户侧 ----------

def claim_legacy(user, db: Session, no: str, ip: str = "") -> dict:
    """凭原付款订单号（微信交易单号 / 支付宝订单号）直接领取积分，一单一次。

    2026-11-14 起改为「直接入账」：不再发兑换码，校验通过就把 6 元档（30 积分）
    打进当前账户，并把这枚订单号锁死。

    并发安全：先用一条带 `claimed_by IS NULL` 条件的 UPDATE 原子占位，
    只有 rowcount==1 的那个请求才有资格入账；另一个请求直接吃 409，
    避免同一单号被两个账户同时兑走（此前实测过双花）。

    每次尝试都会落一条打码日志（legacy_claim_attempts），
    这样用户反馈「领取失败」时能直接看出是位数不全、夹了杂质还是名单里没有。
    """
    from fastapi import HTTPException
    from app.billing import balance as _balance

    raw = no or ""
    no = _norm(no)
    if not no:
        _log_attempt(user.id, raw, no, "bad_input", ip=ip)
        raise HTTPException(status_code=400, detail="请填写订单号")

    try:
        _throttle(user.id)
    except HTTPException:
        _log_attempt(user.id, raw, no, "throttled", ip=ip)
        raise

    rec = db.query(LegacyOrder).filter(LegacyOrder.order_no == no).first()
    prefix_matched = False
    if rec is None and len(no) >= 16:
        # 兜底：微信账单里的「交易单号」是 32 位、且会折行显示，用户复制时很容易
        # 只拿到前面一段（实测有用户只填了前 28 位）。这里按前缀唯一匹配补全，
        # 必须「唯一命中」才放行，避免一个短前缀套出多张订单。
        cands = (
            db.query(LegacyOrder)
            .filter(LegacyOrder.order_no.startswith(no, autoescape=True))
            .all()
        )
        if len(cands) == 1:
            rec = cands[0]
            prefix_matched = True
            no = rec.order_no
        elif len(cands) > 1:
            _log_attempt(user.id, raw, no, "ambiguous", ip=ip)
            raise HTTPException(
                status_code=400,
                detail=f"你填的单号只有前 {len(no)} 位，能对上多张订单，没法确定是哪一笔。"
                       "微信账单里的「交易单号」是 32 位纯数字、会折成两行显示，请把两行一起复制后重填。",
            )
    if rec is None:
        _log_attempt(user.id, raw, no, "not_found", ip=ip)
        raise HTTPException(
            status_code=404,
            detail="没有找到这个订单号。微信请填账单里的「交易单号」（32 位纯数字，"
                   "以 1000 开头，可能折成两行显示，要把两行都复制上）；支付宝请填「订单号」。"
                   "确认当年付过款但提示找不到，请把付款截图发给管理员人工核销",
        )

    pts = rec.points or LEGACY_DEFAULT_POINTS
    if pts <= 0:
        pts = LEGACY_DEFAULT_POINTS

    now = utcnow()
    won = (
        db.query(LegacyOrder)
        .filter(LegacyOrder.id == rec.id, LegacyOrder.claimed_by.is_(None))
        .update({"claimed_by": user.id, "claimed_at": now}, synchronize_session=False)
    )
    if won != 1:
        db.rollback()
        _log_attempt(user.id, raw, no, "already_claimed", matched=rec.order_no, ip=ip)
        raise HTTPException(
            status_code=409,
            detail="这个订单号已经兑换过了，一个订单只能兑换一次",
        )

    credit(db, user.id, pts, LEGACY_REASON, ref=no)
    db.commit()
    _log_attempt(user.id, raw, no, "ok", matched=rec.order_no,
                 prefix=prefix_matched, points=pts, ip=ip)

    bal = _balance(db, user.id)
    tail = "（你填的是部分单号，系统已自动补全匹配）" if prefix_matched else ""
    return {
        "ok": True,
        "platform": "legacy",
        "points": pts,
        "balance": bal,
        "auto_completed": prefix_matched,
        "message": (
            f"感谢你之前对「运动刷步助手」快捷指令的支持！\n"
            f"{pts} 积分已到账（按 6 元档补发），当前余额 {bal} 积分。{tail}\n"
            f"该订单号已锁定，不能再用于兑换。"
        ),
    }


@router.post("/api/points/legacy/claim")
def claim(
    data: ClaimIn,
    request: Request,
    user: CurrentUser = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    return claim_legacy(
        user, db, data.order_no,
        ip=request.client.host if request.client else "",
    )


@router.get("/api/points/legacy/mine")
def my_claims(user: CurrentUser = Depends(get_current_user), db: Session = Depends(get_db)):
    rows = (
        db.query(LegacyOrder)
        .filter(LegacyOrder.claimed_by == user.id)
        .order_by(LegacyOrder.claimed_at.desc())
        .all()
    )
    return {"items": [
        {
            "order_no": r.order_no,
            "code": r.code,
            "points": r.points or LEGACY_DEFAULT_POINTS,
            "claimed_at": bj_iso(r.claimed_at),
        }
        for r in rows
    ]}


# ---------- 管理员侧 ----------

@router.post("/api/admin/legacy/otp")
def send_admin_code(request: Request, db: Session = Depends(get_db)):
    """给固定管理员邮箱发一枚 6 位验证码（查看/导出/导入单号前必须过这一步）。"""
    admin = _require_admin(request, db)
    sent_to = admin_otp.send_code(db, admin.id, "legacy", "查看 / 导出老用户单号名单")
    return {"ok": True, "sent_to": sent_to, "expires_in": admin_otp.CODE_TTL}


@router.post("/api/admin/legacy/export")
def export_orders(data: ExportIn, request: Request, db: Session = Depends(get_db)):
    """凭邮箱验证码导出全量单号（一次一码，成功写审计）。"""
    admin = _require_admin(request, db)
    admin_otp.verify_code(db, admin.id, "legacy", data.code)

    rows = db.query(LegacyOrder).order_by(LegacyOrder.id).all()
    items = [
        {
            "order_no": r.order_no,
            "amount_cny": r.amount_cny,
            "points": r.points or LEGACY_DEFAULT_POINTS,
            "claimed": r.claimed_by is not None,
            "claimed_by": r.claimed_by,
            "claimed_at": bj_iso(r.claimed_at),
        }
        for r in rows
    ]
    admin_otp.audit(
        db, admin.id, "legacy.export",
        f"导出 {len(items)} 条，已兑 {sum(1 for i in items if i['claimed'])} 条",
        ip=request.client.host if request.client else "",
        ua=request.headers.get("user-agent", ""),
    )
    return {"ok": True, "count": len(items), "items": items}


def _mask(no: str) -> str:
    if len(no) <= 8:
        return no[:2] + "***"
    return no[:10] + "****" + no[-4:]


def _log_attempt(user_id: int, raw: str, norm: str, result: str,
                 matched: str = "", prefix: bool = False, points: int = 0,
                 ip: str = "") -> None:
    """落一条领取尝试日志（单号打码）。

    用独立 session 写：主流程抛 HTTPException 时业务事务会回滚，
    日志不能跟着一起丢；写失败也绝不影响领取本身。
    """
    from app.database import LegacyClaimAttempt, SessionLocal

    s = None
    try:
        s = SessionLocal()
        s.add(LegacyClaimAttempt(
            user_id=user_id,
            raw_masked=_mask(raw or ""),
            raw_len=len(raw or ""),
            norm_masked=_mask(norm or ""),
            norm_len=len(norm or ""),
            has_weird=bool(re.sub(r"[0-9A-Za-z\s\"']", "", raw or "")),
            result=result,
            matched_masked=_mask(matched) if matched else "",
            prefix_matched=prefix,
            points=points,
            ip=ip or "",
        ))
        s.commit()
    except Exception:
        logging.getLogger("demu.legacy").warning("写补发尝试日志失败", exc_info=True)
    finally:
        if s is not None:
            s.close()


@router.get("/api/admin/legacy/preview")
def preview(request: Request, limit: int = 20, db: Session = Depends(get_db)):
    """无需验证码的「看一眼」接口：只给统计 + 打码单号，拿不到可用单号。"""
    _require_admin(request, db)
    rows = db.query(LegacyOrder).order_by(LegacyOrder.id).all()
    claimed = [r for r in rows if r.claimed_by is not None]
    sample = [
        {"order_no": _mask(r.order_no), "points": r.points or LEGACY_DEFAULT_POINTS,
         "claimed": r.claimed_by is not None}
        for r in rows[:max(1, min(limit, 50))]
    ]
    return {
        "total": len(rows),
        "claimed": len(claimed),
        "unclaimed": len(rows) - len(claimed),
        "points_pending": sum((r.points or LEGACY_DEFAULT_POINTS) for r in rows if r.claimed_by is None),
        "points_issued": sum((r.points or LEGACY_DEFAULT_POINTS) for r in claimed),
        "sample": sample,
        "hint": "完整单号需邮箱验证码：POST /api/admin/legacy/otp 发码 → POST /api/admin/legacy/export {code}",
    }


@router.post("/api/admin/legacy/import")
def import_orders(data: ImportIn, request: Request, db: Session = Depends(get_db)):
    """批量导入老订单号（需邮箱验证码）。幂等：已存在的单号跳过。"""
    admin = _require_admin(request, db)
    admin_otp.verify_code(db, admin.id, "legacy", data.code)

    items: list[LegacyItem] = list(data.orders or [])
    for line in (data.text or "").splitlines():
        line = line.strip()
        if not line:
            continue
        parts = [p.strip() for p in line.replace("\t", ",").split(",")]
        no = _norm(parts[0])
        if len(no) < 4:
            continue
        amount = 0.0
        if len(parts) > 1:
            try:
                amount = float(parts[1])
            except ValueError:
                amount = 0.0
        items.append(LegacyItem(order_no=no, amount_cny=amount))

    if not items:
        raise HTTPException(status_code=400, detail="没有解析到有效订单号")

    existing = {r[0] for r in db.query(LegacyOrder.order_no).all()}
    added, skipped = 0, 0
    for it in items:
        no = _norm(it.order_no)
        if no in existing:
            skipped += 1
            continue
        db.add(LegacyOrder(
            order_no=no,
            amount_cny=it.amount_cny,
            points=it.points,
            remark=it.remark,
        ))
        existing.add(no)
        added += 1
    db.commit()
    admin_otp.audit(
        db, admin.id, "legacy.import", f"新增 {added}，跳过 {skipped}",
        ip=request.client.host if request.client else "",
        ua=request.headers.get("user-agent", ""),
    )
    return {"ok": True, "added": added, "skipped": skipped, "total": len(existing)}
