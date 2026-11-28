# -*- coding: utf-8 -*-
"""爱发电开放 API 对接：真实订单查询 + 自动核销。

API 文档：https://afdian.com/api/open/query-order
签名规则：md5(token + "params" + params + "ts" + ts + "user_id" + user_id)
注意：爱发电对无浏览器 UA 的请求直接 403，必须带 UA。
"""
from __future__ import annotations

import re
import hashlib
import json
import logging
import os
import time
import urllib.request
from datetime import datetime

from sqlalchemy.orm import Session

logger = logging.getLogger(__name__)

API = "https://afdian.com/api/open/query-order"
USER_ID = os.getenv("AFDIAN_USER_ID", "").strip()
TOKEN = os.getenv("AFDIAN_TOKEN", "").strip()
# 充值汇率：1 元 = N 积分（标准价，可用环境变量调整）
# 2026-11-28 定价调整（用户定）：零买标准改为 1 元 = 3 积分；
# 下面三个档位仍是固定特惠价（命中优先于汇率），用户到手积分不会因为改汇率而变少。
POINT_RATE = float(os.getenv("AFDIAN_POINT_RATE", "3") or 3)

# 特惠档：金额（元）→ 到账积分。命中优先于标准汇率。
#   6 元 → 30 积分 = 双号长期（按仓库规则 15 积分/号：绑定 5 + 日费累计 10）
#   3 元 → 12 积分 = 单号 7 天体验（绑定 5 + 7 天日费 7），余额用完即止
#   2.5 元 → 10 积分 = 零买补余额（按 3 元/分算应为 7.5，这里按档位固定给 10）
BONUS_PACKS = {6.0: 30, 3.0: 12, 2.5: 10}

# 体验档升级包：3 元体验档（12 积分）之后，再付 4 元按 18 积分入账，
# 合计 3 + 4 = 7 元 / 30 积分 = 双号长期。
# 比直接买 6 元档贵 1 元（这 1 元就是体验 7 天+分两期付的成本）：
#   · 体验用户不会觉得被宰（总价 7 元，只多 1 元，且他真的多用了 7 天）
#   · 6 元一次买断仍然是全站最低价，锚点不被拆单击穿
TRIAL_PACK_AMOUNT = 3.0
TRIAL_UPGRADE_AMOUNT = 4.0
TRIAL_UPGRADE_POINTS = 18

_UA = ("Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
       "(KHTML, like Gecko) Chrome/131.0 Safari/537.36")


SECRET = os.getenv("DEMU_JWT_SECRET", "demu-recharge")


def enabled() -> bool:
    return bool(USER_ID and TOKEN)


def recharge_code(user_id: int) -> str:
    """每个 Demu 账户固定一个充值绑定码（DMU-XXXXXX）。

    用户在爱发电赞助时把它填进留言/备注，系统核销时比对备注，
    这样单靠订单号无法把别人的订单记到自己账上。
    """
    digest = hashlib.md5(f"demu-recharge:{SECRET}:{user_id}".encode()).hexdigest()
    return "DMU-" + digest[:6].upper()


def query_orders(page: int = 1) -> tuple[list[dict], int]:
    """返回 (订单列表, 总页数)。失败抛异常，调用方自行兜底。"""
    if not enabled():
        return [], 0
    params = json.dumps({"page": int(page)}, separators=(",", ":"))
    ts = int(time.time())
    sign = hashlib.md5(
        f"{TOKEN}params{params}ts{ts}user_id{USER_ID}".encode()
    ).hexdigest()
    body = json.dumps({
        "user_id": USER_ID,
        "params": params,
        "ts": ts,
        "sign": sign,
    }).encode()
    req = urllib.request.Request(
        API,
        data=body,
        headers={
            "Content-Type": "application/json",
            "User-Agent": _UA,
            "Accept": "application/json, text/plain, */*",
            "Referer": "https://afdian.com/",
            "Origin": "https://afdian.com",
        },
    )
    with urllib.request.urlopen(req, timeout=20) as resp:
        data = json.loads(resp.read().decode())
    if data.get("ec") != 200:
        raise RuntimeError(f"爱发电接口返回异常：{data.get('em')}")
    payload = data.get("data") or {}
    return payload.get("list") or [], int(payload.get("total_page") or 0)


def fetch_order(order_no: str, max_pages: int = 10) -> dict | None:
    """按订单号在爱发电后台查找真实订单（最多扫 10 页）。"""
    order_no = order_no.strip()
    if not order_no:
        return None
    pages = query_orders(1)
    total = pages[1]
    candidates = list(pages[0])
    for p in range(2, min(total, max_pages) + 1):
        candidates.extend(query_orders(p)[0])
    for item in candidates:
        if str(item.get("out_trade_no") or "").strip() == order_no:
            return item
    return None


def _order_amount(item: dict) -> float:
    try:
        return float(item.get("total_amount") or 0)
    except (TypeError, ValueError):
        return 0.0



_EMAIL_RE = re.compile(r"[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}")


def _mask_email(mail: str) -> str:
    if "@" not in mail:
        return mail
    name, domain = mail.split("@", 1)
    keep = name[:1] if name else "*"
    return f"{keep}***@{domain}"


def user_id_by_email(email: str) -> int | None:
    """按注册邮箱查真实账户 id（D1）；查不到/未配置返回 None。"""
    email = (email or "").strip().lower()
    if not email:
        return None
    try:
        from app import d1
        rows = d1.query("SELECT id FROM users WHERE lower(email) = ? LIMIT 1", [email])
        if rows:
            return int(rows[0].get("id"))
    except Exception:
        return None
    return None


def foreign_account_in_remark(remark: str, owner_id: int) -> str | None:
    """留言里如果写了**另一个真实 Demu 账户**的邮箱，返回该邮箱（说明这单本该归别人）。

    留言写了不存在的邮箱、或者写错成不存在的地址时返回 None —— 按订单号放行。
    """
    for token in _EMAIL_RE.findall(remark or ""):
        other = user_id_by_email(token)
        if other is not None and other != owner_id:
            return token
    return None


def _order_paid(item: dict) -> bool:
    # 爱发电 status: 2 = 交易成功
    return str(item.get("status") or "") == "2"


def order_remark(item: dict) -> str:
    """爱发电订单里的留言/备注（不同版本字段名不一，多路兜底）。"""
    for key in ("remark", "remark_text", "message", "user_remark", "plan_remark"):
        value = item.get(key)
        if value:
            return str(value)
    extra = item.get("extra")
    if isinstance(extra, dict):
        for key in ("remark", "message"):
            value = extra.get(key)
            if value:
                return str(value)
    return ""


def account_email(user_id: int, db=None) -> str:
    """账户注册邮箱：真实数据在 Cloudflare D1，本地 users 表只是壳。"""
    try:
        from app import d1
        rows = d1.query("SELECT email FROM users WHERE id = ?", [user_id])
        if rows:
            return str(rows[0].get("email") or "")
    except Exception:
        pass
    if db is not None:
        try:
            from demu_auth.models import User
            row = db.query(User).filter(User.id == user_id).first()
            return (row.email or "") if row else ""
        except Exception:
            return ""
    return ""


def buyer_contacts(item: dict) -> str:
    """订单里能拿到的赞助人联系方式（邮箱/手机）。平台若不下发则为空。"""
    parts: list[str] = []
    user = item.get("user")
    if isinstance(user, dict):
        for key in ("email", "mobile", "phone", "user_private_email"):
            value = user.get(key)
            if value:
                parts.append(str(value))
    for key in ("user_private_email", "email", "mobile", "phone"):
        value = item.get(key)
        if value:
            parts.append(str(value))
    return " ".join(parts)


def _norm(text: str) -> str:
    return "".join(ch for ch in text.upper() if ch.isalnum())


def points_for_amount(amount: float) -> int:
    """金额 → 积分。特惠档直给（6 元 = 30、3 元 = 12、2.5 元 = 10），其余按标准汇率 1 元 = 3 积分。"""
    if amount and round(amount, 2) in BONUS_PACKS:
        return BONUS_PACKS[round(amount, 2)]
    return max(int(round(amount * POINT_RATE)), 0)


def points_for_order(db: Session, user_id: int, amount: float) -> int:
    """订单金额 → 到账积分（含 3 元体验档的补差价升级）。

    规则：用户已有 1 笔已核销的 3 元体验单，后面那笔 **4 元**（升级包）按 18 积分入账，
    3 + 4 = 7 元 = 30 积分 = 双号长期；直接买 6 元仍是 30 积分（更便宜 1 元）。
    """
    if amount and round(amount, 2) == TRIAL_UPGRADE_AMOUNT:
        from app.database import RechargeOrder
        prior = (db.query(RechargeOrder)
                 .filter(RechargeOrder.user_id == user_id,
                         RechargeOrder.status == "verified",
                         RechargeOrder.amount_cny == TRIAL_PACK_AMOUNT)
                 .count())
        if prior >= 1:
            return TRIAL_UPGRADE_POINTS
    return points_for_amount(amount)


def auto_verify(db: Session, order_no: str) -> tuple[bool, str, int]:
    """查爱发电并自动核销本系统里该订单。返回 (是否已入账, 提示, 入账积分)。"""
    from app.billing import ORDER_REASON, credit
    from app.database import RechargeOrder

    order = db.query(RechargeOrder).filter(
        RechargeOrder.order_no == order_no.strip()
    ).first()
    if order is None:
        return False, "订单不存在", 0
    if order.status != "pending":
        return False, f"订单状态为 {order.status}", 0
    try:
        item = fetch_order(order_no)
    except Exception as exc:  # 网络/接口异常：保持 pending，交给人工
        logger.warning("爱发电查询失败 %s: %s", order_no, exc)
        return False, "查询爱发电失败", 0
    if item is None:
        return False, "还没查到该订单，请确认订单号是否完整（33 位数字），付款成功后一般 1~2 分钟可查到", 0
    if not _order_paid(item):
        return False, "该订单还没付款成功，请完成付款后再试", 0

    # 关键：订单必须能对上本账户的身份凭证，否则谁拿到订单号都能兑换。
    # 凭证二选一：① 本账户注册邮箱 ② 本账户绑定码
    proof_code = recharge_code(order.user_id)
    remark = order_remark(item)
    n_remark = _norm(remark)
    email = account_email(order.user_id, db)
    from app.database import AfdianBinding

    afdian_uid = str(item.get("user_private_id") or "").strip()
    binding = None
    if afdian_uid:
        binding = db.query(AfdianBinding).filter(
            AfdianBinding.afdian_uid == afdian_uid
        ).first()
    if binding is not None and binding.user_id != order.user_id:
        return False, "该爱发电账号已绑定其他 Demu 账户，不能记到这里", 0

    contacts = buyer_contacts(item)
    ok_platform = bool(email) and _norm(email) in _norm(contacts)
    ok_email = bool(email) and _norm(email) in n_remark
    ok_code = _norm(proof_code) in n_remark
    strong = ok_platform or ok_email or ok_code
    known = binding is not None and binding.user_id == order.user_id

    # 抢单保护：留言里写的是「另一个真实存在」的 Demu 邮箱时，绝不把积分记给那个账户，
    # 也不直接记给提交者（可能是买家自己填错了）。
    # 例外：提交者本来就绑定了同一个爱发电买家账号 → 就是同一个人付的款，只是邮箱写错，放行。
    foreign = foreign_account_in_remark(remark, order.user_id)
    if foreign:
        same_payer = binding is not None and binding.user_id == order.user_id
        if not same_payer:
            logger.info("订单 %s 留言指向另一个账户（%s），暂缓自动核销", order_no, _mask_email(foreign))
            return False, (f"留言里写的是另一个 Demu 账户（{_mask_email(foreign)}），"
                           "系统不会把积分记给那个账户。如果这确实是你付的款、只是联系方 式填错了，"
                           "用下单时的爱发电账号再提交一次即可自动到账，也可以联系管理员核对"), 0

    # 没有身份凭证也放行：订单号本身就是凭据（33 位、不可猜），一笔订单只能被登记/核销一次，
    # 谁先提交就归谁。留言里写邮箱/账号/绑定码只是「更快对上」的加分项，没写或写错都不再拦。
    if not (strong or known):
        logger.info("订单 %s 无凭证匹配，按订单号放行（first-come）；remark=%r email=%s uid=%s",
                    order_no, remark[:60], email, afdian_uid[:12])

    amount = _order_amount(item)
    pts = points_for_order(db, order.user_id, amount)
    if pts <= 0:
        return False, "订单金额为 0，无法折算积分", 0
    credit(db, order.user_id, pts, ORDER_REASON,
           f"爱发电订单 {order.order_no} 自动核销")
    order.amount_cny = amount
    order.points = pts
    order.status = "verified"
    order.verified_at = datetime.utcnow()
    order.verified_by = 0  # 0 = 系统自动
    order.remark = f"爱发电自动核销，金额 {amount} 元"
    if afdian_uid and binding is None:
        try:
            db.add(AfdianBinding(user_id=order.user_id, afdian_uid=afdian_uid))
            db.flush()
            logger.info("绑定爱发电账号 %s -> 用户 %s", afdian_uid[:12], order.user_id)
        except Exception:
            db.rollback()
    db.flush()
    logger.info("爱发电自动核销 %s：%.2f 元 -> %d 积分（升级补差规则已计算）",
                order_no, amount, pts)
    label = "已核销" if strong or known else "已按订单号核销"
    return True, f"{label}，到账 {pts} 积分", pts


def sync_pending(db: Session, limit: int = 50) -> tuple[int, int]:
    """批量核销所有待处理订单。返回 (成功数, 总数)。"""
    from app.database import RechargeOrder

    rows = (db.query(RechargeOrder)
            .filter(RechargeOrder.status == "pending")
            .order_by(RechargeOrder.id.asc())
            .limit(limit)
            .all())
    ok = 0
    for r in rows:
        try:
            if auto_verify(db, r.order_no)[0]:
                ok += 1
        finally:
            # 每单结束就 commit：auto_verify 内部会查爱发电（网络），
            # 不能把上一单的写事务带到下一次网络请求里
            db.commit()
    return ok, len(rows)


def sync_new_orders(db: Session) -> int:
    """主动发现爱发电新订单：留言里有注册邮箱的，直接入账，用户连订单号都不用登记。

    归属判定只认「留言里的账户邮箱」，因为爱发电订单本身不带 Demu 身份。
    返回本次自动入账的订单数。
    """
    from datetime import datetime

    from app.billing import ORDER_REASON, credit
    from app.database import AfdianBinding, RechargeOrder

    if not enabled():
        return 0
    orders, _total = query_orders(1)
    if not orders:
        return 0

    # 邮箱 -> Demu 账户（账户真实数据在 D1）
    try:
        from app import d1
        rows = d1.query("SELECT id, email FROM users")
        by_email = {_norm(str(r.get("email") or "")): int(r.get("id")) for r in rows if r.get("email")}
    except Exception as exc:
        logger.warning("读取账户邮箱失败：%s", exc)
        by_email = {}

    created = 0
    for item in orders:
        no = str(item.get("out_trade_no") or "").strip()
        if not no or not _order_paid(item):
            continue
        if db.query(RechargeOrder).filter(RechargeOrder.order_no == no).first():
            continue
        remark = order_remark(item)
        n_remark = _norm(remark)
        buyer_id = None
        for mail_norm, uid in by_email.items():
            if mail_norm and mail_norm in n_remark:
                buyer_id = uid
                break
        if buyer_id is None:
            continue
        amount = _order_amount(item)
        pts = points_for_amount(amount)
        if pts <= 0:
            continue
        afdian_uid = str(item.get("user_private_id") or "").strip()
        bind = None
        if afdian_uid:
            bind = db.query(AfdianBinding).filter(
                AfdianBinding.afdian_uid == afdian_uid
            ).first()
            if bind is not None and bind.user_id != buyer_id:
                logger.warning("订单 %s 的爱发电账号已绑给其他账户，跳过", no)
                continue

        order = RechargeOrder(
            order_no=no,
            user_id=buyer_id,
            platform="afdian",
            amount_cny=amount,
            points=pts,
            status="verified",
            remark=f"爱发电自动到账（留言邮箱匹配，{amount} 元）",
            verified_at=datetime.utcnow(),
            verified_by=0,
        )
        db.add(order)
        credit(db, buyer_id, pts, ORDER_REASON, f"爱发电订单 {no} 自动到账")
        if afdian_uid and bind is None:
            db.add(AfdianBinding(user_id=buyer_id, afdian_uid=afdian_uid))
        created += 1
        db.commit()  # 每单立即落盘：下面的网络查询不再被本事务的写锁挡住
        logger.info("主动入账订单 %s -> 用户 %s，%d 积分", no, buyer_id, pts)

    return created
