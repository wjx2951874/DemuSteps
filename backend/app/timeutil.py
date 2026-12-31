# -*- coding: utf-8 -*-
"""时间序列化：库里统一存 UTC（naive），出参统一转北京时间并带 +08:00 偏移。

客户端（App/网页）直接展示字符串时不必再做时区换算；会解析 ISO 的客户端
（如 StepsRecordScreen 用 OffsetDateTime）按偏移量换算到设备本地，结果一致。
"""
from datetime import timezone

import pytz

BJ_TZ = pytz.timezone("Asia/Shanghai")


def bj_iso(dt) -> str | None:
    """naive UTC datetime -> '2026-11-14T23:53:35+08:00'"""
    if dt is None:
        return None
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=timezone.utc)
    return dt.astimezone(BJ_TZ).isoformat()


def bj_hm(dt) -> str:
    """naive UTC datetime -> '12-31 15:06'（北京时间，分钟精度）。

    给「直接展示字符串、不做二次换算」的客户端用（管理后台 App 面板、
    快捷指令文本回复）：库里存的是 UTC，不转就会整整差 8 小时。
    """
    if dt is None:
        return ""
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=timezone.utc)
    return dt.astimezone(BJ_TZ).strftime("%m-%d %H:%M")
