# -*- coding: utf-8 -*-
"""Demu 刷步 - 支付宝直购积分（对接自建 DemuPay 网关）

链路：
  1. App 调 POST /api/points/demupay/order（带登录态）
     → 本服务用 DEMUPAY_SERVER_SECRET 签名，调 DemuPay /api/server/orders 建单
     → 把二维码内容包成 alipays:// 深链返回给 App，App 直接拉起支付宝
  2. 用户付款后，DemuPay 验签回调支付宝、确认到账，
     再用 DEMUPAY_PUSH_SECRET 签名推到 POST /api/points/demupay/notify
  3. 本接口验签 + 按订单号幂等入账（同一个订单号永远只会加一次积分）

为什么不让 App 直接调 DemuPay：
  密钥一旦打进 APK 就等于公开，任何人拿到就能免费给自己加分。
  所以 App 只认自己的登录态，服务器之间才用签名对话。
"""
import hashlib
import hmac
import json
import time
import urllib.error
import urllib.request
from datetime import datetime

from fastapi import APIRouter, Depends, HTTPException, Request
from pydantic import BaseModel, Field
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.billing import ORDER_REASON, balance, charge, credit, get_point_account
from app.database import PointLog, RechargeOrder
from app.deps import CurrentUser, get_current_user, get_db, get_optional_user

router = APIRouter(tags=["points"])

# ---- 配置（全部走环境变量，缺省即关闭该能力，不会半残运行） ----
import os

DEMUPAY_BASE_URL = (os.getenv("DEMUPAY_BASE_URL") or "").rstrip("/")
DEMUPAY_SERVER_SECRET = os.getenv("DEMUPAY_SERVER_SECRET") or ""
DEMUPAY_PUSH_SECRET = os.getenv("DEMUPAY_PUSH_SECRET") or ""
# 深链里的二维码图给 App 兜底显示用；公开地址（浏览器能打开的）
DEMUPAY_BASE_URL_PUBLIC = (os.getenv("DEMUPAY_PUBLIC_URL") or "https://pay.handemu.com").rstrip("/")

SKU_CACHE_TTL = 120
_sku_cache: dict = {"at": 0.0, "items": []}


def _enabled() -> bool:
    return bool(DEMUPAY_BASE_URL and DEMUPAY_SERVER_SECRET)


def _sign_call(method: str, path: str, body: dict | None = None, timeout: int = 15):
    """按 DemuPay 的约定签名：HMAC-SHA256(METHOD\\nPATH\\nTIMESTAMP\\nBODY)。

    body 必须与线上发出的字节完全一致，所以先序列化成字符串再发，
    不能交给 requests 自己 re-encode（顺序一变签名就对不上）。
    """
    raw = "" if body is None else json.dumps(body, separators=(",", ":"), ensure_ascii=False)
    ts = str(int(time.time()))
    msg = f"{method}\n{path}\n{ts}\n{raw}".encode("utf-8")
    sig = hmac.new(DEMUPAY_SERVER_SECRET.encode("utf-8"), msg, hashlib.sha256).hexdigest()

    req = urllib.request.Request(
        DEMUPAY_BASE_URL + path,
        data=(raw.encode("utf-8") if body is not None else None),
        method=method,
        headers={
            "Content-Type": "application/json",
            "X-Demupay-Timestamp": ts,
            "X-Demupay-Signature": sig,
        },
    )
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        detail = ""
        try:
            detail = e.read().decode("utf-8", "ignore")
        except Exception:
            pass
        raise HTTPException(status_code=502, detail=f"支付网关返回 {e.code}：{detail[:200]}")
    except Exception as e:
        raise HTTPException(status_code=502, detail=f"支付网关连接失败：{e}")


# 补差升级包：买过 3 元档（12 积分）的账户，可再补 4 元把当日档位补到 30 积分，
# 每账户仅一次；之后 4 元按普通 12 积分计。商品用名称识别，后台建商品时务必带「补差」二字。
UPGRADE_SKU_MARK = "补差"
SMALL_TIER_CNY = 3.0
SMALL_TIER_POINTS = 12
UPGRADE_TARGET_POINTS = 30


def is_upgrade_sku(name: str) -> bool:
    return UPGRADE_SKU_MARK in (name or "")


def upgrade_status(db: Session, user_id: int) -> tuple[bool, str]:
    """返回 (是否可买升级包, 不能买的原因)。原因只给日志/接口用，前端按布尔隐藏即可。"""
    bought_small = (
        db.query(RechargeOrder)
        .filter(
            RechargeOrder.user_id == user_id,
            RechargeOrder.status == "verified",
            RechargeOrder.amount_cny >= SMALL_TIER_CNY - 0.01,
            RechargeOrder.amount_cny < SMALL_TIER_CNY + 0.01,
        )
        .count()
    )
    if bought_small <= 0:
        return False, "only_for_3yuan"
    used = (
        db.query(RechargeOrder)
        .filter(
            RechargeOrder.user_id == user_id,
            RechargeOrder.status == "verified",
            RechargeOrder.remark.like(f"%{UPGRADE_SKU_MARK}%"),
        )
        .count()
    )
    if used > 0:
        return False, "already_used"
    return True, ""


def _fetch_skus() -> list[dict]:
    """从 DemuPay 拉「积分类」商品，短缓存，避免每次进积分页都打网关。"""
    now = time.time()
    if now - _sku_cache["at"] < SKU_CACHE_TTL and _sku_cache["items"]:
        return _sku_cache["items"]
    data = _sign_call("GET", "/api/products")
    items = []
    for p in data.get("products") or []:
        if (p.get("kind") or "card") != "points":
            continue
        points = p.get("points_per_unit") or 0
        # 描述用本地中性文案，避免网关商品名里残留旧措辞；保留网关原文做兜底替换
        raw_desc = (p.get("description") or "").replace("赞助", "充值")
        description = f"付款后 {points} 积分自动到账" if points > 0 else raw_desc
        name = p["name"]
        items.append({
            "id": p["id"],
            "name": name,
            "description": description,
            "price_cents": p["price_cents"],
            "points": points,
            "max_per_order": p.get("max_per_order") or 1,
            # 补差升级包：只有「买过 3 元档且没用过」的账户能买，前端据此隐藏
            "upgrade_only": is_upgrade_sku(name),
        })
    _sku_cache.update({"at": now, "items": items})
    return items


@router.get("/api/points/demupay/upgrade-eligible")
def upgrade_eligible(user: CurrentUser = Depends(get_current_user), db: Session = Depends(get_db)):
    """补 4 元升级到 30 积分：只有买过 3 元档且没用过升级包的账户可以买。"""
    ok, why = upgrade_status(db, user.id)
    return {"eligible": ok, "reason": why}


@router.get("/api/points/demupay/skus")
def list_skus(
    user: CurrentUser | None = Depends(get_optional_user),
    db: Session = Depends(get_db),
):
    """积分套餐列表（公开，未登录也能看价）。

    补差升级包按服务端登录态裁剪：没登录、没买过 3 元档、或者已经用过升级包，
    这一档都不会下发 —— 前端隐藏只是体验，这里才是真正的裁剪点，
    老版本客户端也不会看到一个自己买不了的档位。
    """
    if not _enabled():
        return {"enabled": False, "items": []}
    try:
        items = _fetch_skus()
    except HTTPException:
        return {"enabled": True, "items": []}
    allow_upgrade = bool(user) and upgrade_status(db, user.id)[0]
    if not allow_upgrade:
        items = [i for i in items if not i.get("upgrade_only")]
    return {"enabled": True, "items": items}


def _attach_dict(raw) -> dict:
    """把 attach 统一成 dict。

    网关早期会把对象存成「字符串套字符串」，所以这里最多解三层：
    拿到 str 就再 json.loads 一次，直到是 dict 或解析失败为止。
    """
    cur = raw
    for _ in range(4):
        if isinstance(cur, dict):
            return cur
        if not cur or not isinstance(cur, str):
            return {}
        try:
            cur = json.loads(cur)
        except Exception:
            return {}
    return cur if isinstance(cur, dict) else {}


class DemuPayOrderIn(BaseModel):
    product_id: int = Field(gt=0)
    qty: int = Field(default=1, ge=1, le=10)


@router.post("/api/points/demupay/order")
def create_demupay_order(
    data: DemuPayOrderIn,
    user: CurrentUser = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    """建单：金额与积分数以服务端拉到的商品为准，绝不信客户端传的价格。"""
    if not _enabled():
        raise HTTPException(status_code=400, detail="在线支付暂未开放")
    sku = next((s for s in _fetch_skus() if s["id"] == data.product_id), None)
    if sku is None:
        raise HTTPException(status_code=400, detail="套餐不存在或已下架")
    if data.qty > sku["max_per_order"]:
        raise HTTPException(status_code=400, detail=f"单笔最多 {sku['max_per_order']} 份")
    # 补差升级包：买过 3 元档才可买，且每账户一次；前端隐藏只是体验，这里才是真正的门禁
    if is_upgrade_sku(sku.get("name") or ""):
        if data.qty != 1:
            raise HTTPException(status_code=400, detail="升级包每账户只能买 1 份")
        ok, why = upgrade_status(db, user.id)
        if not ok:
            detail = ("这个升级包只对买过 3 元档的账户开放" if why == "only_for_3yuan"
                      else "升级包每账户只能用一次，你的账户已经用过了")
            raise HTTPException(status_code=400, detail=detail)

    points = sku["points"] * data.qty
    order = _sign_call("POST", "/api/server/orders", {
        "product_id": data.product_id,
        "qty": data.qty,
        "attach": {"user_id": user.id, "points": points},
        "buyer_ref": f"demu-{user.id}",
    })

    # 先落地一条待入账记录：网关出问题、推送丢失时，用户和管理员都能查得到这笔单。
    exist = db.query(RechargeOrder).filter(RechargeOrder.order_no == order["out_trade_no"]).first()
    if exist is None:
        db.add(RechargeOrder(
            order_no=order["out_trade_no"],
            user_id=user.id,
            platform="demupay",
            amount_cny=round(order["amount_cents"] / 100, 2),
            points=points,
            status="pending",
            remark=f"{sku['name']} x{data.qty}",
        ))
        db.commit()

    return {
        "ok": True,
        "order_no": order["out_trade_no"],
        "amount_cents": order["amount_cents"],
        "points": points,
        "expires_at": order.get("expires_at"),
        "alipays": order.get("deep_link") or "",
        "qr_url": (DEMUPAY_BASE_URL_PUBLIC + order["qr_png_url"]) if order.get("qr_png_url") else "",
    }


def _credit_once(db: Session, user_id: int, order_no: str, points: int,
                 amount_cny: float, remark: str) -> tuple[bool, str]:
    """按订单号幂等入账，并且**只认本地建单记录**。

    三道闸：
    1. 本地必须存在这笔订单（建单时已落 pending），凭空推过来的订单号一律拒绝；
    2. 订单归属必须与报文一致，积分数以本地记录为准，报文里的 points 不作数；
    3. 已入账 / 已冲正的订单不再入账 —— 退款后网关重推也不会把积分加回去。

    并发兜底交给 point_logs.idem_key 唯一索引：推送和 App 轮询同时到达时，
    后到的那次插入冲突，回滚后返回「已入账」，不会加两次。
    """
    row = (db.query(RechargeOrder)
           .filter(RechargeOrder.order_no == order_no)
           .first())
    if row is None:
        return False, "查无此订单，拒绝入账"
    if int(row.user_id) != int(user_id):
        return False, "订单归属与报文不一致"
    if row.status == "void":
        return False, "该订单已冲正，不再入账"
    if row.status == "verified":
        return False, "该订单已入账"

    local_points = int(row.points or 0)
    if local_points > 0 and points != local_points:
        # 报文声称的点数和本地建单不一致：以本地为准，不报错也不多给
        points = local_points
    if points <= 0:
        return False, "积分数异常，拒绝入账"

    local_amount = float(row.amount_cny or 0)
    if local_amount > 0 and abs(local_amount - amount_cny) > 0.01:
        amount_cny = local_amount

    ref = f"DemuPay {order_no}"
    try:
        credit(db, user_id, points, ORDER_REASON, ref, idem_key=f"pay:{order_no}")
    except IntegrityError:
        db.rollback()
        return False, "该订单已入账"

    row = (db.query(RechargeOrder)
           .filter(RechargeOrder.order_no == order_no)
           .first())
    if row is not None:
        row.status = "verified"
        row.points = points
        row.amount_cny = amount_cny
        row.remark = remark or row.remark
        row.verified_at = datetime.utcnow()
    db.commit()
    return True, f"到账 {points} 积分"


@router.get("/api/points/demupay/order/{order_no}")
def query_demupay_order(
    order_no: str,
    user: CurrentUser = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    """App 回前台后轮询这张单。

    三件事：查网关状态 → 确认这单是本人的（防越权看别人订单）→
    已付款但没收到推送时，这里直接补账（回调丢失的自愈路径）。
    """
    if not _enabled():
        raise HTTPException(status_code=400, detail="在线支付暂未开放")

    data = _sign_call("GET", f"/api/server/orders/{order_no}")
    attach = _attach_dict(data.get("attach"))
    if int(attach.get("user_id") or 0) != user.id:
        raise HTTPException(status_code=403, detail="订单不属于当前账户")

    points = int(data.get("points") or attach.get("points") or 0)
    amount_cny = round(int(data.get("amount_cents") or 0) / 100, 2)
    credited = False
    msg = ""

    if data.get("status") == "delivered":
        credited, msg = _credit_once(db, user.id, order_no, points, amount_cny,
                                     data.get("product_name") or "")

    return {
        "order_no": order_no,
        "status": data.get("status"),
        "points": points,
        "amount_cents": data.get("amount_cents"),
        "push_status": data.get("push_status") or "",
        "credited": credited,
        "message": msg,
        "balance": balance(db, user.id),
        # 原单未超时：透出支付深链，App 可对这张单重新拉起收银台继续付款，不新建订单
        "alipays": data.get("deep_link") or "",
        "qr_url": (DEMUPAY_BASE_URL_PUBLIC + data["qr_png_url"]) if data.get("qr_png_url") else "",
    }


@router.post("/api/points/demupay/notify")
async def demupay_notify(request: Request, db: Session = Depends(get_db)):
    """DemuPay 入账推送（服务间回调）。

    验签失败一律 401：这条链路能动用户余额，宁可拒掉也不能放过伪造请求。
    """
    raw = await request.body()
    sig = request.headers.get("x-demupay-signature") or ""
    if not DEMUPAY_PUSH_SECRET:
        raise HTTPException(status_code=503, detail="未配置推送密钥")
    want = hmac.new(DEMUPAY_PUSH_SECRET.encode("utf-8"), raw, hashlib.sha256).hexdigest()
    if not hmac.compare_digest(want, sig.lower()):
        raise HTTPException(status_code=401, detail="验签失败")

    try:
        body = json.loads(raw.decode("utf-8"))
        attach = _attach_dict(body.get("attach"))
        user_id = int(attach.get("user_id") or 0)
        points = int(body.get("points") or 0)
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(status_code=400, detail="报文格式错误")
    if user_id <= 0:
        raise HTTPException(status_code=400, detail="缺少 user_id")

    order_no = str(body.get("out_trade_no") or "")
    if not order_no or points <= 0:
        raise HTTPException(status_code=400, detail="订单号或积分数不合法")

    ok, msg = _credit_once(db, user_id, order_no, points,
                           round(int(body.get("amount_cents") or 0) / 100, 2),
                           body.get("product_name") or "")
    return {"ok": True, "credited": ok, "message": msg, "balance": balance(db, user_id)}


@router.get("/api/points/demupay/config")
def demupay_config():
    """给 App 判断「在线购买」按钮是否该显示。"""
    return {"enabled": _enabled()}

@router.post("/api/points/demupay/revoke")
async def demupay_revoke(request: Request, db: Session = Depends(get_db)):
    """退款冲正：把已经入账的积分扣回去（服务间回调）。

    和入账用同一把 PUSH_SECRET 验签；幂等键是 "DemuPay-revoke {订单号}"，
    同一张单重复回调只会扣一次，重试安全。
    余额不够时扣到 0 为止（不产生负数），差额在返回里说明。
    """
    raw = await request.body()
    sig = request.headers.get("x-demupay-signature") or ""
    if not DEMUPAY_PUSH_SECRET:
        raise HTTPException(status_code=503, detail="未配置推送密钥")
    want = hmac.new(DEMUPAY_PUSH_SECRET.encode("utf-8"), raw, hashlib.sha256).hexdigest()
    if not hmac.compare_digest(want, sig.lower()):
        raise HTTPException(status_code=401, detail="验签失败")

    try:
        body = json.loads(raw.decode("utf-8"))
        attach = _attach_dict(body.get("attach"))
        user_id = int(attach.get("user_id") or 0)
        points = int(body.get("points") or 0)
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(status_code=400, detail="报文格式错误")
    if user_id <= 0:
        raise HTTPException(status_code=400, detail="缺少 user_id")
    order_no = str(body.get("out_trade_no") or "")
    if not order_no or points <= 0:
        raise HTTPException(status_code=400, detail="订单号或积分数不合法")

    # 冲正也要先认本地订单：报文里的 user_id 不能覆盖真实归属，
    # 否则拿到密钥的人可以拿别人的订单号去扣别人的积分。
    row = db.query(RechargeOrder).filter(RechargeOrder.order_no == order_no).first()
    if row is None:
        return {"ok": False, "revoked": False, "message": "查无此订单",
                "balance": balance(db, user_id)}
    user_id = int(row.user_id)
    points = int(row.points or points) or points

    ref = f"DemuPay-revoke {order_no}"
    dup = db.query(PointLog).filter(PointLog.ref == ref).first()
    if dup is not None:
        return {"ok": True, "revoked": False, "message": "该订单已冲正",
                "balance": balance(db, user_id)}

    pa = get_point_account(db, user_id)
    cut = min(points, max(0, pa.points))
    try:
        if cut > 0:
            charge(db, user_id, cut, "refund", ref, idem_key=f"revoke:{order_no}")
        else:
            # 余额已经是 0：也要留一条流水占位，否则下次回调会重复尝试
            db.add(PointLog(user_id=user_id, delta=0, reason="refund", ref=ref,
                            idem_key=f"revoke:{order_no}"))
            db.flush()
    except IntegrityError:
        db.rollback()
        return {"ok": True, "revoked": False, "message": "该订单已冲正",
                "balance": balance(db, user_id)}

    row = db.query(RechargeOrder).filter(RechargeOrder.order_no == order_no).first()
    if row is not None:
        row.status = "void"

    db.commit()
    msg = f"已扣回 {cut} 积分" if cut > 0 else "余额为 0，无可扣积分"
    if cut < points:
        msg += f"（应扣 {points}，余额不足）"
    return {"ok": True, "revoked": cut > 0, "points": cut, "message": msg,
            "balance": balance(db, user_id)}
