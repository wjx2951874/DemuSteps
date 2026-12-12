# -*- coding: utf-8 -*-
"""积分计费（2026-11-01 定稿，用户多轮确认）：

规则（用户原话整理）：
- 积分归属 Demu 账户总池；按 Zepp Life 账号独立计费
- 绑定账号：一次性扣 5 积分（余额不足拒绝绑定）
- 日费：当日首次成功刷步扣 1 积分（买当日 25 次额度），当天不刷不扣
- 免日费条件看「累计实际扣掉的积分」：日费 + 超额档位费合计累计满 10 积分即免
  （不是按天数，也不是按次数 —— 阶梯费也算进去，所以一天刷很多次当天就可能扣满 10 分）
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

from sqlalchemy import func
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
FORCE_REBIND_FEE = 10  # 强制换绑：从别人账户名下抢过来的一次性费用（含绑定费，不再另扣 5）
DAILY_FEE = 1          # 日费：当日首次刷步 1 积分，买当日 25 次额度
FREE_CREDIT = 10       # 累计实际扣满 N 积分（日费 + 超额档位合计）后免日费
FREE_TIMES = FREE_CREDIT  # 兼容新名
FREE_DAYS = FREE_CREDIT   # 兼容旧名
FREE_REQUESTS = 25     # 每日免费请求次数
TRIAL_REASON = "trial"
BIND_REASON = "bind"
REBIND_REASON = "rebind"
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


def grant_trial(db: Session, user_id: int, ip: str = "", device_id: str = "",
                email: str = "") -> tuple[bool, str]:
    """首次进入计费体系自动发放试用积分（仅一次）。

    防刷：先按「邮箱别名键 + 设备 + IP + 邮箱质量」算风险分，再分层处置
    （见 app.trial_guard）：低风险发满 10 分；中风险先发 6 分、首次刷步成功补 4 分；
    高风险不发（不影响充值后正常使用）。返回 (本次是否发了, 提示)。
    """
    from app.trial_guard import TRIAL_DEFER_FIRST, TRIAL_DEFER_REST, TRIAL_TOTAL_POINTS, evaluate, record

    pa = get_point_account(db, user_id)
    if pa.trial_granted:
        return False, ""

    score, reasons, tier = evaluate(db, user_id, email=email, ip=ip, device_id=device_id)
    record(db, user_id, email=email, ip=ip, device_id=device_id, score=score, reasons=reasons, tier=tier)
    pa.trial_granted = True

    if tier == "denied":
        db.flush()
        return False, "试用积分未发放（" + ("；".join(reasons) or "命中风控") + "）"

    pts = TRIAL_TOTAL_POINTS if tier == "full" else TRIAL_DEFER_FIRST
    pa.points += pts
    ref = "注册试用赠送" if tier == "full" else "注册试用赠送（先发 6 分，首次刷步后补 4 分）"
    db.add(PointLog(user_id=user_id, delta=pts, reason=TRIAL_REASON, ref=ref))
    db.flush()
    if tier == "defer":
        return True, f"试用积分先发 {TRIAL_DEFER_FIRST} 分，首次刷步成功后再补 {TRIAL_DEFER_REST} 分"
    return True, ""


def balance(db: Session, user_id: int) -> int:
    pa = db.query(PointAccount).filter(PointAccount.user_id == user_id).first()
    return pa.points if pa else 0


def credit(db: Session, user_id: int, points: int, reason: str, ref: str = "",
           idem_key: str | None = None, account_id: int | None = None) -> None:
    """入账（兑换码/订单核销）

    idem_key 非空时由 point_logs 唯一索引兜底：同一笔支付无论被回调、
    轮询自愈或人工补账触发多少次，第二次插入必然冲突（抛 IntegrityError），
    调用方回滚即可，不会重复加积分。
    """
    pa = get_point_account(db, user_id)
    pa.points += points
    pa.total_recharged += points
    db.add(PointLog(user_id=user_id, delta=points, reason=reason, ref=ref,
                    account_id=account_id, idem_key=idem_key))
    db.flush()


def charge(db: Session, user_id: int, points: int, reason: str, ref: str = "",
           idem_key: str | None = None, account_id: int | None = None) -> bool:
    """扣费；余额不足返回 False（不扣）。idem_key 同 credit，用于冲正幂等。"""
    pa = get_point_account(db, user_id)
    if pa.points < points:
        return False
    pa.points -= points
    db.add(PointLog(user_id=user_id, delta=-points, reason=reason, ref=ref,
                    account_id=account_id, idem_key=idem_key))
    db.flush()
    return True


# ---- 绑定校验 ----

def bind_check_and_charge(db: Session, user_id: int, ip: str = "", device_id: str = "",
                          email: str = "") -> tuple[bool, str]:
    """绑定账号前：发放试用 + 校验余额 ≥ 5 并扣费。返回 (ok, 提示)"""
    granted, trial_reason = grant_trial(db, user_id, ip=ip, device_id=device_id, email=email)
    pa = get_point_account(db, user_id)
    if pa.points < BIND_FEE:
        prefix = f"{trial_reason}。" if trial_reason else ""
        return False, (f"{prefix}绑定账号需 {BIND_FEE} 积分，当前余额 {pa.points} 积分，"
                       "充值后即可绑定（试用不发放不影响正常使用）")
    charge(db, user_id, BIND_FEE, BIND_REASON, "绑定 Zepp Life 账号")
    return True, ""


def force_rebind_check_and_charge(db: Session, user_id: int, ip: str = "", device_id: str = "",
                                  email: str = "") -> tuple[bool, str]:
    """强制换绑：校验余额 ≥ 10 并扣费（这 10 积分已含绑定费，不再另扣 5）。"""
    grant_trial(db, user_id, ip=ip, device_id=device_id, email=email)
    pa = get_point_account(db, user_id)
    if pa.points < FORCE_REBIND_FEE:
        return False, (f"强制换绑需 {FORCE_REBIND_FEE} 积分，当前余额 {pa.points} 积分，"
                       f"请先充值（也可登录原 Demu 账户继续使用该账号）")
    charge(db, user_id, FORCE_REBIND_FEE, REBIND_REASON, "强制换绑 Zepp Life 账号")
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


def _acct_label(acct) -> str:
    """流水里的账号标识：备注名 + 脱敏后的 Zepp 账号（138****8888 / zh***@qq.com）。"""
    note = (getattr(acct, "note", None) or "").strip()
    masked = ""
    try:
        from app.security import decrypt_zepp_secret
        raw = decrypt_zepp_secret(acct.zepp_user) or ""
        masked = _mask_account(raw)
    except Exception:
        masked = ""
    if note and masked:
        return f"{note}（{masked}）"
    return note or masked or f"账号 {acct.id}"


def _mask_account(raw: str) -> str:
    """手机号/邮箱脱敏：13812345678 → 138****5678；abc@x.com → a***@x.com"""
    v = (raw or "").strip()
    if not v:
        return ""
    if "@" in v:
        name, _, domain = v.partition("@")
        keep = name[:1]
        return f"{keep}***@{domain}"
    if len(v) >= 7:
        return f"{v[:3]}****{v[-4:]}"
    return v[:2] + "***"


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
        paid_total = paid_credit(db, acct.id)
        within_free_days = paid_total < FREE_CREDIT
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
            "daily_fee_paid": paid_total,
            "free_credit": FREE_CREDIT,
        })
    return out


def daily_fee_pending_ids(db: Session, user_id: int) -> list[int]:
    """今天仍要收「首次刷步 1 积分」的账号 id 列表（日费是分账户的，不能只给一个布尔）。

    规则：当日首次刷步收 1 积分（含 25 次额度）；累计已付满 10 积分（日费+阶梯）后不再收。
    所以只有「还没扣满 10 积分 + 今天还没扣过日费」的账号才会出现在列表里。
    """
    today = today_cst_str()
    out: list[int] = []
    accounts = db.query(ZeppAccount).filter(ZeppAccount.user_id == user_id).all()
    for acct in accounts:
        if paid_credit(db, acct.id) >= FREE_CREDIT:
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


def paid_credit(db: Session, account_id: int) -> int:
    """该账号「累计实际扣掉」的积分（日费 + 超额档位，扣除刷步失败退款）。

    免日费的唯一判据：累计净扣满 FREE_CREDIT（10）分。
    阶梯费也算在内 —— 一天刷很多次、档位费叠加到 10 分，当天就付满。
    新流水按 account_id 精确汇总；老流水（account_id 为空）按 ref 前缀兜底。
    """
    new = db.query(func.coalesce(func.sum(PointLog.delta), 0)).filter(
        PointLog.reason.in_([DAILY_REASON, OVERUSE_REASON, "refund"]),
        PointLog.account_id == account_id,
    ).scalar() or 0
    old = db.query(func.coalesce(func.sum(PointLog.delta), 0)).filter(
        PointLog.reason.in_([DAILY_REASON, OVERUSE_REASON, "refund"]),
        PointLog.account_id.is_(None),
        PointLog.ref.like(f"账号 {account_id} %"),
    ).scalar() or 0
    return max(0, -int(new + old))


def _daily_due(db: Session, account_id: int) -> int:
    """当日首次刷步的日费：累计已付满 10 积分的账号免收。"""
    return 0 if paid_credit(db, account_id) >= FREE_CREDIT else DAILY_FEE


def _tier_due(u, next_count: int) -> int:
    """每日 25 次免费额度 + 超额档位（跨档一次性收费，不重复累积）。"""
    new_idx = tier_index(next_count)
    return tier_fee(new_idx) if new_idx > u.last_tier else 0


def request_due(db: Session, user_id: int, account_id: int) -> tuple[bool, str, int]:
    """刷步前预检（不预扣）：本次成功后需扣多少积分。余额不足直接拒绝。"""
    grant_trial(db, user_id)
    pa = get_point_account(db, user_id)
    today = today_cst_str()
    u = _usage(db, account_id, today)
    acct = db.get(ZeppAccount, account_id)
    daily = _daily_due(db, account_id) if not u.daily_charged else 0
    due = daily + _tier_due(u, u.count + 1)
    if due > 0 and pa.points < due:
        return False, f"本次需要 {due} 积分，当前余额 {pa.points} 积分，请先充值", due
    return True, "", due


def reserve_request(db: Session, user_id: int, account_id: int) -> tuple[bool, str, int]:
    """刷步前「占位 + 预扣」：count 先原子 +1 落盘，再按日费/阶梯算费并立即扣。

    刷步失败调 release_request 退分退次；成功则什么都不用做（已扣）。
    """
    grant_trial(db, user_id)
    today = today_cst_str()
    u = _usage(db, account_id, today)
    u.count += 1
    db.commit()                      # 关键：立即落盘，并发请求才能看到新值
    db.refresh(u)

    acct = db.get(ZeppAccount, account_id)
    daily_due = 0 if u.daily_charged else _daily_due(db, account_id)
    tier_due = _tier_due(u, u.count)
    due = daily_due + tier_due
    if due > 0:
        pa = get_point_account(db, user_id)
        if pa.points < due:
            u.count -= 1
            db.commit()
            return False, f"本次需要 {due} 积分，当前余额 {pa.points} 积分，请先充值", 0
        ref = f"{_acct_label(acct)} · 当日第 {u.count} 次"
        if daily_due:
            charge(db, user_id, daily_due, DAILY_REASON, ref, account_id=account_id)
            u.daily_charged = True
        if tier_due:
            charge(db, user_id, tier_due, OVERUSE_REASON, ref, account_id=account_id)
            u.last_tier = tier_index(u.count)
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
        db.add(PointLog(user_id=user_id, delta=due, reason="refund", account_id=account_id,
                        ref=f"{_acct_label(db.get(ZeppAccount, account_id)) if db.get(ZeppAccount, account_id) else f'账号 {account_id}'} · 刷步失败退款"))
        # 退款流水计入累计净扣，累计满额判定会自动回退，无需额外处理
    db.commit()


def settle_request(db: Session, user_id: int, account_id: int, due: int) -> None:
    """（预检路径 request_due 专用）成功后计次 + 扣费。

    reserve_request 路径已经预扣，绝对不能再调这个，否则双扣。
    """
    today = today_cst_str()
    u = _usage(db, account_id, today)
    u.count += 1
    _acct = db.get(ZeppAccount, account_id)
    ref = f"{_acct_label(_acct) if _acct else f'账号 {account_id}'} · 当日第 {u.count} 次"
    daily_due = 0 if u.daily_charged else _daily_due(db, account_id)
    if daily_due and due >= daily_due:
        charge(db, user_id, DAILY_FEE, DAILY_REASON, ref, account_id=account_id)
        u.daily_charged = True
        due -= DAILY_FEE
    if due > 0:
        charge(db, user_id, due, OVERUSE_REASON, ref, account_id=account_id)
        u.last_tier = tier_index(u.count)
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
        if int(exist.user_id or 0) == int(user_id):
            return False, "该订单号已登记，正在处理", exist
        # 订单已归属别人：只给脱敏账户 + 客服邮箱，绝不回显完整邮箱
        from app import afdian
        addr = ""
        try:
            addr = afdian.account_email(int(exist.user_id), db)
        except Exception:
            addr = ""
        who = f"（{afdian._mask_email(addr)}）" if addr else ""
        return False, (f"这个订单已经归属另一个账户{who}，积分不会重复发放。"
                       f"如果这笔钱确实是你付的，请联系客服 {afdian.support_email(db)} 核对。"), exist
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
