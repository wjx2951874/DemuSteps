# -*- coding: utf-8 -*-
"""Demu 刷步 - 积分 / 兑换码 / 爱发电订单（2026-11-01 新增）

用户侧：
  GET  /api/points/balance          余额 + 累计充值
  GET  /api/points/logs             积分流水（倒序）
  POST /api/points/redeem           兑换码兑换 {code}
  POST /api/points/order            提交爱发电订单号登记（待核销）
  GET  /api/points/orders           我的订单列表

管理员侧（demu-auth users.is_admin）：
  POST /api/admin/points/codes      批量生成兑换码 {points, count, note?}
  GET  /api/admin/points/orders     待核销/全部订单
  POST /api/admin/points/orders/{order_id}/verify  核销或驳回
"""
import json
import logging
import random
import secrets
import string
from datetime import datetime, timedelta, timezone

from app.tzutil import day_start_utc, today_cst_str

from fastapi import APIRouter, Depends, HTTPException, Request
from pydantic import BaseModel, Field
from sqlalchemy import or_
from sqlalchemy.orm import Session

from app.billing import (
    ADMIN_REASON,
    balance,
    credit,
    create_order,
    redeem_code,
    verify_order,
    revoke_order,
)
from app.database import PointLog, RedeemCode, RechargeOrder, ZeppAccount

logger = logging.getLogger("demu.steps.points")
from app import admin_auth
from app.deps import CurrentUser, get_current_user, get_db
from app.routers.user_meta import load_user_meta
from demu_auth.models import User
from app.timeutil import bj_iso

router = APIRouter(tags=["points"])

# 默认规则文案：管理后台没改过时用它兜底；改过就以库里存的为准
DEFAULT_AFDIAN_URL = "https://afdian.com/a/handemu"

DEFAULT_POINT_RULES = """\
· 价目：6 元 = 30 积分（最划算，够两个号长期）；3 元 = 12 积分（一个号 7 天）；
  买过 3 元档的，首次补 4 元升级包到 30 积分（合计 7 元，每账户仅一次，之后 4 元按 12 积分）；2.5 元 = 10 积分；
  其它金额零买按 1 元 = 3 积分（上面三档是固定特惠价）
· 积分归属 Demu 账户（总池），按 Zepp Life 账号独立计次
· 绑定账号：一次性 5 积分；一个 Zepp Life 账号只能绑在一个 Demu 账户下，
  已被别人绑走时，登录原账户可继续刷步，或花 10 积分强制换绑
· 当日首刷：每账号当天第一次刷步扣 1 积分，买断当日 25 次请求额度（当天不刷不扣）
· 同一账号「首刷 + 超额档位」累计付满 10 积分后，这两项对这号永久免收
· 超额档位（跨档才扣，不重复累积）：
  26~100 次 +2；101~200 次 +3；201~500 次 +5；
  501 起每 500 次 +5
· 「次」= 每小时增量写入请求（渐进式一天最多 24 次）
· 平台保留调整权，规则变更会在应用内公布"""


@router.get("/api/points/rules")
def point_rules(db: Session = Depends(get_db)):
    """积分规则（用户侧）：文案存在 app_config，管理后台可随时改"""
    from app.database import AppConfig

    row = db.get(AppConfig, "points_rules")
    rules = (row.value or "").strip() if row else ""
    url_row = db.get(AppConfig, "afdian_url")
    afdian_url = (url_row.value or "").strip() if url_row else ""
    return {
        "rules": rules or DEFAULT_POINT_RULES,
        "legacy_points": 30,
        "afdian_url": afdian_url or DEFAULT_AFDIAN_URL,
    }



def _require_admin(request, db: Session) -> CurrentUser:
    """管理员判定以 Demu 账户服务（D1）为准（见 app.admin_auth）"""
    user = get_current_user(request)
    token = request.headers.get("Authorization", "").removeprefix("Bearer ").strip()
    if not admin_auth.is_admin(token, user.id, db):
        raise HTTPException(status_code=403, detail="需要管理员权限")
    return user


class RedeemIn(BaseModel):
    code: str = Field(min_length=16, max_length=16)  # 兑换码固定 16 位


class OrderIn(BaseModel):
    order_no: str = Field(min_length=27, max_length=27, pattern=r"^\d{27}$")  # 爱发电订单号固定 27 位纯数字
    platform: str = Field(default="afdian", max_length=16)
    amount_cny: float = Field(default=0, ge=0)
    points: int = Field(default=0, ge=0)


class ClaimIn(BaseModel):
    order_no: str = Field(min_length=4, max_length=64)


class CodeGenIn(BaseModel):
    points: int = Field(ge=1, le=100000)
    count: int = Field(default=1, ge=1, le=100)
    note: str = Field(default="", max_length=128)


class OrderVerifyIn(BaseModel):
    approve: bool = True
    # 驳回时前端不传 points（此前传 0 触发 ge=1 校验，报「数值超出允许范围」）
    points: int | None = Field(default=None, ge=1, le=1000000)


def _account_email(db, user_id: int) -> str:
    """取账户注册邮箱。真实账户数据在 Cloudflare D1（本地 users 表只是壳），
    所以优先查 D1，失败再回退本地表。"""
    try:
        from app import d1
        rows = d1.query("SELECT email FROM users WHERE id = ?", [user_id])
        if rows:
            return str(rows[0].get("email") or "")
    except Exception:
        pass
    try:
        from demu_auth.models import User
        row = db.query(User).filter(User.id == user_id).first()
        return (row.email or "") if row else ""
    except Exception:
        return ""


def _mask_email(email: str) -> str:
    """脱敏邮箱：2864***@qq.com，用于界面提示绑定凭证"""
    if not email or "@" not in email:
        return ""
    name, domain = email.split("@", 1)
    head = name[:4]
    return f"{head}***@{domain}"


# ---------- 用户侧 ----------

@router.get("/api/points/balance")
def get_balance(
    request: Request,
    user: CurrentUser = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    from app.billing import DAILY_FEE, account_usage, daily_fee_pending, daily_fee_pending_ids, get_point_account, grant_trial
    from app.database import StepLog
    from sqlalchemy import func as sa_func
    # 试用金在首次打开积分中心时发放：同样要带设备/邮箱/IP 三个锚点，否则
    # 「先看一眼余额」就能把试用领到，后面的绑定校验形同虚设
    fwd = (request.headers.get("x-forwarded-for") or "").split(",")[0].strip()
    ip = fwd or (request.client.host if request.client else "")
    device_id = (request.headers.get("x-device-id") or "").strip()
    from app.afdian import account_email
    try:
        mail = account_email(user.id, db)
    except Exception:
        mail = ""
    grant_trial(db, user.id, ip=ip, device_id=device_id, email=mail)
    db.commit()
    pa = get_point_account(db, user.id)
    today_start = day_start_utc()
    # 今日消耗 = 今天实际扣掉的积分（日费 + 超额阶梯，取正值）
    # 退款冲正（reason=refund）是把充值撤回来，不是用户消费，不能算进今日消耗，
    # 否则退一笔 10 积分的单，页面就会显示「今日积分 −10」。
    today_spent = -(db.query(sa_func.coalesce(sa_func.sum(PointLog.delta), 0)).filter(
        PointLog.user_id == user.id,
        PointLog.created_at >= today_start,
        PointLog.delta < 0,
        PointLog.reason != "refund",
    ).scalar() or 0)
    used_today = db.query(sa_func.count(StepLog.id)).filter(
        StepLog.user_id == user.id, StepLog.created_at >= today_start
    ).scalar() or 0
    total_used = db.query(sa_func.count(StepLog.id)).filter(
        StepLog.user_id == user.id
    ).scalar() or 0
    from app.afdian import recharge_code
    return {
        "points": pa.points,
        "balance": pa.points,  # 兼容旧字段名
        "total_recharged": pa.total_recharged,
        "trial_granted": pa.trial_granted,
        "used_today": used_today,
        "today_points": int(today_spent),
        "total_used": total_used,
        # 今天还有没有「首次刷步扣 1 积分」的日费待扣（前端据此给准确提示）
        "daily_fee": DAILY_FEE,
        "daily_fee_pending": daily_fee_pending(db, user.id),
        "daily_fee_pending_ids": daily_fee_pending_ids(db, user.id),
        "account_usage": account_usage(db, user.id),
        "has_accounts": db.query(ZeppAccount).filter(ZeppAccount.user_id == user.id).count() > 0,
        # 充值凭证：绑定码 + 账户邮箱（爱发电留言里填任一即可确认归属）
        "recharge_code": recharge_code(user.id),
        "bind_email": _mask_email(_account_email(db, user.id)),
    }


@router.get("/api/points/logs")
def get_logs(
    limit: int = 50,
    user: CurrentUser = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    rows = (
        db.query(PointLog)
        .filter(PointLog.user_id == user.id)
        .order_by(PointLog.id.desc())
        .limit(min(max(limit, 1), 200))
        .all()
    )
    return {
        "items": [
            {
                "delta": r.delta,
                "reason": r.reason,
                "ref": r.ref,
                "created_at": bj_iso(r.created_at),
            }
            for r in rows
        ]
    }


@router.post("/api/points/redeem")
def redeem(
    data: RedeemIn,
    user: CurrentUser = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    ok, msg = redeem_code(db, user.id, data.code)
    if not ok:
        raise HTTPException(status_code=400, detail=msg)
    db.commit()
    return {"ok": True, "message": msg, "points": balance(db, user.id)}


@router.post("/api/points/order")
def submit_order(
    data: OrderIn,
    user: CurrentUser = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    ok, msg, order = create_order(
        db, user.id, data.order_no, data.platform,
        amount_cny=data.amount_cny, points=data.points,
    )
    if not ok:
        raise HTTPException(status_code=400, detail=msg)
    db.commit()

    # 登记后立刻去爱发电对账：订单真实已付款就直接入账，不再等人工核销
    auto_msg = ""
    try:
        from app import afdian
        if afdian.enabled():
            paid, note, _pts = afdian.auto_verify(db, order.order_no)
            if paid:
                db.commit()
                auto_msg = note
            elif note and ("还没查到" in note or "未找到" in note):
                auto_msg = note
            elif note:
                auto_msg = note + "，管理员核对后会手动到账"
    except Exception:
        db.rollback()

    return {
        "ok": True,
        "message": auto_msg or msg,
        "order_id": order.id,
        "status": order.status,
    }


@router.post("/api/points/claim")
def claim_order(
    data: ClaimIn,
    user: CurrentUser = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    """统一领取入口：一个输入框同时收「爱发电订单号」和「微信/支付宝赞赏单号」。

    - 27 位纯数字 → 走爱发电：登记 + 立即对账核销
    - 其它 → 走老订单补发（微信交易单号 / 支付宝订单号）

    爱发电订单如果留言里写的是「另一个真实存在的 Demu 账户」，auto_verify 会拒绝入账，
    避免拿别人的订单号抢积分；这种情况会给用户明确提示。
    """
    import re
    no = (data.order_no or "").strip().replace(" ", "")
    if re.fullmatch(r"\d{27}", no):
        ok, msg, order = create_order(db, user.id, no, "afdian", 0, 0)
        if not ok:
            raise HTTPException(status_code=400, detail=msg)
        db.commit()
        auto_msg = ""
        try:
            from app import afdian
            if afdian.enabled():
                paid, note, pts = afdian.auto_verify(db, order.order_no)
                if paid:
                    db.commit()
                    auto_msg = note
                elif note:
                    auto_msg = note
        except Exception:
            db.rollback()
        return {
            "ok": True,
            "platform": "afdian",
            "message": auto_msg or msg,
            "points": order.points or 0,
            "balance": balance(db, user.id),
            "order_id": order.id,
            "status": order.status,
        }

    if not no:
        raise HTTPException(status_code=400, detail="请填写订单号")
    from app.routers.legacy import claim_legacy
    return claim_legacy(user, db, no)


@router.get("/api/points/orders")
def my_orders(
    user: CurrentUser = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    rows = (
        db.query(RechargeOrder)
        .filter(RechargeOrder.user_id == user.id)
        .order_by(RechargeOrder.id.desc())
        .limit(50)
        .all()
    )
    return {
        "items": [
            {
                "id": r.id,
                "order_no": r.order_no,
                "platform": r.platform,
                "amount_cny": r.amount_cny,
                "points": r.points,
                "status": r.status,
                "remark": r.remark,
                # 30 分钟未支付即死单，前端直接标「已超时」，不解析时区
                "expired": r.status == "pending" and (
                    datetime.now(timezone.utc).replace(tzinfo=None) - r.created_at
                ).total_seconds() >= 30 * 60,
                "created_at": bj_iso(r.created_at),
            }
            for r in rows
        ]
    }


# ---------- 管理员侧 ----------

@router.get("/api/admin/trial/stats")
def trial_stats(request: Request, days: int = 30, db: Session = Depends(get_db)):
    """试用风控观察台：按处置分层统计 + 最近判定记录（只给管理员）。

    上线初期先看数据：命中率、误伤率、是否出现同设备/同 IP 批量领取，
    再决定要不要把「中风险延迟发放」升级成更硬的拦截。
    """
    _require_admin(request, db)
    from app.database import TrialGrant
    from app.timeutil import bj_iso
    from sqlalchemy import func as sa_func

    since = datetime.utcnow() - timedelta(days=max(1, min(days, 180)))
    rows = (db.query(TrialGrant.tier, sa_func.count(TrialGrant.id))
            .filter(TrialGrant.created_at >= since)
            .group_by(TrialGrant.tier).all())
    counts = {tier: int(n) for tier, n in rows}
    total = sum(counts.values()) or 1
    recent = (db.query(TrialGrant)
              .order_by(TrialGrant.id.desc()).limit(50).all())

    def _mask_key(key: str) -> str:
        if "@" not in (key or ""):
            return key or "-"
        name, domain = key.split("@", 1)
        return f"{(name[:2] or '*')}***@{domain}"

    return {
        "days": days,
        "counts": {
            "full": counts.get("full", 0),
            "defer": counts.get("defer", 0),
            "denied": counts.get("denied", 0),
        },
        "blocked_ratio": round((counts.get("defer", 0) + counts.get("denied", 0)) / total, 3),
        "items": [
            {
                "user_id": r.user_id,
                "email": _mask_key(r.email_key),
                "device": (r.device_id or "")[:8],
                "ip": r.ip_share or "-",
                "score": r.score,
                "tier": r.tier,
                "reasons": r.reasons,
                "deferred_granted": r.deferred_granted,
                "created_at": bj_iso(r.created_at),
            }
            for r in recent
        ],
    }


@router.post("/api/admin/points/codes")
def gen_codes(
    data: CodeGenIn,
    request: Request,
    db: Session = Depends(get_db),
):
    _require_admin(request, db)
    created = []
    for _ in range(data.count):
        # 兑换码：16 位大写字母数字（去易混字符）。
        # 必须用 secrets（CSPRNG）：random 是梅森旋转，观测到足够输出后可被预测，
        # 兑换码一旦能预测就等于送积分。
        alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        code = "".join(secrets.choice(alphabet) for _ in range(16))
        db.add(RedeemCode(code=code, points=data.points, status="unused", note=data.note))
        created.append(code)
    db.commit()
    return {"ok": True, "codes": created, "points": data.points}


@router.get("/api/admin/points/codes")
def admin_codes(
    request: Request,
    query: str = "",
    status: str = "",
    page: int = 1,
    page_size: int = 20,
    db: Session = Depends(get_db),
):
    """激活码管理：列表 + 搜索（码/备注）+ 状态过滤 + 激活信息（谁在何时激活）"""
    _require_admin(request, db)
    q = db.query(RedeemCode)
    if query:
        kw = f"%{query.strip()}%"
        q = q.filter(or_(RedeemCode.code.like(kw), RedeemCode.note.like(kw)))
    if status in ("unused", "used", "disabled"):
        q = q.filter(RedeemCode.status == status)
    total = q.count()
    rows = q.order_by(RedeemCode.id.desc()).offset((page - 1) * page_size).limit(page_size).all()
    meta = load_user_meta(db, [r.used_by for r in rows])
    return {
        "total": total,
        "page": page,
        "page_size": page_size,
        "items": [
            {
                "id": r.id,
                "code": r.code,
                "points": r.points,
                "status": r.status,
                "used_by": r.used_by,
                "used_email": meta.get(r.used_by, {}).get("email", ""),
                "used_username": meta.get(r.used_by, {}).get("username"),
                "used_nickname": meta.get(r.used_by, {}).get("nickname"),
                "used_at": bj_iso(r.used_at),
                "expires_at": bj_iso(r.expires_at),
                "note": r.note,
                "created_at": bj_iso(r.created_at),
            }
            for r in rows
        ],
    }


@router.get("/api/admin/points/orders")
def admin_orders(
    request: Request,
    status: str = "pending",
    db: Session = Depends(get_db),
):
    _require_admin(request, db)
    q = db.query(RechargeOrder)
    if status in ("pending", "verified", "void"):
        q = q.filter(RechargeOrder.status == status)
    rows = q.order_by(RechargeOrder.id.desc()).limit(200).all()
    meta = load_user_meta(db, [r.user_id for r in rows])

    return {
        "items": [
            {
                "id": r.id,
                "order_no": r.order_no,
                "user_id": r.user_id,
                "email": meta.get(r.user_id, {}).get("email", ""),
                "username": meta.get(r.user_id, {}).get("username"),
                "nickname": meta.get(r.user_id, {}).get("nickname"),
                "platform": r.platform,
                "amount_cny": r.amount_cny,
                "points": r.points,
                "status": r.status,
                "created_at": bj_iso(r.created_at),
                # 30 分钟未支付就是死单，交给前端直接标「已超时」，避免前端解析时区
                "expired": r.status == "pending" and (
                    datetime.now(timezone.utc).replace(tzinfo=None) - r.created_at
                ).total_seconds() >= 30 * 60,
            }
            for r in rows
        ]
    }


@router.post("/api/admin/points/orders/{order_id}/verify")
def verify_an_order(
    order_id: int,
    data: OrderVerifyIn,
    request: Request,
    db: Session = Depends(get_db),
):
    admin = _require_admin(request, db)
    ok, msg = verify_order(db, order_id, admin.id, data.approve, data.points)
    if not ok:
        raise HTTPException(status_code=400, detail=msg)
    db.commit()
    return {"ok": True, "message": msg}


class RevokeIn(BaseModel):
    note: str = Field(default="", max_length=128)


@router.post("/api/admin/points/orders/{order_id}/revoke")
def admin_revoke_order(order_id: int, request: Request, body: RevokeIn | None = None, db: Session = Depends(get_db)):
    """撤回已到账的爱发电订单（扣回积分，订单置 void）。"""
    admin = _require_admin(request, db)
    ok, msg = revoke_order(db, order_id, admin.id, (body.note if body else "") or "")
    if not ok:
        raise HTTPException(status_code=400, detail=msg)
    db.commit()
    return {"ok": True, "message": msg}


@router.api_route("/api/points/afdian/webhook/{secret}", methods=["GET", "POST"])
async def afdian_webhook(secret: str, request: Request, db: Session = Depends(get_db)):
    """爱发电订单实时回调。

    爱发电的 webhook 不带签名，所以把密钥放在 URL 路径里做能力校验；
    但**路径密钥只是第一道门**：报文内容一概不采信，只用其中的订单号
    回查爱发电官方接口，以官方数据决定金额、留言和归属。
    因此地址泄露的最坏后果是「别人能触发一次真实订单核对」，拿不到积分。
    """
    import hmac as _hmac

    from app import afdian

    want = afdian.webhook_secret(db)
    if not want:
        # 理论上不会为空（会自动生成），兜底仍按未开通处理
        raise HTTPException(status_code=404, detail="Not Found")
    if not _hmac.compare_digest(secret, want):
        raise HTTPException(status_code=403, detail="forbidden")

    # 爱发电后台保存/测试时会先发 GET，不带报文，只校验地址可达：
    # 必须回 2xx + JSON（至少 {"ec":200}），否则它判定「Webhook 返回非 2xx」不让保存。
    if request.method == "GET":
        return {"ec": 200, "em": "ok"}

    raw = await request.body()
    order_no = ""
    try:
        body = json.loads(raw.decode("utf-8") or "{}")
        data = body.get("data") if isinstance(body.get("data"), dict) else body
        order = data.get("order") if isinstance(data.get("order"), dict) else data
        order_no = str(order.get("out_trade_no") or "").strip()
    except Exception:
        order_no = ""
    if not order_no:
        return {"ec": 200, "em": "ok", "handled": False, "message": "报文无订单号，已忽略"}

    if not afdian.enabled():
        return {"ec": 200, "em": "ok", "handled": False, "message": "爱发电通道未启用"}

    ok, msg, pts = afdian.handle_paid_order(db, order_no)
    logger.info("爱发电实时回调 %s -> %s（%s）", order_no[-8:], ok, msg)
    return {"ec": 200, "em": "ok", "handled": ok, "points": pts, "message": msg}


@router.post("/api/admin/afdian/sync")
def afdian_sync(request: Request, db: Session = Depends(get_db)):
    """手动触发爱发电订单对账（管理员）。"""
    _require_admin(request, db)
    from app import afdian
    if not afdian.enabled():
        raise HTTPException(status_code=400, detail="未配置爱发电 API")
    ok, total = afdian.sync_pending(db)
    return {"ok": True, "verified": ok, "checked": total}
