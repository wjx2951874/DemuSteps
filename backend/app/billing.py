# -*- coding: utf-8 -*-
"""积分计费（2026-11-01 定稿，用户多轮确认）：

规则（用户原话整理）：
- 积分归属 Demu 账户总池；按 Zepp Life 账号独立计费
- 绑定账号：一次性扣 5 积分（余额不足拒绝绑定）
- 日费：每个账号前 10 个「付费刷步日」——每天首次成功刷步扣 1 积分（= 买当日 25 次请求额度）
  累计扣满 10 积分（即 10 个付费刷步日）后免日费；没刷的日子不消耗，失败当日首次不扣
- 满额后：每日 25 次内不收费（不写「永久」，文案写平台保留调整权）；超额档位费照旧
- 任何时段超额阶梯（跨档才扣，不重复累积）：
    26~100 次   → 扣 2 积分
    101~200 次  → 扣 3 积分
    201~500 次  → 扣 5 积分
    501 起每 500 次 → 扣 5 积分（以此类推）
- 「次」= 每小时增量写入请求（渐进式刷步一天最多 24 次，超额基本为恶意）
- 试用 = 注册赠送积分（够绑定 + 体验几天），首次进入计费体系时自动发放
- 充值：兑换码 / 爱发电订单号（人工或自动核销）
- 价目（2026-11-14 定，见 docs/PAYMENT.md）：6 元 = 30 积分（单价最低，锚点）；
  3 元 = 12 积分（单号 7 天体验）；零买 10 积分 = 2.5 元
"""
from datetime import date, datetime

from app.tzutil import today_cst, today_cst_str, to_cst_date

from sqlalchemy.orm import Session

from app.database import (
    AccountDailyUsage,
    PointAccount,
    PointLog,
    RechargeOrder,
    RedeemCode,
    ZeppAccount,
)

# ---- 费率常量（可按运营调整） ----
TRIAL_POINTS = 10      # 注册试用赠送：绑定 5 + 体验 5 天
BIND_FEE = 5           # 绑定一个 Zepp Life 账号的费用
DAILY_FEE = 1          # 日费：每个付费刷步日 1 积分（买当日 25 次额度）
FREE_DAYS = 10         # 付费刷步日上限：累计扣满 N 积分（= N 个付费刷步日）后免日费
FREE_REQUESTS = 25     # 每日免费请求次数
TRIAL_REASON = "trial"
BIND_REASON = "bind"
DAILY_REASON = "daily"
OVERUSE_REASON = "overuse"
REDEEM_REASON = "redeem"
ORDER_REASON = "order"
ADMIN_REASON = "admin"


def tier_index(count: int) -> int:
    """当日累计请求次数 → 超额档位序号（0=未超）"""
    if count <= FREE_REQUESTS:
        return 0
    if count <= 100:
        return 1
    if count <= 200:
        return 2
    if count <= 500:
        return 3
    return (count - 501) // 500 + 4


def tier_fee(idx: int) -> int:
    """档位序号 → 跨入该档时一次性费用"""
    if idx <= 0:
        return 0
    if idx == 1:
        return 2
    if idx == 2:
        return 3
    return 5  # 第 3 档起（201 次以上）每档 5 积分，每 500 次一档


# ---- 积分账户 ----

def get_point_account(db: Session, user_id: int) -> PointAccount:
    pa = db.query(PointAccount).filter(PointAccount.user_id == user_id).first()
    if pa is None:
        pa = PointAccount(user_id=user_id, points=0, total_recharged=0)
        db.add(pa)
        db.flush()
    return pa


def grant_trial(db: Session, user_id: int) -> None:
    """首次进入计费体系自动发放试用积分（注册即送，仅一次）"""
    pa = get_point_account(db, user_id)
    if not pa.trial_granted:
        pa.points += TRIAL_POINTS
        pa.trial_granted = True
        db.add(PointLog(user_id=user_id, delta=TRIAL_POINTS, reason=TRIAL_REASON, ref="注册试用赠送"))
        db.flush()


def balance(db: Session, user_id: int) -> int:
    pa = db.query(PointAccount).filter(PointAccount.user_id == user_id).first()
    return pa.points if pa else 0


def credit(db: Session, user_id: int, points: int, reason: str, ref: str = "") -> None:
    """入账（兑换码/订单核销）"""
    pa = get_point_account(db, user_id)
    pa.points += points
    pa.total_recharged += points
    db.add(PointLog(user_id=user_id, delta=points, reason=reason, ref=ref))
    db.flush()


def charge(db: Session, user_id: int, points: int, reason: str, ref: str = "") -> bool:
    """扣费；余额不足返回 False（不扣）"""
    pa = get_point_account(db, user_id)
    if pa.points < points:
        return False
    pa.points -= points
    db.add(PointLog(user_id=user_id, delta=-points, reason=reason, ref=ref))
    db.flush()
    return True


# ---- 绑定校验 ----

def bind_check_and_charge(db: Session, user_id: int) -> tuple[bool, str]:
    """绑定账号前：发放试用 + 校验余额 ≥ 5 并扣费。返回 (ok, 提示)"""
    grant_trial(db, user_id)
    pa = get_point_account(db, user_id)
    if pa.points < BIND_FEE:
        return False, f"绑定账号需 {BIND_FEE} 积分，当前余额 {pa.points} 积分，请先充值"
    charge(db, user_id, BIND_FEE, BIND_REASON, "绑定 Zepp Life 账号")
    return True, ""


# ---- 刷步请求计费（每账号每日独立） ----

def _usage(db: Session, account_id: int, today: str) -> AccountDailyUsage:
    u = db.query(AccountDailyUsage).filter(
        AccountDailyUsage.account_id == account_id,
        AccountDailyUsage.date == today,
    ).first()
    if u is None:
        u = AccountDailyUsage(account_id=account_id, date=today, count=0)
        db.add(u)
        db.flush()
    return u


def account_usage(db: Session, user_id: int) -> list[dict]:
    """每个 Zepp Life 账号今天的计次情况 + 下一次请求的费用，供前端给「今日第 N 次」提示。"""
    today = today_cst_str()
    out: list[dict] = []
    accounts = db.query(ZeppAccount).filter(ZeppAccount.user_id == user_id).all()
    for acct in accounts:
        u = db.query(AccountDailyUsage).filter(
            AccountDailyUsage.account_id == acct.id,
            AccountDailyUsage.date == today,
        ).first()
        used = u.count if u else 0
        last_tier = u.last_tier if u else 0
        next_no = used + 1
        new_idx = tier_index(next_no)
        tier_due = tier_fee(new_idx) if new_idx > last_tier else 0
        within_free_days = (acct.paid_days or 0) < FREE_DAYS
        daily_due = 0
        if within_free_days and not (u and u.daily_charged):
            daily_due = DAILY_FEE
        out.append({
            "id": acct.id,
            "label": acct.note or f"账号 {acct.id}",
            "used": used,
            "next_no": next_no,
            "daily_due": daily_due,
            "tier_due": tier_due,
            "next_due": daily_due + tier_due,
            "free_requests": FREE_REQUESTS,
            "within_free_days": within_free_days,
            "daily_fee_paid": (acct.paid_days or 0) * DAILY_FEE,
        })
    return out


def daily_fee_pending_ids(db: Session, user_id: int) -> list[int]:
    """今天仍要收「首次刷步 1 积分」的账号 id 列表（日费是分账户的，不能只给一个布尔）。

    规则：每个账号累计 10 个「付费刷步日」（当天第一次请求收 1 积分，含当日 25 次额度）；
    没刷的日子不消耗天数。已经刷过的账号当天不再收。
    """
    today = today_cst_str()
    out: list[int] = []
    accounts = db.query(ZeppAccount).filter(ZeppAccount.user_id == user_id).all()
    for acct in accounts:
        if (acct.paid_days or 0) >= FREE_DAYS:
            continue
        u = db.query(AccountDailyUsage).filter(
            AccountDailyUsage.account_id == acct.id,
            AccountDailyUsage.date == today,
        ).first()
        if u is None or not u.daily_charged:
            out.append(acct.id)
    return out


def daily_fee_pending(db: Session, user_id: int) -> bool:
    return bool(daily_fee_pending_ids(db, user_id))


def request_due(db: Session, user_id: int, account_id: int) -> tuple[bool, str, int]:
    """刷步前预检：本次请求成功后需扣多少积分（日费 + 新档位费）。

    返回 (是否放行, 拒绝原因, 预计扣费)。余额不足直接拒绝本次刷步。
    """
    grant_trial(db, user_id)
    pa = get_point_account(db, user_id)
    today = today_cst_str()
    u = _usage(db, account_id, today)

    due = 0
    # 日费：还没扣满 10 积分的账号，当日首个成功请求收 1 积分
    acct = db.get(ZeppAccount, account_id)
    if acct is not None:
        if (acct.paid_days or 0) < FREE_DAYS and not u.daily_charged:
            due += DAILY_FEE
    # 超额档位费：跨入新档收新档费用（不重复累积）
    new_idx = tier_index(u.count + 1)
    if new_idx > u.last_tier:
        due += tier_fee(new_idx)

    if due > 0 and pa.points < due:
        return False, f"本次需要 {due} 积分，当前余额 {pa.points} 积分，请先充值", due
    return True, "", due


def reserve_request(db: Session, user_id: int, account_id: int) -> tuple[bool, str, int]:
    """刷步前「占位 + 预扣」：并发安全的版本，替代 request_due/settle_request 的两段式。

    为什么改：原来的流程是「先预检、再刷步、成功后才结算」，两个并发请求会
    读到同一个 count 和同一个 last_tier，于是 26~100 次那档的 2 积分只被扣一次，
    剩下的全白刷 —— 积分机制能被并发打穿。这里改成：
      count 先原子 +1 并立即 commit（其他请求马上能看见），再按新 count 算费并**预扣**，
      余额不够就立刻回滚这次占位并拒绝。刷步失败再调 release_request 退钱退次。
    """
    grant_trial(db, user_id)
    today = today_cst_str()
    u = _usage(db, account_id, today)
    u.count += 1
    db.commit()                      # 关键：立即落盘，并发请求才能看到新值
    db.refresh(u)

    daily_due = 0
    tier_due = 0
    acct = db.get(ZeppAccount, account_id)
    if acct is not None and not u.daily_charged and (acct.paid_days or 0) < FREE_DAYS:
        daily_due = DAILY_FEE
    new_idx = tier_index(u.count)
    if new_idx > u.last_tier:
        tier_due = tier_fee(new_idx)

    due = daily_due + tier_due
    if due > 0:
        pa = get_point_account(db, user_id)
        if pa.points < due:
            u.count -= 1
            db.commit()
            return False, f"本次需要 {due} 积分，当前余额 {pa.points} 积分，请先充值", 0
        ref = f"账号 {account_id} 当日第 {u.count} 次请求"
        if daily_due:
            charge(db, user_id, daily_due, DAILY_REASON, ref)
            u.daily_charged = True
            if acct is not None:
                # 只有真扣了日费才记一个「已付费刷步日」，没刷的日子不消耗天数
                acct.paid_days = (acct.paid_days or 0) + 1
        if tier_due:
            charge(db, user_id, tier_due, OVERUSE_REASON, ref)
            u.last_tier = new_idx
    db.commit()
    return True, "", due


def release_request(db: Session, user_id: int, account_id: int, due: int) -> None:
    """刷步失败时回滚：次数 -1，预扣的积分原路退回（失败不该收钱）"""
    today = today_cst_str()
    u = _usage(db, account_id, today)
    u.count = max(0, u.count - 1)
    if due > 0:
        # 退款只还余额，不能算「充值」（以前走 credit() 会把累计充值一起顶上去）
        pa = get_point_account(db, user_id)
        pa.points += due
        db.add(PointLog(user_id=user_id, delta=due, reason="refund",
                        ref=f"账号 {account_id} 刷步失败退款"))
    # 当日第一次请求就失败：这笔日费没换来服务，撤销这个「已付费刷步日」，别让用户白掉一天
    if u.count == 0 and u.daily_charged:
        u.daily_charged = False
        acct = db.get(ZeppAccount, account_id)
        if acct is not None and (acct.paid_days or 0) > 0:
            acct.paid_days -= 1
    db.commit()


def settle_request(db: Session, user_id: int, account_id: int, due: int) -> None:
    """刷步成功后：计次 + 扣费（日费 + 新档位费，分开记流水）"""
    today = today_cst_str()
    u = _usage(db, account_id, today)
    u.count += 1
    new_idx = tier_index(u.count)
    if new_idx > u.last_tier:
        u.last_tier = new_idx
    ref = f"账号 {account_id} 当日第 {u.count} 次请求"
    # 日费：当日首次请求且累计还没扣满 10 积分
    if not u.daily_charged and due >= DAILY_FEE:
        u.daily_charged = True
        charge(db, user_id, DAILY_FEE, DAILY_REASON, ref)
        acct = db.get(ZeppAccount, account_id)
        if acct is not None:
            acct.paid_days = (acct.paid_days or 0) + 1
        due -= DAILY_FEE
    # 超额档位费
    if due > 0:
        charge(db, user_id, due, OVERUSE_REASON, ref)
    db.flush()


# ---- 兑换码 / 订单 ----

def redeem_code(db: Session, user_id: int, code: str) -> tuple[bool, str]:
    """兑换码兑换：成功则入账。返回 (ok, 提示)"""
    c = db.query(RedeemCode).filter(RedeemCode.code == code.strip().upper()).first()
    if c is None or c.status == "disabled":
        return False, "兑换码无效"
    if c.status == "used":
        return False, "兑换码已被使用"
    if c.expires_at is not None and c.expires_at < datetime.utcnow():
        return False, "兑换码已过期"
    credit(db, user_id, c.points, REDEEM_REASON, f"兑换码 {c.code}")
    c.status = "used"
    c.used_by = user_id
    c.used_at = datetime.utcnow()
    db.flush()
    return True, f"兑换成功，到账 {c.points} 积分"


def create_order(db: Session, user_id: int, order_no: str, platform: str,
                 amount_cny: float = 0, points: int = 0) -> tuple[bool, str, RechargeOrder | None]:
    """登记爱发电订单号（待核销）。重复订单号拒绝。"""
    if not order_no.strip():
        return False, "订单号不能为空", None
    exist = db.query(RechargeOrder).filter(RechargeOrder.order_no == order_no.strip()).first()
    if exist is not None:
        return False, "该订单号已登记", exist
    order = RechargeOrder(
        order_no=order_no.strip(),
        user_id=user_id,
        platform=platform,
        amount_cny=amount_cny,
        points=points,
        status="pending",
    )
    db.add(order)
    db.flush()
    return True, "订单已登记，等待核销到账", order


def revoke_order(db: Session, order_id: int, admin_id: int, note: str = "") -> tuple[bool, str]:
    """撤回一笔「已到账」的爱发电订单：扣回积分、订单标 void、留痕。

    余额不足也照样扣成负数（这是纠正错误入账，不是消费），账面上宁可负，
    也不能让错误订单继续挂着显示「已到账」。
    """
    from app.database import RechargeOrder

    order = db.get(RechargeOrder, order_id)
    if order is None:
        return False, "订单不存在"
    if order.status != "verified":
        return False, f"该订单当前是 {order.status}，只有已到账的才能撤回"
    pts = int(order.points or 0)
    pa = get_point_account(db, order.user_id)
    pa.points -= pts
    if pts > 0 and pa.total_recharged >= pts:
        pa.total_recharged -= pts
    db.add(PointLog(user_id=order.user_id, delta=-pts, reason=ADMIN_REASON,
                    ref=f"撤回订单 {order.order_no}" + (f"：{note}" if note else "")))
    order.status = "void"
    order.remark = ((order.remark or "") + f" | 管理员 {admin_id} 撤回" + (f"：{note}" if note else "")).strip()
    db.flush()
    return True, f"已撤回，扣回 {pts} 积分（余额 {pa.points}）"


def verify_order(db: Session, order_id: int, admin_id: int, approve: bool,
                 points: int | None = None) -> tuple[bool, str]:
    """管理员核销订单：approve=True 且积分入账。返回 (ok, 提示)"""
    order = db.get(RechargeOrder, order_id)
    if order is None:
        return False, "订单不存在"
    if order.status != "pending":
        return False, f"订单当前状态为 {order.status}，不可重复核销"
    if approve:
        pts = points if points is not None else order.points
        if pts <= 0:
            return False, "核销需指定大于 0 的积分数"
        credit(db, order.user_id, pts, ORDER_REASON, f"订单 {order.order_no} 核销")
        order.points = pts
        order.status = "verified"
        order.verified_at = datetime.utcnow()
        order.verified_by = admin_id
        db.flush()
        return True, f"订单核销成功，用户到账 {pts} 积分"
    order.status = "void"
    order.verified_at = datetime.utcnow()
    order.verified_by = admin_id
    db.flush()
    return True, "订单已驳回"
