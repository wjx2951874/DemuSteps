# -*- coding: utf-8 -*-
"""Demu 刷步 - Zepp Life 多账号管理路由

- 创建账号前必须通过 Zepp Life 凭据验证（verify_zepp，只登录不刷步）
- 更新密码时同样先验证新密码，验证通过才落库
- Zepp Life 账号本体不可修改（后期涉及积分/付费归属）
- note 为选填备注名：填了列表显示备注，未填回退脱敏账号
"""
import asyncio
import json

from fastapi import APIRouter, Depends, HTTPException, Request
from pydantic import BaseModel, Field
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.billing import (
    FORCE_REBIND_FEE,
    balance,
    bind_check_and_charge,
    force_rebind_check_and_charge,
)
from app.config import MAX_STEPS, MIN_STEPS
from app.database import AutomationRule, ZeppAccount, load_json
from app.deps import CurrentUser, get_current_user, get_db
from app.security import decrypt_zepp_secret, encrypt_zepp_secret, zepp_fingerprint
from app.zepp_client import verify_zepp
from demu_auth.security import mask_account
from datetime import timezone
from app.timeutil import bj_iso

router = APIRouter(prefix="/api/accounts", tags=["accounts"])


class AccountIn(BaseModel):
    note: str | None = Field(default=None, max_length=64)
    zepp_user: str | None = Field(default=None, min_length=3, max_length=128)
    zepp_password: str | None = Field(default=None, max_length=128)
    random_min: int | None = Field(default=None, ge=MIN_STEPS, le=MAX_STEPS)
    random_max: int | None = Field(default=None, ge=MIN_STEPS, le=MAX_STEPS)
    # 该 Zepp 账号已绑在别人账户下时：false=只提示（409），true=扣 10 积分强制换绑
    force_rebind: bool = False


def _validate_range(random_min: int | None, random_max: int | None) -> tuple[int, int]:
    lo = random_min if random_min is not None else 18000
    hi = random_max if random_max is not None else 25000
    if lo > hi:
        raise HTTPException(status_code=422, detail="随机步数下限不能大于上限")
    return lo, hi


def _to_out(account: ZeppAccount) -> dict:
    return {
        "id": account.id,
        "account": mask_account(decrypt_zepp_secret(account.zepp_user)),
        "note": account.note or "",
        "random_min": account.random_min,
        "random_max": account.random_max,
        "created_at": bj_iso(account.created_at),
        "updated_at": bj_iso(account.updated_at),
    }


def _client_ip(request: Request) -> str:
    fwd = (request.headers.get("x-forwarded-for") or "").split(",")[0].strip()
    return fwd or (request.client.host if request.client else "")


def _device_id(request: Request) -> str:
    return (request.headers.get("x-device-id") or "").strip()


def _mask_email(mail: str) -> str:
    if not mail or "@" not in mail:
        return "另一个账户"
    name, domain = mail.split("@", 1)
    return f"{(name[:1] or '*')}***@{domain}"


def _owner_label(user_id: int) -> str:
    """绑定冲突时给对方看的归属提示：只暴露脱敏邮箱，绝不透出账户 id/昵称。"""
    from app.afdian import account_email

    try:
        return _mask_email(account_email(user_id))
    except Exception:
        return "另一个账户"


def _detach_account_from_rules(db: Session, user_id: int, account_id: int) -> None:
    """把账号从该用户的自动化规则里摘掉（删账号 / 被强制换绑时都要做）。"""
    rules = db.query(AutomationRule).filter(AutomationRule.user_id == user_id).all()
    for rule in rules:
        targets = [str(a) for a in rule.account_ids.split(",") if a.strip() and int(a) != account_id]
        rule.account_ids = ",".join(targets)
        per = load_json(rule.per_account, {})
        per.pop(str(account_id), None)
        rule.per_account = json.dumps(per, ensure_ascii=False)


def _get_owned(db: Session, user_id: int, account_id: int) -> ZeppAccount:
    account = db.query(ZeppAccount).filter(
        ZeppAccount.id == account_id, ZeppAccount.user_id == user_id
    ).first()
    if account is None:
        raise HTTPException(status_code=404, detail="账号不存在或已被删除")
    return account


@router.get("")
def list_accounts(user: CurrentUser = Depends(get_current_user), db: Session = Depends(get_db)):
    rows = (
        db.query(ZeppAccount)
        .filter(ZeppAccount.user_id == user.id)
        .order_by(ZeppAccount.id.asc())
        .all()
    )
    return {"items": [_to_out(a) for a in rows]}


@router.post("")
async def create_account(
    data: AccountIn,
    request: Request,
    user: CurrentUser = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    zepp_user = (data.zepp_user or "").strip()
    zepp_password = data.zepp_password or ""
    if len(zepp_user) < 3:
        raise HTTPException(status_code=422, detail="请填写 Zepp Life 账号（至少 3 位）")
    if not zepp_password:
        raise HTTPException(status_code=422, detail="请填写 Zepp Life 密码")
    lo, hi = _validate_range(data.random_min, data.random_max)
    fp = zepp_fingerprint(zepp_user)

    # 一、同一个 Zepp 账号只允许绑在一个 Demu 账户下
    mine = (
        db.query(ZeppAccount)
        .filter(ZeppAccount.user_id == user.id, ZeppAccount.zepp_fp == fp)
        .first()
    )
    if mine is not None:
        raise HTTPException(
            status_code=409,
            detail={"code": "zepp_already_mine",
                    "message": "这个 Zepp Life 账号你已经绑定过了，不用重复添加"},
        )
    other = (
        db.query(ZeppAccount)
        .filter(ZeppAccount.zepp_fp == fp, ZeppAccount.user_id != user.id)
        .first()
    )
    if other is not None and not data.force_rebind:
        owner = _owner_label(other.user_id)
        raise HTTPException(
            status_code=409,
            detail={
                "code": "zepp_bound",
                "owner": owner,
                "force_points": FORCE_REBIND_FEE,
                "message": (f"该 Zepp Life 账号已绑定在另一个 Demu 账户（{owner}）下。"
                            f"如果那是你的号，直接登录该账户就能继续刷步；"
                            f"否则可消耗 {FORCE_REBIND_FEE} 积分强制换绑到当前账户"
                            f"（原账户将失去这个号的绑定与付费进度）"),
            },
        )

    # 添加前必须验证 Zepp Life 凭据：验证通过才落库，否则返回错误要求检查
    msg, ok = await asyncio.to_thread(verify_zepp, zepp_user, zepp_password)
    if not ok:
        raise HTTPException(status_code=422, detail=f"Zepp Life 验证失败：{msg}")

    # 二、扣费：正常绑定 5 积分；强制换绑 10 积分（已含绑定费）
    from app.afdian import account_email

    try:
        mail = account_email(user.id, db)
    except Exception:
        mail = ""
    ctx = dict(ip=_client_ip(request), device_id=_device_id(request), email=mail)

    rebind_note = ""
    if other is not None:
        ok_bind, bind_msg = force_rebind_check_and_charge(db, user.id, **ctx)
        if not ok_bind:
            raise HTTPException(status_code=403, detail=bind_msg)
        # 原持有者：删绑定 + 摘掉他规则里对这个号的引用
        _detach_account_from_rules(db, other.user_id, other.id)
        db.delete(other)
        db.flush()
        rebind_note = f"，已强制换绑（扣 {FORCE_REBIND_FEE} 积分）"
    else:
        ok_bind, bind_msg = bind_check_and_charge(db, user.id, **ctx)
        if not ok_bind:
            raise HTTPException(status_code=403, detail=bind_msg)

    account = ZeppAccount(
        user_id=user.id,
        note=(data.note or "").strip() or None,
        zepp_user=encrypt_zepp_secret(zepp_user),
        zepp_password=encrypt_zepp_secret(zepp_password),
        zepp_fp=fp,
        random_min=lo,
        random_max=hi,
    )
    db.add(account)
    try:
        db.commit()
    except IntegrityError:
        # 并发下同一个号被两个人同时绑：唯一索引兜底，别抛 500
        db.rollback()
        raise HTTPException(
            status_code=409,
            detail={"code": "zepp_bound",
                    "message": "这个 Zepp Life 账号刚被另一个账户抢先绑定，请刷新后重试"},
        )
    db.refresh(account)
    # 试用台账回写 Zepp 指纹（同一 Zepp 号出现在多个试用账户则不再补发第二笔）
    try:
        from app.trial_guard import attach_zepp
        attach_zepp(db, user.id, fp)
        db.commit()
    except Exception:
        db.rollback()
    return {
        "ok": True,
        "points_left": balance(db, user.id),
        "rebound": bool(rebind_note),
        "message": f"账号已添加并验证通过{rebind_note}",
        **_to_out(account),
    }


@router.put("/{account_id}")
async def update_account(
    account_id: int,
    data: AccountIn,
    user: CurrentUser = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    account = _get_owned(db, user.id, account_id)

    # Zepp Life 账号本体不可修改（后期涉及积分/付费归属）
    if data.zepp_user is not None:
        new_user = data.zepp_user.strip()
        if new_user != decrypt_zepp_secret(account.zepp_user):
            raise HTTPException(status_code=422, detail="Zepp Life 账号不可修改")

    # 密码更新：不回显；更新后立即用新密码验证，验证通过才落库
    new_password = (data.zepp_password or "").strip() if data.zepp_password is not None else None
    if new_password:
        current_user_plain = decrypt_zepp_secret(account.zepp_user)
        msg, ok = await asyncio.to_thread(verify_zepp, current_user_plain, new_password)
        if not ok:
            hint = ""
            if "401" in (msg or ""):
                hint = ("。Zepp Life 返回 401：多数是同一账号短时间重复登录被临时限制，"
                        "等 1~2 分钟再试；也可能密码本身不对")
            raise HTTPException(status_code=422, detail=f"新密码验证失败：{msg}{hint}")
        account.zepp_password = encrypt_zepp_secret(new_password)

    if data.note is not None:
        account.note = (data.note or "").strip() or None

    lo, hi = _validate_range(
        data.random_min if data.random_min is not None else account.random_min,
        data.random_max if data.random_max is not None else account.random_max,
    )
    account.random_min = lo
    account.random_max = hi

    db.commit()
    db.refresh(account)
    return {"ok": True, **_to_out(account)}


@router.delete("/{account_id}")
def delete_account(
    account_id: int,
    user: CurrentUser = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    account = _get_owned(db, user.id, account_id)
    db.delete(account)

    # 清理引用该账号的自动化规则：移出账号列表与分账号配置
    _detach_account_from_rules(db, user.id, account_id)

    db.commit()
    return {"ok": True}
