# -*- coding: utf-8 -*-
"""Demu 刷步 - 手动刷步 / 批量刷步 / 历史记录"""
import asyncio
import random

from datetime import timedelta, timezone
from typing import Optional
from fastapi import APIRouter, Depends, HTTPException, Query, Request
from pydantic import BaseModel, Field
from sqlalchemy import func
from sqlalchemy.orm import Session

from app.billing import balance, reserve_request, release_request
from app.config import MAX_STEPS, MIN_STEPS
from app.database import AutomationRule, StepLog, ZeppAccount, utcnow
from app.deps import CurrentUser, get_current_user, get_db
from app.routers.accounts import _get_owned
from app.security import decrypt_zepp_secret
from app.zepp_client import submit_steps
from demu_auth.security import mask_account
from app.timeutil import bj_iso

router = APIRouter(tags=["steps"])

# 串行化刷步请求，避免同一时刻多个请求竞争 Zepp Life 通道
_step_lock = asyncio.Lock()


class SingleStepsIn(BaseModel):
    mode: str = Field(default="fixed", pattern="^(fixed|random)$")
    steps: int | None = Field(default=None, ge=MIN_STEPS, le=MAX_STEPS)


class BatchStepsIn(BaseModel):
    mode: str = Field(default="fixed", pattern="^(fixed|random)$")
    steps: int | None = Field(default=None, ge=MIN_STEPS, le=MAX_STEPS)


def _client_source(request: Request) -> str:
    """来源标注：优先看客户端自报的 `X-Client` 头，UA 只做兜底。

    - 网页端（Wasm）发 `X-Client: web`
    - APK 发 `X-Client: app`
    老版本客户端不带该头时，仍按 UA 里有没有 mozilla 判断，保持兼容。
    """
    tag = (request.headers.get("x-client") or "").strip().lower()
    if tag == "web":
        return "web"
    if tag == "app":
        return "manual"
    ua = (request.headers.get("user-agent") or "").lower()
    return "web" if "mozilla" in ua else "manual"


@router.post("/api/accounts/{account_id}/steps")
async def run_single(
    account_id: int,
    data: SingleStepsIn,
    request: Request,
    user: CurrentUser = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    account = _get_owned(db, user.id, account_id)
    label = mask_account(decrypt_zepp_secret(account.zepp_user))

    if data.mode == "random":
        steps = random.randint(account.random_min, account.random_max)
    else:
        if data.steps is None:
            raise HTTPException(status_code=422, detail="固定步数模式下请提供步数")
        steps = data.steps

    # 积分计费：占位 + 预扣（当日首刷日费 + 超额阶梯），余额不足直接拒绝
    ok_bill, bill_msg, due = reserve_request(db, user.id, account.id)
    if not ok_bill:
        raise HTTPException(status_code=402, detail=bill_msg)
    # 计费预检的写入立即落盘释放写锁：后面的 Zepp 网络请求最长几十秒，
    # 不能让它把 SQLite 写锁带走（否则并发写请求会 database is locked）
    db.commit()

    zepp_user = decrypt_zepp_secret(account.zepp_user)
    zepp_password = decrypt_zepp_secret(account.zepp_password)

    async with _step_lock:
        try:
            msg, ok = await asyncio.to_thread(submit_steps, zepp_user, zepp_password, steps)
        except Exception as exc:
            msg, ok = f"刷步调用异常：{type(exc).__name__}", False

    # 失败退次退分（Zepp Life 拒绝/网络失败不扣，用户不背锅）；成功已在 reserve_request 扣过
    if not ok:
        release_request(db, user.id, account.id, due)
    db.add(StepLog(
        user_id=user.id,
        account_id=account.id,
        account_label=label,
        account_name=(account.note or None),
        steps=steps,
        success=ok,
        source=_client_source(request),
        message=msg[:500],
    ))
    db.commit()
    if ok:
        # 首次刷步成功 → 给「中风险」账户补发剩下的试用积分（只有一次）
        from app.trial_guard import settle_deferred
        if settle_deferred(db, user.id):
            db.commit()
    return {"ok": ok, "steps": steps, "account": label, "message": msg, "points_left": balance(db, user.id)}


@router.post("/api/steps/batch")
async def run_batch(
    data: BatchStepsIn,
    request: Request,
    user: CurrentUser = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    accounts = db.query(ZeppAccount).filter(ZeppAccount.user_id == user.id).all()
    if not accounts:
        raise HTTPException(status_code=400, detail="请先添加 Zepp Life 账号")

    results = []
    ok_count = 0
    for account in accounts:
        zepp_user = decrypt_zepp_secret(account.zepp_user)
        zepp_password = decrypt_zepp_secret(account.zepp_password)
        label = mask_account(zepp_user)
        # 本次步数：随机模式按账号自身上下限各取一个；固定模式用下发的步数
        if data.mode == "random":
            this_steps = random.randint(account.random_min, account.random_max)
        else:
            if data.steps is None:
                raise HTTPException(status_code=422, detail="固定步数模式下请提供步数")
            this_steps = data.steps
        # 积分计费：余额不足该账号拒绝本次（不阻塞其它账号）
        ok_bill, bill_msg, due = reserve_request(db, user.id, account.id)
        if not ok_bill:
            db.add(StepLog(
                user_id=user.id,
                account_id=account.id,
                account_label=label,
                account_name=(account.note or None),
                steps=this_steps,
                success=False,
                source="web" if _client_source(request) == "web" else "batch",
                message=bill_msg[:500],
            ))
            results.append({
                "account_id": account.id,
                "account": label,
                "ok": False,
                "steps": this_steps,
                "message": bill_msg,
            })
            db.commit()  # 失败日志立即落盘，同时释放写锁
            continue
        # 同上：计费写入先落盘，再走网络
        db.commit()
        async with _step_lock:
            try:
                msg, ok = await asyncio.to_thread(submit_steps, zepp_user, zepp_password, this_steps)
            except Exception as exc:
                msg, ok = f"刷步调用异常：{type(exc).__name__}", False
        if ok:
            ok_count += 1
        else:
            release_request(db, user.id, account.id, due)   # 失败退次退分
        db.add(StepLog(
            user_id=user.id,
            account_id=account.id,
            account_label=label,
            account_name=(account.note or None),
            steps=this_steps,
            success=ok,
            source="web" if _client_source(request) == "web" else "batch",
            message=msg[:500],
        ))
        results.append({
            "account_id": account.id,
            "account": label,
            "ok": ok,
            "steps": this_steps,
            "message": msg,
        })
        db.commit()  # 每个账号一轮就落盘，避免长事务
        if ok:
            from app.trial_guard import settle_deferred
            if settle_deferred(db, user.id):
                db.commit()

    return {"ok_count": ok_count, "fail_count": len(accounts) - ok_count, "results": results, "points_left": balance(db, user.id)}


@router.get("/api/steps/history")
def history(
    page: int = Query(1, ge=1),
    page_size: int = Query(20, ge=1, le=100),
    # 刷步记录筛选：来源（manual,batch,shortcut,cron，逗号分隔）、账号、最近 N 天
    source: Optional[str] = Query(default=None),
    account_id: Optional[int] = Query(default=None),
    rule_id: Optional[int] = Query(default=None),
    days: Optional[int] = Query(default=None, ge=1, le=365),
    user: CurrentUser = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    q = db.query(StepLog).filter(StepLog.user_id == user.id)
    if source:
        wanted = [s.strip() for s in source.split(",") if s.strip()]
        if wanted:
            q = q.filter(StepLog.source.in_(wanted))
    if account_id:
        q = q.filter(StepLog.account_id == account_id)
    if rule_id:
        q = q.filter(StepLog.rule_id == rule_id)
    if days:
        q = q.filter(StepLog.created_at >= utcnow() - timedelta(days=days))
    total = q.count()
    rows = q.order_by(StepLog.id.desc()).offset((page - 1) * page_size).limit(page_size).all()
    # 老记录可能没存规则名（或规则后来改过名）：按 rule_id 回查当前规则名兜底
    missing = {r.rule_id for r in rows if r.rule_id}
    live_names = {}
    if missing:
        live_names = {
            rid: name
            for rid, name in db.query(AutomationRule.id, AutomationRule.name)
            .filter(AutomationRule.id.in_(missing)).all()
        }
    return {
        "total": total,
        "page": page,
        "page_size": page_size,
        "items": [
            {
                "id": r.id,
                "account_id": r.account_id,
                "account_label": r.account_label,
                "account_name": r.account_name,
                "steps": r.steps,
                "success": r.success,
                "source": r.source,
                "message": r.message,
                "rule_id": r.rule_id,
                "rule_name": (live_names.get(r.rule_id) if r.rule_id else None) or r.rule_name,
                "created_at": (bj_iso(r.created_at)),
            }
            for r in rows
        ],
    }
