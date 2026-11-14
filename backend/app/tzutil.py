"""时区工具：业务的「一天」一律以北京时间（Asia/Shanghai）为准。

容器 / 宿主机时区不可靠（Docker 默认 UTC），所以所有「今天」判断都显式用 CST，
并且把日界换算成 UTC 再和库里的 created_at 比较（库里存的是 UTC）。
"""
from datetime import date, datetime, time, timezone
from zoneinfo import ZoneInfo

CST = ZoneInfo("Asia/Shanghai")


def now_cst() -> datetime:
    return datetime.now(CST)


def today_cst() -> date:
    return now_cst().date()


def today_cst_str() -> str:
    return today_cst().strftime("%Y-%m-%d")


def day_start_utc() -> datetime:
    """北京时间今天 00:00 对应的 UTC 时刻（带 tzinfo，可直接和 created_at 比较）"""
    start = datetime.combine(today_cst(), time.min, tzinfo=CST)
    return start.astimezone(timezone.utc)


def to_cst_date(dt: datetime | None) -> date:
    """库里的时间（naive 视为 UTC）→ 北京时间的日期"""
    if dt is None:
        return today_cst()
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=timezone.utc)
    return dt.astimezone(CST).date()
