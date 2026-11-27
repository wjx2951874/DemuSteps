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

# 后台任务运行状态：用于卡死自愈（网络请求已全部带超时，这里是最后兜底）
_JOB_STATE = {
    "tick": {"running": False, "started_at": 0.0, "last_ok_at": 0.0, "last_error": ""},
    "afdian": {"running": False, "started_at": 0.0, "last_ok_at": 0.0, "last_error": ""},
}
_JOB_TIMEOUT_SECONDS = 900  # 单个任务超过 15 分钟未结束视为卡死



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


def _mark_rule_run(rule_id: int, today: str) -> None:
    """短事务落 last_run_date：不与网络请求共用事务。"""
    db = SessionLocal()
    try:
        rule = db.get(AutomationRule, rule_id)
        if rule is not None:
            rule.last_run_date = today
            db.commit()
    except Exception as exc:
        db.rollback()
        logger.warning("rule=%s 写入 last_run_date 失败：%s", rule_id, exc)
    finally:
        db.close()


def _write_step_log(rule, account, steps: int, ok: bool, msg: str,
                    label: str, account_name: str | None, due: int = 0) -> int | None:
    """短事务写刷步日志（成功时一并结算积分），返回结算后余额。"""
    db = SessionLocal()
    try:
        if ok and due:
            settle_request(db, rule.user_id, account.id, due)
        db.add(StepLog(
            user_id=rule.user_id,
            account_id=account.id,
            account_label=label,
            account_name=account_name,
            steps=steps,
            success=ok,
            source="cron",
            message=(msg or "")[:500],
            rule_id=rule.id,
            rule_name=rule.name or None,
        ))
        db.commit()
        return balance(db, rule.user_id)
    except Exception as exc:
        db.rollback()
        logger.warning("rule=%s account=%s 写刷步日志失败：%s", getattr(rule, "id", "?"),
                       getattr(account, "id", "?"), exc)
        return None
    finally:
        db.close()


def _run_account(rule, account, entry: dict | None) -> None:
    """单账号一轮：计费预检（短事务）→ 网络刷步（不持锁）→ 结算写日志（短事务）。

    关键约束：Zepp 网络请求必须发生在事务之外，否则 SQLite 写锁会被网络耗时拖住，
    App 端写请求会撞 database is locked，严重时整个调度器卡死。
    """
    steps = _resolve_steps(rule, account, entry)
    zepp_user = decrypt_zepp_secret(account.zepp_user)
    zepp_pwd = decrypt_zepp_secret(account.zepp_password)
    label = mask_account(zepp_user)
    account_name = account.note or None

    # 1) 计费预检：写库后立刻 commit 释放锁
    db = SessionLocal()
    try:
        ok_bill, bill_msg, due = request_due(db, rule.user_id, account.id)
        db.commit()
    except Exception as exc:
        db.rollback()
        logger.warning("rule=%s account=%s 计费预检异常：%s", rule.id, account.id, exc)
        return
    finally:
        db.close()

    if not ok_bill:
        _write_step_log(rule, account, steps, False, bill_msg, label, account_name)
        logger.warning("rule=%s account=%s 积分不足跳过: %s", rule.id, account.id, bill_msg)
        return

    # 2) 网络刷步：此刻不持有任何数据库锁
    try:
        msg, ok = submit_steps(zepp_user, zepp_pwd, steps, timeout=40)
    except Exception as exc:
        msg, ok = f"自动化刷步异常：{type(exc).__name__}", False

    # 3) 结算 + 日志：短事务
    left = _write_step_log(rule, account, steps, ok, msg, label, account_name, due)
    logger.info("rule=%s account=%s steps=%s ok=%s msg=%s points_left=%s",
                rule.id, account.id, steps, ok, (msg or "")[:120], left)


def _tick() -> None:
    """每分钟检查一次：到点、频率命中且当日未执行的规则执行一次。

    事务边界：所有网络请求（Zepp 刷卡/提交步数）都必须发生在事务之外。
    历史事故：写事务 + 无超时网络请求把 SQLite 写锁持有 10 小时，调度器整体卡死。
    """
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
    finally:
        db.close()

    for rule in rules:
        if rule.last_run_date == today:
            continue
        if not _frequency_match(rule, now):
            continue

        target_ids = _parse_int_list(rule.account_ids)
        db = SessionLocal()
        try:
            query = db.query(ZeppAccount).filter(ZeppAccount.user_id == rule.user_id)
            if target_ids:
                query = query.filter(ZeppAccount.id.in_(target_ids))
            accounts = query.all()
        finally:
            db.close()

        if not accounts:
            logger.warning("rule=%s user=%s 无可用账号，跳过", rule.id, rule.user_id)
            _mark_rule_run(rule.id, today)
            continue

        per_account = load_json(rule.per_account, {})
        for account in accounts:
            try:
                _run_account(rule, account, per_account.get(str(account.id)))
            except Exception as exc:
                logger.warning("rule=%s account=%s 执行异常：%s",
                               getattr(rule, "id", "?"), getattr(account, "id", "?"), exc)

        _mark_rule_run(rule.id, today)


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


def _guarded(name: str, fn):
    """给后台任务包一层运行状态，供看门狗判断卡死。"""
    def wrapper() -> None:
        st = _JOB_STATE[name]
        st["running"] = True
        st["started_at"] = time.time()
        try:
            fn()
            st["last_ok_at"] = time.time()
            st["last_error"] = ""
        except Exception as exc:  # noqa: BLE001
            st["last_error"] = f"{type(exc).__name__}: {exc}"[:200]
            raise
        finally:
            st["running"] = False
            st["started_at"] = 0.0
    wrapper.__name__ = f"{fn.__name__}_guarded"
    return wrapper


def job_health() -> dict:
    """后台任务健康快照，供 /api/health 暴露（外部可据此判断调度是否还在跑）。"""
    now = time.time()
    out = {}
    for name, st in _JOB_STATE.items():
        out[name] = {
            "running": st["running"],
            "stuck_seconds": int(now - st["started_at"]) if st["running"] else 0,
            "last_ok_ago": int(now - st["last_ok_at"]) if st["last_ok_at"] else None,
            "last_error": st.get("last_error") or "",
        }
    return out


def _watchdog_loop() -> None:
    """每 30 秒检查：任一后台任务卡死超过 15 分钟就退出进程，交给 Docker 重启自愈。"""
    while True:
        time.sleep(30)
        now_ts = time.time()
        for name, st in _JOB_STATE.items():
            if not st["running"]:
                continue
            stuck = now_ts - st["started_at"]
            if stuck > _JOB_TIMEOUT_SECONDS:
                logger.error("%s 已卡住 %d 秒（无超时网络请求或锁等待），退出进程触发容器重启自愈",
                             name, int(stuck))
                try:
                    os._exit(1)
                except Exception:
                    pass


def start_scheduler() -> None:
    global _scheduler
    if _scheduler is not None:
        return
    _scheduler = BackgroundScheduler(timezone="Asia/Shanghai", daemon=True)
    _scheduler.add_job(_guarded("tick", _tick), "interval", seconds=60, id="demu_cron_tick",
                       max_instances=1, coalesce=True)
    threading.Thread(target=_watchdog_loop, name="demu-tick-watchdog", daemon=True).start()
    _scheduler.add_job(_guarded("afdian", _afdian_sync), "interval", minutes=3,
                       id="demu_afdian_sync", max_instances=1, coalesce=True)
    _scheduler.start()
    logger.info("自动化调度器已启动")


def stop_scheduler() -> None:
    global _scheduler
    if _scheduler is not None:
        _scheduler.shutdown(wait=False)
        _scheduler = None
