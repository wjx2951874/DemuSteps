# -*- coding: utf-8 -*-
"""Demu 刷步 - 每用户独立定时配置"""
from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, Field
from sqlalchemy.orm import Session

from demu_auth.deps import get_current_user, get_db
from demu_auth.models import User

from app.config import MAX_STEPS, MIN_STEPS
from app.database import CronConfig

router = APIRouter(prefix="/api/cron", tags=["cron"])


class CronIn(BaseModel):
    enabled: bool = False
    hour: int = Field(ge=0, le=23)
    minute: int = Field(ge=0, le=59)
    min_step: int = Field(ge=MIN_STEPS, le=MAX_STEPS)
    max_step: int = Field(ge=MIN_STEPS, le=MAX_STEPS)


def _validate(cfg: CronIn):
    if cfg.min_step > cfg.max_step:
        raise HTTPException(status_code=422, detail="最小步数不能大于最大步数")


@router.get("")
def get_cron(user: User = Depends(get_current_user), db: Session = Depends(get_db)):
    cfg = db.query(CronConfig).filter(CronConfig.user_id == user.id).first()
    if cfg is None:
        return {"enabled": False, "hour": 22, "minute": 0, "min_step": 18000, "max_step": 25000}
    return {
        "enabled": cfg.enabled,
        "hour": cfg.hour,
        "minute": cfg.minute,
        "min_step": cfg.min_step,
        "max_step": cfg.max_step,
    }


@router.put("")
def put_cron(data: CronIn, user: User = Depends(get_current_user), db: Session = Depends(get_db)):
    _validate(data)
    cfg = db.query(CronConfig).filter(CronConfig.user_id == user.id).first()
    if cfg is None:
        cfg = CronConfig(user_id=user.id)
        db.add(cfg)
    cfg.enabled = data.enabled
    cfg.hour = data.hour
    cfg.minute = data.minute
    cfg.min_step = data.min_step
    cfg.max_step = data.max_step
    db.commit()
    return {"ok": True, **data.model_dump()}
