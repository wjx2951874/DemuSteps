# -*- coding: utf-8 -*-
"""Demu 刷步 - 自动化规则路由（多账号 + 频率 + 分账号步数策略）"""
import json
import re

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, Field
from sqlalchemy.orm import Session

from app.config import MAX_STEPS, MIN_STEPS
from app.database import AutomationRule, ZeppAccount, load_json
from app.deps import CurrentUser, get_current_user, get_db

router = APIRouter(prefix="/api/automation/rules", tags=["automation"])

FREQUENCIES = {"daily", "weekday", "weekend", "custom_weekdays", "date_list"}
STEP_MODES = {"fixed", "random_global", "per_account"}
DATE_RE = re.compile(r"^\d{4}-\d{2}-\d{2}$")


class PerAccountStep(BaseModel):
    mode: str = Field(default="fixed", pattern="^(fixed|random)$")
    steps: int | None = Field(default=None, ge=MIN_STEPS, le=MAX_STEPS)
    random_min: int | None = Field(default=None, ge=MIN_STEPS, le=MAX_STEPS)
    random_max: int | None = Field(default=None, ge=MIN_STEPS, le=MAX_STEPS)


class RuleIn(BaseModel):
    name: str = ""
    enabled: bool = True
    frequency: str = "daily"
    weekdays: list[int] = []
    dates: list[str] = []
    hour: int = Field(default=22, ge=0, le=23)
    minute: int = Field(default=0, ge=0, le=59)
    account_ids: list[int] = []
    step_mode: str = "fixed"
    fixed_steps: int = Field(default=15000, ge=MIN_STEPS, le=MAX_STEPS)
    random_min: int = Field(default=18000, ge=MIN_STEPS, le=MAX_STEPS)
    random_max: int = Field(default=25000, ge=MIN_STEPS, le=MAX_STEPS)
    per_account: dict[str, PerAccountStep] = {}


def _validate(rule: RuleIn, db: Session, user_id: int) -> None:
    if rule.frequency not in FREQUENCIES:
        raise HTTPException(status_code=422, detail="频率类型不正确")
    if rule.step_mode not in STEP_MODES:
        raise HTTPException(status_code=422, detail="步数策略不正确")
    if rule.random_min > rule.random_max:
        raise HTTPException(status_code=422, detail="随机步数下限不能大于上限")

    if rule.frequency == "custom_weekdays":
        days = sorted({d for d in rule.weekdays if 0 <= d <= 6})
        if not days:
            raise HTTPException(status_code=422, detail="请至少选择一个星期")
    if rule.frequency == "date_list":
        dates = sorted({d for d in rule.dates if DATE_RE.match(d)})
        if not dates:
            raise HTTPException(status_code=422, detail="请至少选择一个日期")

    owned = {a.id for a in db.query(ZeppAccount).filter(ZeppAccount.user_id == user_id).all()}
    unknown = [aid for aid in rule.account_ids if aid not in owned]
    if unknown:
        raise HTTPException(status_code=422, detail="包含不存在的账号")

    for key, entry in rule.per_account.items():
        try:
            aid = int(key)
        except (TypeError, ValueError):
            raise HTTPException(status_code=422, detail="分账号配置的账号标识不正确")
        if aid not in owned:
            raise HTTPException(status_code=422, detail=f"分账号配置包含不存在的账号 {aid}")
        if entry.mode == "fixed" and entry.steps is None:
            raise HTTPException(status_code=422, detail=f"账号 {aid} 固定步数未填写")
        if entry.mode == "random":
            lo = entry.random_min if entry.random_min is not None else None
            hi = entry.random_max if entry.random_max is not None else None
            if lo is None or hi is None:
                raise HTTPException(status_code=422, detail=f"账号 {aid} 随机步数范围未填写")
            if lo > hi:
                raise HTTPException(status_code=422, detail=f"账号 {aid} 随机下限不能大于上限")


def _serialize_per_account(per_account: dict[str, PerAccountStep]) -> str:
    payload = {}
    for key, entry in per_account.items():
        payload[key] = {
            "mode": entry.mode,
            "steps": entry.steps,
            "random_min": entry.random_min,
            "random_max": entry.random_max,
        }
    return json.dumps(payload, ensure_ascii=False)


def _parse_int_list(text: str) -> list[int]:
    if not text:
        return []
    out = []
    for part in text.split(","):
        part = part.strip()
        if part:
            try:
                out.append(int(part))
            except ValueError:
                continue
    return out


def _parse_str_list(text: str) -> list[str]:
    if not text:
        return []
    return [p.strip() for p in text.split(",") if p.strip()]


def _to_out(rule: AutomationRule) -> dict:
    per_account = {}
    for key, entry in load_json(rule.per_account, {}).items():
        per_account[key] = entry
    return {
        "id": rule.id,
        "name": rule.name,
        "enabled": rule.enabled,
        "frequency": rule.frequency,
        "weekdays": _parse_int_list(rule.weekdays),
        "dates": _parse_str_list(rule.dates),
        "hour": rule.hour,
        "minute": rule.minute,
        "account_ids": _parse_int_list(rule.account_ids),
        "step_mode": rule.step_mode,
        "fixed_steps": rule.fixed_steps,
        "random_min": rule.random_min,
        "random_max": rule.random_max,
        "per_account": per_account,
        "created_at": rule.created_at.isoformat() if rule.created_at else None,
        "updated_at": rule.updated_at.isoformat() if rule.updated_at else None,
    }


def _get_rule(db: Session, user_id: int, rule_id: int) -> AutomationRule:
    rule = db.query(AutomationRule).filter(
        AutomationRule.id == rule_id, AutomationRule.user_id == user_id
    ).first()
    if rule is None:
        raise HTTPException(status_code=404, detail="规则不存在或已被删除")
    return rule


def _apply(rule: AutomationRule, data: RuleIn) -> None:
    rule.name = data.name.strip()[:64]
    rule.enabled = data.enabled
    rule.frequency = data.frequency
    rule.weekdays = ",".join(str(d) for d in sorted({d for d in data.weekdays if 0 <= d <= 6}))
    rule.dates = ",".join(sorted({d for d in data.dates if DATE_RE.match(d)}))
    rule.hour = data.hour
    rule.minute = data.minute
    rule.account_ids = ",".join(str(a) for a in dict.fromkeys(data.account_ids))
    rule.step_mode = data.step_mode
    rule.fixed_steps = data.fixed_steps
    rule.random_min = data.random_min
    rule.random_max = data.random_max
    rule.per_account = _serialize_per_account(data.per_account)


@router.get("")
def list_rules(user: CurrentUser = Depends(get_current_user), db: Session = Depends(get_db)):
    rows = (
        db.query(AutomationRule)
        .filter(AutomationRule.user_id == user.id)
        .order_by(AutomationRule.id.asc())
        .all()
    )
    return {"items": [_to_out(r) for r in rows]}


@router.post("")
def create_rule(
    data: RuleIn,
    user: CurrentUser = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    _validate(data, db, user.id)
    rule = AutomationRule(user_id=user.id)
    _apply(rule, data)
    db.add(rule)
    db.commit()
    db.refresh(rule)
    return {"ok": True, **_to_out(rule)}


@router.put("/{rule_id}")
def update_rule(
    rule_id: int,
    data: RuleIn,
    user: CurrentUser = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    rule = _get_rule(db, user.id, rule_id)
    _validate(data, db, user.id)
    _apply(rule, data)
    db.commit()
    db.refresh(rule)
    return {"ok": True, **_to_out(rule)}


@router.delete("/{rule_id}")
def delete_rule(
    rule_id: int,
    user: CurrentUser = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    rule = _get_rule(db, user.id, rule_id)
    db.delete(rule)
    db.commit()
    return {"ok": True}
