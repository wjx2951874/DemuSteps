# -*- coding: utf-8 -*-
"""Demu 刷步 - 平台管理（管理员侧，demu-auth users.is_admin 鉴权）

  GET  /api/admin/stats                         平台概览（用户数/执行数/积分）
  GET  /api/admin/users                         用户列表（分页 + 搜索）
  POST /api/admin/users/{user_id}/role          设置/取消管理员
  POST /api/admin/users/{user_id}/status        禁用/启用账号
  GET  /api/admin/records                       全局执行记录（分页）
"""
from datetime import datetime

from fastapi import APIRouter, Depends, HTTPException, Request
from pydantic import BaseModel
from sqlalchemy import func, or_
from sqlalchemy.orm import Session

from app.database import PointAccount, StepLog
from app.deps import CurrentUser, get_current_user, get_db
from demu_auth.models import User

router = APIRouter(tags=["admin"])


def _require_admin(request, db: Session) -> CurrentUser:
    user = get_current_user(request)
    u = db.query(User).filter(User.id == user.id).first()
    if u is None or not u.is_admin:
        raise HTTPException(status_code=403, detail="需要管理员权限")
    return user


class RoleIn(BaseModel):
    is_admin: bool


class StatusIn(BaseModel):
    status: str  # active / disabled


def _user_dict(u: User, points: int | None = None, exec_count: int = 0) -> dict:
    return {
        "id": u.id,
        "email": u.email,
        "nickname": u.nickname,
        "username": None,
        "is_admin": u.is_admin,
        "status": u.status,
        "email_verified": u.email_verified,
        "created_at": u.created_at.isoformat() if u.created_at else None,
        "points": points if points is not None else 0,
        "exec_count": exec_count,
    }


@router.get("/api/admin/stats")
def admin_stats(request: Request, db: Session = Depends(get_db)):
    _require_admin(request, db)
    total_users = db.query(func.count(User.id)).scalar() or 0
    admin_users = db.query(func.count(User.id)).filter(User.is_admin.is_(True)).scalar() or 0
    total_exec = db.query(func.count(StepLog.id)).scalar() or 0
    today_start = datetime.now().replace(hour=0, minute=0, second=0, microsecond=0)
    today_exec = db.query(func.count(StepLog.id)).filter(StepLog.created_at >= today_start).scalar() or 0
    success_exec = db.query(func.count(StepLog.id)).filter(StepLog.success.is_(True)).scalar() or 0
    total_points = db.query(func.coalesce(func.sum(PointAccount.points), 0)).scalar() or 0
    return {
        "total_users": total_users,
        "admin_users": admin_users,
        "total_exec": total_exec,
        "today_exec": today_exec,
        "success_exec": success_exec,
        "total_points": total_points,
    }


@router.get("/api/admin/users")
def admin_users(
    request: Request,
    q: str = "",
    status: str = "",
    page: int = 1,
    page_size: int = 20,
    db: Session = Depends(get_db),
):
    _require_admin(request, db)
    query = db.query(User)
    if q:
        like = f"%{q.strip()}%"
        query = query.filter(or_(User.email.like(like), User.nickname.like(like)))
    if status:
        query = query.filter(User.status == status)
    total = query.count()
    users = query.order_by(User.id.desc()).offset((page - 1) * page_size).limit(page_size).all()
    # 批量取积分与执行次数
    pts = {
        r.user_id: r.points
        for r in db.query(PointAccount.user_id, PointAccount.points).filter(
            PointAccount.user_id.in_([u.id for u in users])
        ).all()
    }
    exe = {
        r.user_id: r.c
        for r in db.query(StepLog.user_id, func.count(StepLog.id).label("c")).filter(
            StepLog.user_id.in_([u.id for u in users])
        ).group_by(StepLog.user_id).all()
    }
    return {
        "items": [_user_dict(u, pts.get(u.id), exe.get(u.id, 0)) for u in users],
        "total": total,
        "page": page,
        "page_size": page_size,
    }


@router.post("/api/admin/users/{user_id}/role")
def admin_user_role(user_id: int, body: RoleIn, request: Request, db: Session = Depends(get_db)):
    admin = _require_admin(request, db)
    if user_id == admin.id:
        raise HTTPException(status_code=400, detail="不能修改自己的管理员身份")
    u = db.query(User).filter(User.id == user_id).first()
    if u is None:
        raise HTTPException(status_code=404, detail="用户不存在")
    u.is_admin = body.is_admin
    db.commit()
    return _user_dict(u)


@router.post("/api/admin/users/{user_id}/status")
def admin_user_status(user_id: int, body: StatusIn, request: Request, db: Session = Depends(get_db)):
    admin = _require_admin(request, db)
    if user_id == admin.id:
        raise HTTPException(status_code=400, detail="不能禁用自己")
    if body.status not in ("active", "disabled"):
        raise HTTPException(status_code=400, detail="状态仅支持 active/disabled")
    u = db.query(User).filter(User.id == user_id).first()
    if u is None:
        raise HTTPException(status_code=404, detail="用户不存在")
    u.status = body.status
    db.commit()
    return _user_dict(u)


@router.get("/api/admin/records")
def admin_records(
    request: Request,
    page: int = 1,
    page_size: int = 30,
    db: Session = Depends(get_db),
):
    _require_admin(request, db)
    query = db.query(StepLog).order_by(StepLog.id.desc())
    total = query.count()
    logs = query.offset((page - 1) * page_size).limit(page_size).all()
    uids = {l.user_id for l in logs}
    emails = {
        r.id: r.email
        for r in db.query(User.id, User.email).filter(User.id.in_(uids)).all()
    } if uids else {}
    return {
        "items": [
            {
                "id": l.id,
                "user_id": l.user_id,
                "email": emails.get(l.user_id, ""),
                "account_label": l.account_label,
                "steps": l.steps,
                "success": l.success,
                "source": l.source,
                "rule_name": l.rule_name,
                "message": l.message,
                "created_at": l.created_at.isoformat() if l.created_at else None,
            }
            for l in logs
        ],
        "total": total,
        "page": page,
        "page_size": page_size,
    }
