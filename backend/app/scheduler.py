# -*- coding: utf-8 -*-
"""Demu 刷步 - 自动化调度器（APScheduler，规则驱动，多账号 + 分账号策略）

支持：单/多时段、时段内随机延迟、分段提交、失败重试、账号错峰、当天已刷跳过、
每 N 天 / 每月指定日期。所有数据库事务都只做短操作，网络请求一律在事务之外。
"""
import logging
import os
import random
import threading
import time
from datetime import datetime, timedelta

import pytz
from apscheduler.schedulers.background import BackgroundScheduler

from app.billing import balance, release_request, reserve_request
from app.config import MAX_STEPS
from app.database import AutomationRule, SessionLocal, StepLog, ZeppAccount, load_json
from app.tzutil import day_start_utc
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

# 时段补跑窗：到点后 N 分钟内仍可补执行一次（防 tick 抖动 / 容器重启导致当天漏刷）
CATCHUP_MINUTES = 15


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


def _parse_slots(rule: AutomationRule) -> list[dict]:
    """规则时段：新字段 slots 优先；老规则回落到 hour/minute 单时段。"""
    raw = load_json(rule.slots, [])
    out: list[dict] = []
    if isinstance(raw, list):
        for item in raw:
            if not isinstance(item, dict):
                continue
            t = str(item.get("t") or "").strip()
            parts = t.split(":")
            if len(parts) != 2:
                continue
            try:
                h, m = int(parts[0]), int(parts[1])
            except (TypeError, ValueError):
                continue
            if not (0 <= h <= 23 and 0 <= m <= 59):
                continue
            out.append({
                "t": f"{h:02d}:{m:02d}",
                "window": max(0, min(180, int(item.get("window") or 0))),
                "stages": max(1, min(3, int(item.get("stages") or 1))),
                "gap": max(1, min(10, int(item.get("gap") or 5))),
                # 该时段独立目标步数（0 = 跟随规则全局策略），用于按时间递进刷步
                "steps": max(0, min(MAX_STEPS, int(item.get("steps") or 0))),
            })
    if not out:
        out = [{"t": f"{rule.hour:02d}:{rule.minute:02d}", "window": 0, "stages": 1, "gap": 5}]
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
    if rule.frequency == "every_n_days":
        n = max(1, int(rule.every_n_days or 1))
        try:
            anchor = datetime.strptime(rule.anchor_date or now.strftime("%Y-%m-%d"), "%Y-%m-%d").date()
        except ValueError:
            anchor = now.date()
        return (now.date() - anchor).days % n == 0
    if rule.frequency == "monthly":
        return now.day in _parse_int_list(rule.monthly_days)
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


def _mark_rule_run(rule_id: int, today: str, key: str | None = None) -> None:
    """短事务落 last_run_date/last_run_key：不与网络请求共用事务。"""
    db = SessionLocal()
    try:
        rule = db.get(AutomationRule, rule_id)
        if rule is not None:
            rule.last_run_date = today
            if key:
                rule.last_run_key = key
            db.commit()
    except Exception as exc:
        db.rollback()
        logger.warning("rule=%s 写入 last_run 失败：%s", rule_id, exc)
    finally:
        db.close()


def _today_key(now: datetime) -> str:
    return now.strftime("%Y-%m-%d")


def _run_keys(rule: AutomationRule) -> set[str]:
    """已执行时段键（逗号分隔存在 last_run_key，SQLite 不截断长度）。"""
    raw = (rule.last_run_key or "").strip()
    return {k.strip() for k in raw.split(",") if k.strip()}


def _prune_run_keys(keys: set[str], today: str) -> set[str]:
    """只保留今天和昨天的键，避免长期膨胀。"""
    yesterday = (datetime.strptime(today, "%Y-%m-%d") - timedelta(days=1)).strftime("%Y-%m-%d")
    return {k for k in keys if k[:10] in (today, yesterday)}


def _due_slots(rule: AutomationRule, now: datetime, today: str) -> list[tuple[int, str, dict]]:
    """当前分钟命中的时段。

    - 随机窗口偏移按 规则+日期+时段 固定，重启后不漂移；
    - 命中后允许 CATCHUP_MINUTES 的补跑窗：tick 抖动 / 容器重启错过那一分钟时，
      仍能在窗口内补执行一次，而不是当天作废；
    - 时段键用「目标日期#HH:MM」，改时段列表不会因序号错位重复执行；
    - 23:5x 的时段跨零点时，用昨天的目标日期继续匹配补跑窗。
    """
    minute_now = now.hour * 60 + now.minute
    done = _run_keys(rule)
    out: list[tuple[int, str, dict]] = []
    for i, slot in enumerate(_parse_slots(rule)):
        slot_t = slot["t"]
        h, m = (int(x) for x in slot_t.split(":"))
        base = h * 60 + m
        window = int(slot.get("window") or 0)
        offset = random.Random(f"{rule.id}:{today}:{i}").randint(0, window) if window > 0 else 0
        target = base + offset

        # 目标可能在今天，也可能是昨天（仅跨零点场景）
        for day_shift in (0, -1440):
            start = target + day_shift
            if not (start <= minute_now <= start + CATCHUP_MINUTES):
                continue
            if day_shift:
                base_date = datetime.strptime(today, "%Y-%m-%d") - timedelta(days=1)
                key_date = base_date.strftime("%Y-%m-%d")
            else:
                key_date = today
            key = f"{key_date}#{slot_t}"
            if key in done:
                break
            out.append((i, key, slot))
            break
    return out


# ---------- 失败重试队列（进程内；重启丢弃但不会重复扣费） ----------
_retry_lock = threading.Lock()
_retry_queue: list[dict] = []


def _enqueue_retry(rule_id: int, user_id: int, account_id: int, steps: int,
                   left: int, gap_min: int) -> None:
    with _retry_lock:
        # 同规则同账号只保留一条，避免叠加
        _retry_queue[:] = [
            x for x in _retry_queue
            if not (x["rule_id"] == rule_id and x["account_id"] == account_id)
        ]
        _retry_queue.append({
            "rule_id": rule_id,
            "user_id": user_id,
            "account_id": account_id,
            "steps": steps,
            "left": max(0, left),
            "due": time.time() + max(1, gap_min) * 60,
        })


def _write_step_log(rule, account, steps: int, ok: bool, msg: str,
                    label: str, account_name: str | None, due: int = 0) -> int | None:
    """短事务写刷步日志（成功结算 / 失败退款），返回结算后余额。"""
    db = SessionLocal()
    try:
        if due and not ok:
            # 成功已在 reserve_request 预扣，这里只处理失败退次退分
            try:
                release_request(db, rule.user_id, account.id, due)
            except Exception as exc:
                logger.warning("rule=%s account=%s 计费结算失败：%s",
                               getattr(rule, "id", "?"), getattr(account, "id", "?"), exc)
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
        if ok:
            # 首次刷步成功 → 补发中风险账户的试用尾款
            from app.trial_guard import settle_deferred
            settle_deferred(db, rule.user_id)
        db.commit()
        return balance(db, rule.user_id)
    except Exception as exc:
        db.rollback()
        logger.warning("rule=%s account=%s 写刷步日志失败：%s", getattr(rule, "id", "?"),
                       getattr(account, "id", "?"), exc)
        return None
    finally:
        db.close()


def _run_account(rule, account, entry: dict | None,
                 stages: int = 1, gap_min: int = 5, slot_steps: int = 0) -> bool:
    """单账号一轮：计费预检（短事务）→ 网络刷步（不持锁）→ 结算写日志（短事务）。

    slot_steps > 0 时用该时段自己的目标步数（覆盖规则全局策略），实现按时间递进。
    """
    steps = slot_steps if slot_steps > 0 else _resolve_steps(rule, account, entry)
    zepp_user = decrypt_zepp_secret(account.zepp_user)
    zepp_pwd = decrypt_zepp_secret(account.zepp_password)
    label = mask_account(zepp_user)
    account_name = account.note or None

    # 1) 计费预检：写库后立刻 commit 释放锁
    db = SessionLocal()
    try:
        ok_bill, bill_msg, due = reserve_request(db, rule.user_id, account.id)
        db.commit()
    except Exception as exc:
        db.rollback()
        logger.warning("rule=%s account=%s 计费预检异常：%s", rule.id, account.id, exc)
        return False
    finally:
        db.close()

    if not ok_bill:
        _write_step_log(rule, account, steps, False, bill_msg, label, account_name)
        logger.warning("rule=%s account=%s 积分不足跳过: %s", rule.id, account.id, bill_msg)
        return False

    # 2) 网络刷步：不持有任何数据库锁；分段时逐步递增，最后一步落到目标步数
    total_stages = max(1, min(3, int(stages or 1)))
    msg, ok, sent = "", False, steps
    for k in range(1, total_stages + 1):
        if k > 1:
            time.sleep(max(1, int(gap_min or 5)) * 60)
        sent = steps if k == total_stages else max(1000, int(steps * k / total_stages))
        try:
            msg, ok = submit_steps(zepp_user, zepp_pwd, sent, timeout=40)
        except Exception as exc:
            msg, ok = f"自动化刷步异常：{type(exc).__name__}", False
        if not ok:
            break

    # 3) 结算 + 日志（成功结算、失败退款）
    left = _write_step_log(rule, account, sent, ok, msg, label, account_name, due)
    logger.info("rule=%s account=%s steps=%s ok=%s msg=%s points_left=%s",
                rule.id, account.id, sent, ok, (msg or "")[:120], left)
    return ok


def _run_rule_slot(rule_id: int, slot_index: int) -> None:
    """执行一条规则的一个时段（独立线程；账号错峰 + 可选分段 + 失败重试）。"""
    db = SessionLocal()
    rule = None
    accounts: list[ZeppAccount] = []
    per_account: dict = {}
    slot: dict = {}
    try:
        rule = db.query(AutomationRule).filter(AutomationRule.id == rule_id).first()
        if rule is None or not rule.enabled:
            return
        slots = _parse_slots(rule)
        slot = slots[slot_index] if 0 <= slot_index < len(slots) else slots[0]

        target_ids = _parse_int_list(rule.account_ids)
        query = db.query(ZeppAccount).filter(ZeppAccount.user_id == rule.user_id)
        if target_ids:
            query = query.filter(ZeppAccount.id.in_(target_ids))
        accounts = query.all()
        per_account = load_json(rule.per_account, {})
    finally:
        db.close()

    if not accounts:
        logger.warning("rule=%s 无可用账号，跳过", rule_id)
        return

    stagger = max(0, min(60, int(rule.stagger_seconds or 0)))
    for idx, account in enumerate(accounts):
        if idx and stagger:
            time.sleep(stagger)
        try:
            if rule.skip_done:
                db = SessionLocal()
                try:
                    done = (
                        db.query(StepLog)
                        .filter(
                            StepLog.account_id == account.id,
                            StepLog.success.is_(True),
                            StepLog.created_at >= day_start_utc(),
                        )
                        .first()
                    )
                finally:
                    db.close()
                if done:
                    logger.info("rule=%s account=%s 今天已刷过，按设置跳过", rule.id, account.id)
                    continue

            entry = per_account.get(str(account.id))
            steps = _resolve_steps(rule, account, entry)
            ok = _run_account(rule, account, entry,
                              stages=int(slot.get("stages") or 1),
                              gap_min=int(slot.get("gap") or 5),
                              slot_steps=int(slot.get("steps") or 0))
            if not ok and int(rule.retry_count or 0) > 0:
                _enqueue_retry(rule.id, rule.user_id, account.id, steps,
                               int(rule.retry_count) - 1, int(rule.retry_gap or 10))
        except Exception as exc:
            logger.warning("rule=%s account=%s 执行异常：%s", rule_id, account.id, exc)


def _process_retries() -> None:
    """处理到期重试：单账号、不重复分段，失败继续排下一次。"""
    now_ts = time.time()
    with _retry_lock:
        due_items = [x for x in _retry_queue if x["due"] <= now_ts]
        for x in due_items:
            _retry_queue.remove(x)
    if not due_items:
        return

    for item in due_items:
        db = SessionLocal()
        rule = account = None
        try:
            rule = db.query(AutomationRule).filter(AutomationRule.id == item["rule_id"]).first()
            if rule is None or not rule.enabled:
                continue
            account = (
                db.query(ZeppAccount)
                .filter(ZeppAccount.id == item["account_id"],
                        ZeppAccount.user_id == rule.user_id)
                .first()
            )
        finally:
            db.close()
        if rule is None or account is None:
            continue
        try:
            ok = _run_account(rule, account, {"mode": "fixed", "steps": int(item["steps"])},
                              stages=1, gap_min=1)
            logger.info("rule=%s account=%s 重试结果 ok=%s 剩余=%s",
                        rule.id, account.id, ok, item["left"])
            if not ok and item["left"] > 0:
                _enqueue_retry(rule.id, rule.user_id, account.id, int(item["steps"]),
                               item["left"] - 1, int(rule.retry_gap or 10))
        except Exception as exc:
            logger.warning("重试执行失败：%s", exc)


def _tick() -> None:
    """每分钟检查一次：命中时段且该时段当天未执行 → 起线程执行；同时补跑失败重试。"""
    now = datetime.now(BJ_TZ)
    today = _today_key(now)

    try:
        _process_retries()
    except Exception as exc:
        logger.warning("重试队列处理失败：%s", exc)

    db = SessionLocal()
    try:
        rules = db.query(AutomationRule).filter(AutomationRule.enabled.is_(True)).all()
        for rule in rules:
            if not _frequency_match(rule, now):
                continue
            keys = _prune_run_keys(_run_keys(rule), today)
            for slot_index, key, _slot in _due_slots(rule, now, today):
                if key in keys:
                    continue
                keys.add(key)
                rule.last_run_key = ",".join(sorted(keys))
                rule.last_run_date = today
                db.commit()
                threading.Thread(
                    target=_run_rule_slot,
                    args=(rule.id, slot_index),
                    name=f"demu-rule-{rule.id}-{slot_index}",
                    daemon=True,
                ).start()
                logger.info("rule=%s slot=%s 触发（%s）", rule.id, slot_index, key)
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
