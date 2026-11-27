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
from datetime import timezone
from app.timeutil import bj_iso

router = APIRouter(prefix="/api/automation/rules", tags=["automation"])

FREQUENCIES = {"daily", "weekday", "weekend", "custom_weekdays", "date_list", "every_n_days", "monthly"}
STEP_MODES = {"fixed", "random_global", "per_account"}
DATE_RE = re.compile(r"^\d{4}-\d{2}-\d{2}$")
TIME_RE = re.compile(r"^([01]\d|2[0-3]):[0-5]\d$")


class SlotIn(BaseModel):
    t: str = Field(pattern=r"^([01]\d|2[0-3]):[0-5]\d$")
    window: int = Field(default=0, ge=0, le=180)     # 随机窗口（分钟）
    stages: int = Field(default=1, ge=1, le=3)       # 该时段分几次提交
    gap: int = Field(default=5, ge=1, le=10)          # 分段间隔（分钟）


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

    # 自动化增强（2026-11）：多时段 / 随机窗口 / 重试 / 错峰 / 分段 / 每 N 天 / 每月
    slots: list[SlotIn] = []
    retry_count: int = Field(default=0, ge=0, le=3)
    retry_gap: int = Field(default=10, ge=5, le=60)
    stagger_seconds: int = Field(default=0, ge=0, le=60)
    skip_done: bool = False
    every_n_days: int = Field(default=1, ge=1, le=30)
    anchor_date: str | None = None
    monthly_days: list[int] = []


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
    if rule.frequency == "every_n_days":
        if rule.anchor_date and not DATE_RE.match(rule.anchor_date):
            raise HTTPException(status_code=422, detail="每 N 天的起始日期格式不正确")
    if rule.frequency == "monthly":
        days = sorted({d for d in rule.monthly_days if 1 <= d <= 31})
        if not days:
            raise HTTPException(status_code=422, detail="请至少选择一个月内日期")

    if len(rule.slots) > 6:
        raise HTTPException(status_code=422, detail="最多支持 6 个时段")
    seen = set()
    for slot in rule.slots:
        if not TIME_RE.match(slot.t):
            raise HTTPException(status_code=422, detail="时段格式应为 HH:MM")
        if slot.t in seen:
            raise HTTPException(status_code=422, detail="时段不能重复")
        seen.add(slot.t)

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


def _serialize_slots(slots: list[SlotIn], hour: int, minute: int) -> str:
    if not slots:
        return ""
    payload = [{"t": x.t, "window": x.window, "stages": x.stages, "gap": x.gap} for x in slots]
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
        "slots": load_json(rule.slots, []),
        "retry_count": rule.retry_count,
        "retry_gap": rule.retry_gap,
        "stagger_seconds": rule.stagger_seconds,
        "skip_done": bool(rule.skip_done),
        "every_n_days": rule.every_n_days,
        "anchor_date": rule.anchor_date,
        "monthly_days": _parse_int_list(rule.monthly_days),
        "created_at": bj_iso(rule.created_at),
        "updated_at": bj_iso(rule.updated_at),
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
    rule.slots = _serialize_slots(data.slots, data.hour, data.minute)
    if data.slots:
        # 兼容旧客户端 / 网页：hour/minute 跟随时段列表第一项
        hh, mm = data.slots[0].t.split(":")
        rule.hour, rule.minute = int(hh), int(mm)
    rule.retry_count = data.retry_count
    rule.retry_gap = data.retry_gap
    rule.stagger_seconds = data.stagger_seconds
    rule.skip_done = data.skip_done
    rule.every_n_days = data.every_n_days
    rule.anchor_date = (data.anchor_date or None)
    rule.monthly_days = ",".join(str(d) for d in sorted({d for d in data.monthly_days if 1 <= d <= 31}))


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
