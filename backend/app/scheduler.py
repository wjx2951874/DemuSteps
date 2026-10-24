# -*- coding: utf-8 -*-
"""Demu 刷步 - 定时自动刷（APScheduler，每用户独立配置）"""
import logging
import random
from datetime import datetime

import pytz
from apscheduler.schedulers.background import BackgroundScheduler

from app.database import CronConfig, SessionLocal, StepLog, ZeppBinding
from app.security import decrypt_zepp_secret
from app.zepp_client import submit_steps

logger = logging.getLogger("demu.cron")

BJ_TZ = pytz.timezone("Asia/Shanghai")

_scheduler: BackgroundScheduler | None = None


def _tick() -> None:
    """每分钟检查一次：到点且当日未执行的定时任务执行一次。"""
    now = datetime.now(BJ_TZ)
    today = now.strftime("%Y-%m-%d")
    hour, minute = now.hour, now.minute

    db = SessionLocal()
    try:
        jobs = (
            db.query(CronConfig)
            .filter(
                CronConfig.enabled.is_(True),
                CronConfig.hour == hour,
                CronConfig.minute == minute,
            )
            .all()
        )
        for cfg in jobs:
            if cfg.last_run_date == today:
                continue
            binding = db.query(ZeppBinding).filter(ZeppBinding.user_id == cfg.user_id).first()
            if binding is None:
                logger.warning("cron user=%s 未绑定 Zepp，跳过", cfg.user_id)
                cfg.last_run_date = today
                db.commit()
                continue
            zepp_user = decrypt_zepp_secret(binding.zepp_user)
            zepp_pwd = decrypt_zepp_secret(binding.zepp_password)
            steps = random.randint(cfg.min_step, cfg.max_step)
            try:
                msg, ok = submit_steps(zepp_user, zepp_pwd, steps, timeout=40)
            except Exception as exc:
                msg, ok = f"定时刷步异常：{type(exc).__name__}", False
            db.add(StepLog(user_id=cfg.user_id, steps=steps, success=ok, source="cron", message=msg[:500]))
            cfg.last_run_date = today
            db.commit()
            logger.info("cron user=%s steps=%s ok=%s msg=%s", cfg.user_id, steps, ok, msg[:120])
    finally:
        db.close()


def start_scheduler() -> None:
    global _scheduler
    if _scheduler is not None:
        return
    _scheduler = BackgroundScheduler(timezone="Asia/Shanghai", daemon=True)
    _scheduler.add_job(_tick, "interval", seconds=60, id="demu_cron_tick", max_instances=1, coalesce=True)
    _scheduler.start()
    logger.info("定时调度器已启动")


def stop_scheduler() -> None:
    global _scheduler
    if _scheduler is not None:
        _scheduler.shutdown(wait=False)
        _scheduler = None
