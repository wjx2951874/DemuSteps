# -*- coding: utf-8 -*-
"""Demu 刷步 - Zepp Life 多账号管理路由

- 创建账号前必须通过 Zepp Life 凭据验证（verify_zepp，只登录不刷步）
- 更新密码时同样先验证新密码，验证通过才落库
- Zepp Life 账号本体不可修改（后期涉及积分/付费归属）
- note 为选填备注名：填了列表显示备注，未填回退脱敏账号
"""
import asyncio
import json

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, Field
from sqlalchemy.orm import Session

from app.billing import balance, bind_check_and_charge
from app.config import MAX_STEPS, MIN_STEPS
from app.database import AutomationRule, ZeppAccount, load_json
from app.deps import CurrentUser, get_current_user, get_db
from app.security import decrypt_zepp_secret, encrypt_zepp_secret
from app.zepp_client import verify_zepp
from demu_auth.security import mask_account

router = APIRouter(prefix="/api/accounts", tags=["accounts"])


class AccountIn(BaseModel):
    note: str | None = Field(default=None, max_length=64)
    zepp_user: str | None = Field(default=None, min_length=3, max_length=128)
    zepp_password: str | None = Field(default=None, max_length=128)
    random_min: int | None = Field(default=None, ge=MIN_STEPS, le=MAX_STEPS)
    random_max: int | None = Field(default=None, ge=MIN_STEPS, le=MAX_STEPS)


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
        "created_at": account.created_at.isoformat() if account.created_at else None,
        "updated_at": account.updated_at.isoformat() if account.updated_at else None,
    }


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

    # 添加前必须验证 Zepp Life 凭据：验证通过才落库，否则返回错误要求检查
    msg, ok = await asyncio.to_thread(verify_zepp, zepp_user, zepp_password)
    if not ok:
        raise HTTPException(status_code=422, detail=f"Zepp Life 验证失败：{msg}")

    # 积分校验：绑定账号一次性扣 5 积分（余额不足拒绝绑定）
    ok_bind, bind_msg = bind_check_and_charge(db, user.id)
    if not ok_bind:
        raise HTTPException(status_code=403, detail=bind_msg)

    account = ZeppAccount(
        user_id=user.id,
        note=(data.note or "").strip() or None,
        zepp_user=encrypt_zepp_secret(zepp_user),
        zepp_password=encrypt_zepp_secret(zepp_password),
        random_min=lo,
        random_max=hi,
    )
    db.add(account)
    db.commit()
    db.refresh(account)
    return {"ok": True, "points_left": balance(db, user.id), **_to_out(account)}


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
    rules = db.query(AutomationRule).filter(AutomationRule.user_id == user.id).all()
    for rule in rules:
        targets = [str(a) for a in rule.account_ids.split(",") if a.strip() and int(a) != account_id]
        rule.account_ids = ",".join(targets)
        per = load_json(rule.per_account, {})
        per.pop(str(account_id), None)
        rule.per_account = json.dumps(per, ensure_ascii=False)

    db.commit()
    return {"ok": True}
