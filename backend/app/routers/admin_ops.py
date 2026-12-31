# -*- coding: utf-8 -*-
"""管理员代操作：新建 Demu 账户 / 代绑代删 Zepp 账号 / 代管自动化规则

背景（用户 2026-11-28 需求）：超级管理员要能在后台直接帮用户建号、加号、配规则，
不需要用户自己注册或绑定；代操作不走积分计费、不做试用风控。

安全边界：
- 仅超级管理员可用（`_require_super`）；普通管理员只能看
- 代绑 Zepp 仍需真实登录验证（verify_zepp），验证不过不落库
- 若该 Zepp 号已绑在别的账户下：默认 409；force=true 时把原绑定摘掉并迁移（原持有者的付费进度作废）
"""
import asyncio
from datetime import datetime, timezone

from fastapi import APIRouter, Depends, HTTPException, Request
from pydantic import BaseModel, Field
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from demu_auth.security import hash_password

from app import d1
from app.config import MAX_STEPS, MIN_STEPS
from app.database import AutomationRule, ZeppAccount
from app.timeutil import bj_from_str
from app.deps import get_db
from app.security import encrypt_zepp_secret, zepp_fingerprint
from app.zepp_client import verify_zepp

router = APIRouter(tags=["admin-ops"])


def _super(request: Request, db: Session):
    from app.routers.admin import _require_super

    return _require_super(request, db)


# ---------------- 新建 Demu 账户 ----------------

class NewUserIn(BaseModel):
    email: str = Field(min_length=5, max_length=128)
    username: str = Field(min_length=3, max_length=32)
    password: str = Field(min_length=6, max_length=64)
    nickname: str = ""


@router.post("/api/admin/users")
def admin_create_user(body: NewUserIn, request: Request, db: Session = Depends(get_db)):
    _super(request, db)
    email = body.email.strip().lower()
    username = body.username.strip()
    if "@" not in email or not email.split("@")[0]:
        raise HTTPException(status_code=422, detail="邮箱格式不正确")
    if not username.replace("_", "").replace("-", "").isalnum():
        raise HTTPException(status_code=422, detail="用户名只能包含字母、数字、下划线、连字符")
    try:
        rows = d1.query(
            "SELECT id, email, username FROM users WHERE lower(email) = ? OR lower(username) = ?",
            [email, username.lower()],
        )
    except Exception as e:
        raise HTTPException(status_code=502, detail=f"账号服务不可用：{e}")
    if rows:
        exist = rows[0]
        if str(exist.get("email", "")).lower() == email:
            raise HTTPException(status_code=409, detail="这个邮箱已经注册过了")
        raise HTTPException(status_code=409, detail="这个用户名已被占用")

    now = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%S")
    try:
        ins = d1.query(
            "INSERT INTO users (email, username, nickname, password_hash, is_admin, role, status, "
            "email_verified, created_at) VALUES (?, ?, ?, ?, 0, 'user', 'active', 1, ?) "
            "RETURNING id, email, username, nickname, role, status, email_verified, created_at",
            [email, username, body.nickname.strip() or username, hash_password(body.password), now],
        )
    except Exception as e:
        raise HTTPException(status_code=502, detail=f"创建失败：{e}")
    if not ins:
        raise HTTPException(status_code=502, detail="创建失败：账号服务没有返回新用户")
    new_user = dict(ins[0])
    new_user["created_at"] = bj_from_str(new_user.get("created_at"))
    return {"ok": True, "user": new_user}


# ---------------- 代绑 / 代删 Zepp 账号 ----------------

class AdminZeppIn(BaseModel):
    zepp_user: str = Field(min_length=3, max_length=128)
    zepp_password: str = Field(min_length=1, max_length=128)
    note: str | None = Field(default=None, max_length=64)
    random_min: int = Field(default=18000, ge=MIN_STEPS, le=MAX_STEPS)
    random_max: int = Field(default=25000, ge=MIN_STEPS, le=MAX_STEPS)
    force: bool = False


@router.post("/api/admin/users/{user_id}/accounts")
async def admin_add_zepp(user_id: int, body: AdminZeppIn, request: Request,
                         db: Session = Depends(get_db)):
    _super(request, db)
    if body.random_min > body.random_max:
        raise HTTPException(status_code=422, detail="步数下限不能大于上限")
    fp = zepp_fingerprint(body.zepp_user.strip())

    mine = (db.query(ZeppAccount)
            .filter(ZeppAccount.user_id == user_id, ZeppAccount.zepp_fp == fp).first())
    if mine is not None:
        raise HTTPException(status_code=409, detail="该 Zepp 账号已经在这个用户下了")

    other = db.query(ZeppAccount).filter(ZeppAccount.zepp_fp == fp).first()
    if other is not None and not body.force:
        raise HTTPException(status_code=409, detail={
            "code": "zepp_bound",
            "owner_user_id": other.user_id,
            "message": f"该 Zepp 账号已绑在用户 {other.user_id} 下。确认迁移可勾选「强制迁移」（原用户将失去该号）",
        })

    msg, ok = await asyncio.to_thread(verify_zepp, body.zepp_user.strip(), body.zepp_password)
    if not ok:
        raise HTTPException(status_code=422, detail=f"Zepp Life 验证失败：{msg}")

    if other is not None:
        from app.routers.accounts import _detach_account_from_rules

        _detach_account_from_rules(db, other.user_id, other.id)
        db.delete(other)
        db.flush()

    account = ZeppAccount(
        user_id=user_id,
        note=(body.note or "").strip() or None,
        zepp_user=encrypt_zepp_secret(body.zepp_user.strip()),
        zepp_password=encrypt_zepp_secret(body.zepp_password),
        zepp_fp=fp,
        random_min=body.random_min,
        random_max=body.random_max,
    )
    db.add(account)
    try:
        db.commit()
    except IntegrityError:
        db.rollback()
        raise HTTPException(status_code=409, detail="该账号刚被其他请求绑定，请刷新后重试")
    db.refresh(account)
    return {"ok": True, "account_id": account.id, "migrated_from": (other.user_id if other else None)}


@router.delete("/api/admin/users/{user_id}/accounts/{account_id}")
def admin_delete_zepp(user_id: int, account_id: int, request: Request,
                      db: Session = Depends(get_db)):
    _super(request, db)
    account = db.query(ZeppAccount).filter(
        ZeppAccount.id == account_id, ZeppAccount.user_id == user_id).first()
    if account is None:
        raise HTTPException(status_code=404, detail="账号不存在或不属于该用户")
    from app.routers.accounts import _detach_account_from_rules

    _detach_account_from_rules(db, user_id, account_id)
    db.delete(account)
    db.commit()
    return {"ok": True}


# ---------------- 代管自动化规则 ----------------

class AdminRuleIn(BaseModel):
    name: str = ""
    enabled: bool = True
    hour: int = Field(default=22, ge=0, le=23)
    minute: int = Field(default=0, ge=0, le=59)
    fixed_steps: int = Field(default=15000, ge=MIN_STEPS, le=MAX_STEPS)
    account_ids: list[int] = []
    frequency: str = "daily"


def _rule_dict(r: AutomationRule) -> dict:
    return {
        "id": r.id,
        "name": r.name or f"规则 {r.id}",
        "enabled": bool(r.enabled),
        "frequency": r.frequency,
        "hour": r.hour,
        "minute": r.minute,
        "fixed_steps": r.fixed_steps,
        "account_ids": [int(x) for x in (r.account_ids or "").split(",") if x.strip().isdigit()],
        "last_run": r.last_run_key or r.last_run_date or "",
    }


@router.get("/api/admin/users/{user_id}/rules")
def admin_list_rules(user_id: int, request: Request, db: Session = Depends(get_db)):
    _super(request, db)
    rows = (db.query(AutomationRule)
            .filter(AutomationRule.user_id == user_id)
            .order_by(AutomationRule.id.asc()).all())
    return {"items": [_rule_dict(r) for r in rows]}


@router.post("/api/admin/users/{user_id}/rules")
def admin_create_rule(user_id: int, body: AdminRuleIn, request: Request,
                      db: Session = Depends(get_db)):
    _super(request, db)
    names = {a.id for a in db.query(ZeppAccount).filter(ZeppAccount.user_id == user_id).all()}
    ids = [i for i in body.account_ids if i in names]
    if not ids:
        if not names:
            raise HTTPException(status_code=422, detail="该用户还没有 Zepp 账号，先代绑一个")
        ids = sorted(names)

    rule = AutomationRule(
        user_id=user_id,
        name=(body.name or "").strip()[:64],
        enabled=body.enabled,
        frequency="daily",
        hour=body.hour,
        minute=body.minute,
        account_ids=",".join(str(i) for i in ids),
        step_mode="fixed",
        fixed_steps=body.fixed_steps,
        slots="",
    )
    db.add(rule)
    db.commit()
    db.refresh(rule)
    return {"ok": True, "rule": _rule_dict(rule)}


@router.post("/api/admin/users/{user_id}/rules/{rule_id}/toggle")
def admin_toggle_rule(user_id: int, rule_id: int, request: Request,
                      db: Session = Depends(get_db)):
    _super(request, db)
    rule = db.query(AutomationRule).filter(
        AutomationRule.id == rule_id, AutomationRule.user_id == user_id).first()
    if rule is None:
        raise HTTPException(status_code=404, detail="规则不存在")
    rule.enabled = not rule.enabled
    db.commit()
    return {"ok": True, "enabled": bool(rule.enabled)}


@router.delete("/api/admin/users/{user_id}/rules/{rule_id}")
def admin_delete_rule(user_id: int, rule_id: int, request: Request,
                      db: Session = Depends(get_db)):
    _super(request, db)
    rule = db.query(AutomationRule).filter(
        AutomationRule.id == rule_id, AutomationRule.user_id == user_id).first()
    if rule is None:
        raise HTTPException(status_code=404, detail="规则不存在")
    db.delete(rule)
    db.commit()
    return {"ok": True}
