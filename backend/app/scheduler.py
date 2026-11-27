# -*- coding: utf-8 -*-
"""Demu 刷步 - 自动化调度器（APScheduler，规则驱动，多账号 + 分账号策略）"""
import logging
import os
import random
import threading
import time
from datetime import datetime

import pytz
from apscheduler.schedulers.background import BackgroundScheduler

from app.billing import balance, request_due, settle_request
from app.database import AutomationRule, SessionLocal, StepLog, ZeppAccount, load_json
from app.security import decrypt_zepp_secret
from app.zepp_client import submit_steps
from demu_auth.security import mask_account

logger = logging.getLogger("demu.cron")

BJ_TZ = pytz.timezone("Asia/Shanghai")

_scheduler: BackgroundScheduler | None = None

# 单次 _tick 的运行状态：用于卡死自愈（请求已全部带超时，这里是兜底）
_tick_state = {"running": False, "started_at": 0.0}
_TICK_TIMEOUT_SECONDS = 900  # 单次 tick 超过 15 分钟视为卡死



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


def _frequency_match(rule: AutomationRule, now: datetime) -> bool:
    weekday = now.weekday()  # 周一=0 … 周日=6
    if rule.frequency == "daily":
        return True
    if rule.frequency == "weekday":
        return weekday in (0, 1, 2, 3, 4)
    if rule.frequency == "weekend":
        return weekday in (5, 6)
    if rule.frequency == "custom_weekdays":
        return weekday in _parse_int_list(rule.weekdays)
    if rule.frequency == "date_list":
        return now.strftime("%Y-%m-%d") in [p.strip() for p in rule.dates.split(",") if p.strip()]
    return False


def _resolve_steps(rule: AutomationRule, account: ZeppAccount, entry: dict | None) -> int:
    """按规则策略 + 分账号覆盖配置取本次步数。"""
    if rule.step_mode == "fixed":
        return rule.fixed_steps
    if rule.step_mode == "random_global":
        return random.randint(rule.random_min, rule.random_max)

    # per_account：分账号覆盖；缺省回落到账号自身随机范围
    if entry:
        if entry.get("mode") == "fixed" and entry.get("steps"):
            return int(entry["steps"])
        if entry.get("mode") == "random":
            lo = entry.get("random_min") or account.random_min
            hi = entry.get("random_max") or account.random_max
            return random.randint(int(lo), int(hi))
    return random.randint(account.random_min, account.random_max)


def _tick() -> None:
    """每分钟检查一次：到点、频率命中且当日未执行的规则执行一次。"""
    now = datetime.now(BJ_TZ)
    today = now.strftime("%Y-%m-%d")
    hour, minute = now.hour, now.minute

    db = SessionLocal()
    try:
        rules = (
            db.query(AutomationRule)
            .filter(
                AutomationRule.enabled.is_(True),
                AutomationRule.hour == hour,
                AutomationRule.minute == minute,
            )
            .all()
        )
        for rule in rules:
            if rule.last_run_date == today:
                continue
            if not _frequency_match(rule, now):
                continue

            target_ids = _parse_int_list(rule.account_ids)
            query = db.query(ZeppAccount).filter(ZeppAccount.user_id == rule.user_id)
            if target_ids:
                query = query.filter(ZeppAccount.id.in_(target_ids))
            accounts = query.all()

            if not accounts:
                logger.warning("rule=%s user=%s 无可用账号，跳过", rule.id, rule.user_id)
                rule.last_run_date = today
                db.commit()
                continue

            per_account = load_json(rule.per_account, {})
            for account in accounts:
                entry = per_account.get(str(account.id))
                steps = _resolve_steps(rule, account, entry)
                zepp_user = decrypt_zepp_secret(account.zepp_user)
                zepp_pwd = decrypt_zepp_secret(account.zepp_password)
                label = mask_account(zepp_user)
                # 积分计费预检：余额不足该账号跳过（记录失败，不阻塞其它账号/规则）
                ok_bill, bill_msg, due = request_due(db, rule.user_id, account.id)
                if not ok_bill:
                    db.add(StepLog(
                        user_id=rule.user_id,
                        account_id=account.id,
                        account_label=label,
                        account_name=(account.note or None),
                        steps=steps,
                        success=False,
                        source="cron",
                        message=bill_msg[:500],
                        rule_id=rule.id,
                        rule_name=rule.name or None,
                    ))
                    logger.warning(
                        "rule=%s account=%s 积分不足跳过: %s",
                        rule.id, account.id, bill_msg,
                    )
                    continue
                try:
                    msg, ok = submit_steps(zepp_user, zepp_pwd, steps, timeout=40)
                except Exception as exc:
                    msg, ok = f"自动化刷步异常：{type(exc).__name__}", False
                if ok:
                    settle_request(db, rule.user_id, account.id, due)
                db.add(StepLog(
                    user_id=rule.user_id,
                    account_id=account.id,
                    account_label=label,
                    account_name=(account.note or None),
                    steps=steps,
                    success=ok,
                    source="cron",
                    message=msg[:500],
                    rule_id=rule.id,
                    rule_name=rule.name or None,
                ))
                logger.info(
                    "rule=%s account=%s steps=%s ok=%s msg=%s points_left=%s",
                    rule.id, account.id, steps, ok, msg[:120],
                    balance(db, rule.user_id),
                )

            rule.last_run_date = today
            db.commit()
    finally:
        db.close()


def _afdian_sync() -> None:
    """每 10 分钟对账一次爱发电待核销订单（付款后自动到账，不依赖管理员手动点）"""
    from app import afdian
    from app.database import SessionLocal

    if not afdian.enabled():
        return
    db = SessionLocal()
    try:
        # 先主动发现新订单（留言邮箱匹配），再把待核销订单补一遍
        new_count = afdian.sync_new_orders(db)
        if new_count:
            logger.info("爱发电主动入账 %d 笔新订单", new_count)
        ok, total = afdian.sync_pending(db)
        if ok:
            logger.info("爱发电自动核销 %d/%d 笔待处理订单", ok, total)
    except Exception as exc:
        logger.warning("爱发电对账失败：%s", exc)
        db.rollback()
    finally:
        db.close()


def _tick_guarded() -> None:
    """_tick 的带状态包装，供看门狗判断是否卡死。"""
    _tick_state["running"] = True
    _tick_state["started_at"] = time.time()
    try:
        _tick()
    finally:
        _tick_state["running"] = False
        _tick_state["started_at"] = 0.0


def _watchdog_loop() -> None:
    """每 30 秒检查一次：_tick 卡死超过 15 分钟就退出进程，交给 Docker 重启自愈。"""
    while True:
        time.sleep(30)
        if not _tick_state["running"]:
            continue
        stuck = time.time() - _tick_state["started_at"]
        if stuck > _TICK_TIMEOUT_SECONDS:
            logger.error("_tick 已卡住 %d 秒（无超时请求/锁等待），退出进程触发容器重启自愈", int(stuck))
            try:
                os._exit(1)
            except Exception:
                pass


def start_scheduler() -> None:
    global _scheduler
    if _scheduler is not None:
        return
    _scheduler = BackgroundScheduler(timezone="Asia/Shanghai", daemon=True)
    _scheduler.add_job(_tick_guarded, "interval", seconds=60, id="demu_cron_tick",
                       max_instances=1, coalesce=True)
    threading.Thread(target=_watchdog_loop, name="demu-tick-watchdog", daemon=True).start()
    _scheduler.add_job(_afdian_sync, "interval", minutes=3,
                       id="demu_afdian_sync", max_instances=1, coalesce=True)
    _scheduler.start()
    logger.info("自动化调度器已启动")


def stop_scheduler() -> None:
    global _scheduler
    if _scheduler is not None:
        _scheduler.shutdown(wait=False)
        _scheduler = None
