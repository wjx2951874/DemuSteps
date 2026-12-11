# -*- coding: utf-8 -*-
"""远程配置中心（remote config）

目标：不发版就能改规则、改文案、开关功能（详见 docs/REMOTE_CONFIG.md）

三层：
1. params —— 计费/充值等数值规则，服务端读这里的值**真正生效**（不是只改文案）
2. flags  —— 功能开关/灰度，客户端按「版本 + 白名单 + 百分比」决定入口显隐
3. texts  —— 公告、提示文案

存储：app_config 表 key = remote_config，JSON 文档。
读取：60 秒 TTL 内存缓存；每个 /api 请求最多 1 分钟查一次库。
生效：sync() 把参数写回各模块的模块级常量（billing / afdian / trial_guard 等），
      因为历史代码大量 `from app.billing import DAILY_FEE`，直接改变量名会牵一发动全身。
"""
from __future__ import annotations

import json
import logging
import threading
import time
from datetime import datetime
from typing import Any

log = logging.getLogger("demu.remote")

CONFIG_KEY = "remote_config"
TTL_SECONDS = 60

# ---- 默认值（也是白名单：只允许改这里列出的键） ----
DEFAULT_PARAMS: dict[str, Any] = {
    # 试用
    "trial_points": 10,
    "trial_defer_first": 6,
    "trial_defer_rest": 4,
    # 计费
    "bind_fee": 5,
    "force_rebind_fee": 10,
    "daily_fee": 1,
    "free_credit": 10,
    "free_requests": 25,
    # 充值
    "point_rate": 3,
    "packs": {"6.0": 30, "3.0": 12, "2.5": 10},
    "trial_pack_amount": 3.0,
    "trial_upgrade_amount": 4.0,
    "trial_upgrade_points": 18,
}

DEFAULT_FLAGS: dict[str, Any] = {
    # 后台「用户档案」入口；关掉后 App 里入口消失（服务端接口 403）
    "admin_archive": {"on": True, "percent": 100, "min_version": 0, "max_version": 9999,
                      "users": [], "note": "用户档案查看"},
    # 首页公告条
    "home_notice": {"on": False, "percent": 100, "min_version": 0, "max_version": 9999,
                    "users": [], "note": "首页公告"},
}

DEFAULT_TEXTS: dict[str, str] = {
    "home_notice": "",
    # 最新安卓版本信息（JSON 字符串）：版本检查接口下发；后台改这里即可提示用户更新，无需发版
    # {"version_code":48,"version_name":"0.6.44-beta","download_url":"","release_note":"","force":false}
    "latest_app": "",
}

PARAM_LABELS = {
    "trial_points": "试用赠送积分",
    "trial_defer_first": "观察用户先发积分",
    "trial_defer_rest": "首次刷步后补发",
    "bind_fee": "绑定账号扣费",
    "force_rebind_fee": "强制换绑扣费",
    "daily_fee": "当日首刷费",
    "free_credit": "免首刷所需累计积分",
    "free_requests": "每日免费次数",
    "point_rate": "零买 1 元兑积分",
    "packs": "充值套餐（元→积分）",
    "trial_pack_amount": "体验单价（元）",
    "trial_upgrade_amount": "升级包单价（元）",
    "trial_upgrade_points": "升级包积分",
}

_lock = threading.RLock()
_cache: dict[str, Any] = {"ts": 0.0, "doc": None}


def _now_iso() -> str:
    return datetime.now().astimezone().isoformat(timespec="seconds")


def _empty_doc() -> dict:
    return {
        "revision": 0,
        "updated_at": "",
        "updated_by": 0,
        "params": dict(DEFAULT_PARAMS),
        "flags": json.loads(json.dumps(DEFAULT_FLAGS)),
        "texts": dict(DEFAULT_TEXTS),
    }


def _merge(raw: dict | None) -> dict:
    doc = _empty_doc()
    if not isinstance(raw, dict):
        return doc
    for k, v in (raw.get("params") or {}).items():
        if k in DEFAULT_PARAMS:
            doc["params"][k] = v
    for k, v in (raw.get("flags") or {}).items():
        if k not in DEFAULT_FLAGS or not isinstance(v, dict):
            continue
        merged = dict(DEFAULT_FLAGS[k])
        merged.update({kk: vv for kk, vv in v.items()
                       if kk in ("on", "percent", "min_version", "max_version", "users", "note")})
        doc["flags"][k] = merged
    for k, v in (raw.get("texts") or {}).items():
        if k in DEFAULT_TEXTS and isinstance(v, str):
            doc["texts"][k] = v
    for k in ("revision", "updated_by"):
        if isinstance(raw.get(k), (int, float)):
            doc[k] = int(raw[k])
    if isinstance(raw.get("updated_at"), str):
        doc["updated_at"] = raw["updated_at"]
    return doc


def load(db=None) -> dict:
    """读库并合并默认值（不缓存）。db=None 时自建会话。"""
    from app.database import AppConfig, SessionLocal

    own = False
    if db is None:
        db = SessionLocal()
        own = True
    try:
        row = db.get(AppConfig, CONFIG_KEY)
        raw = None
        if row and row.value:
            try:
                raw = json.loads(row.value)
            except Exception:
                log.warning("remote_config JSON 解析失败，回退默认值")
        return _merge(raw)
    finally:
        if own:
            db.close()


def doc(refresh: bool = False) -> dict:
    """带 60 秒缓存的有效配置"""
    with _lock:
        if not refresh and _cache["doc"] and time.time() - _cache["ts"] < TTL_SECONDS:
            return _cache["doc"]
    d = load()
    with _lock:
        _cache["doc"] = d
        _cache["ts"] = time.time()
    return d


def params() -> dict:
    return doc()["params"]


def p(key: str, default: Any = None) -> Any:
    return params().get(key, default)


def texts() -> dict:
    return doc()["texts"]


# ---- 把参数写回各模块常量，做到「改了真生效」 ----

_MODULE_MAP: list[tuple[str, dict[str, str]]] = [
    # (模块路径, {模型里的键: 模块里的常量名})
    ("app.billing", {
        "trial_points": "TRIAL_POINTS",
        "bind_fee": "BIND_FEE",
        "force_rebind_fee": "FORCE_REBIND_FEE",
        "daily_fee": "DAILY_FEE",
        "free_credit": "FREE_CREDIT",
        "free_requests": "FREE_REQUESTS",
    }),
    ("app.billing", {
        "free_credit": "FREE_DAYS",
    }),
    ("app.billing", {
        "free_credit": "FREE_TIMES",
    }),
    ("app.afdian", {
        "point_rate": "POINT_RATE",
        "packs": "BONUS_PACKS",
        "trial_upgrade_points": "TRIAL_UPGRADE_POINTS",
        "trial_pack_amount": "TRIAL_PACK_AMOUNT",
        "trial_upgrade_amount": "TRIAL_UPGRADE_AMOUNT",
    }),
    ("app.trial_guard", {
        "trial_points": "TRIAL_TOTAL_POINTS",
        "trial_defer_first": "TRIAL_DEFER_FIRST",
        "trial_defer_rest": "TRIAL_DEFER_REST",
    }),
    # 这些模块在 import 时复制了常量，必须同步覆盖，否则仍是旧值
    ("app.routers.shortcut", {
        "free_credit": "FREE_CREDIT",
        "free_requests": "FREE_REQUESTS",
        "force_rebind_fee": "FORCE_REBIND_FEE",
    }),
    ("app.routers.accounts", {
        "force_rebind_fee": "FORCE_REBIND_FEE",
    }),
    ("app.routers.points", {
        "daily_fee": "DAILY_FEE",
    }),
]


def _coerce(name: str, value: Any) -> Any:
    if name == "packs":
        if isinstance(value, dict):
            return {float(k): int(v) for k, v in value.items()}
        if isinstance(value, str):
            mp = json.loads(value)
            return {float(k): int(v) for k, v in mp.items()}
    if name in ("point_rate", "trial_pack_amount", "trial_upgrade_amount"):
        return float(value)
    return int(value)


def sync(d: dict | None = None) -> None:
    """把有效参数写入各模块常量。可反复调用，幂等。"""
    d = d or doc()
    for mod_name, mapping in _MODULE_MAP:
        try:
            mod = __import__(mod_name, fromlist=["_x"])
        except Exception:
            continue  # 模块还没被导入（比如路由未加载）就跳过
        for key, const in mapping.items():
            if key not in d["params"]:
                continue
            try:
                setattr(mod, const, _coerce(key, d["params"][key]))
            except Exception:
                log.warning("同步 %s.%s 失败", mod_name, const)


def refresh_if_stale() -> None:
    """中间件调用：TTL 到期才读库 + 同步"""
    with _lock:
        fresh = _cache["doc"] is not None and time.time() - _cache["ts"] < TTL_SECONDS
    if fresh:
        return
    try:
        d = load()
        with _lock:
            _cache["doc"] = d
            _cache["ts"] = time.time()
        sync(d)
    except Exception as e:  # 配置坏了不能拖垮业务
        log.warning("远程配置刷新失败：%s", e)


def invalidate() -> None:
    with _lock:
        _cache["ts"] = 0.0


# ---- 保存（后台） ----

def _validate_params(patch: dict) -> dict:
    out: dict[str, Any] = {}
    for k, v in (patch or {}).items():
        if k not in DEFAULT_PARAMS:
            raise ValueError(f"未知参数 {k}")
        if k != "packs":
            if isinstance(v, bool) or not isinstance(v, (int, float)):
                raise ValueError(f"参数 {k} 必须是数字")
            if v < 0:
                raise ValueError(f"参数 {k} 不能为负")
            out[k] = float(v) if isinstance(DEFAULT_PARAMS[k], float) else int(v)
    if "packs" in patch:
        packs = patch["packs"]
        if isinstance(packs, str):
            packs = json.loads(packs)
        if not isinstance(packs, dict):
            raise ValueError("packs 必须是 {金额: 积分} 对象")
        clean = {}
        for amt, pts in packs.items():
            try:
                a, pp = float(amt), int(pts)
            except Exception:
                raise ValueError(f"套餐 {amt} 格式不对")
            if a <= 0 or pp < 0:
                raise ValueError("套餐金额需大于 0，积分不能为负")
            clean[f"{a:.2f}".rstrip("0").rstrip(".")] = pp
        out["packs"] = clean
    return out


def _validate_flags(patch: dict) -> dict:
    out: dict[str, Any] = {}
    for name, cfg in (patch or {}).items():
        if name not in DEFAULT_FLAGS:
            raise ValueError(f"未知开关 {name}")
        if not isinstance(cfg, dict):
            raise ValueError(f"开关 {name} 必须是对象")
        merged = dict(DEFAULT_FLAGS[name])
        if "on" in cfg:
            merged["on"] = bool(cfg["on"])
        if "percent" in cfg:
            try:
                merged["percent"] = max(0, min(100, int(cfg["percent"])))
            except Exception:
                raise ValueError(f"开关 {name} 的 percent 必须是 0-100")
        for k in ("min_version", "max_version"):
            if k in cfg:
                try:
                    merged[k] = max(0, int(cfg[k]))
                except Exception:
                    raise ValueError(f"开关 {name} 的 {k} 必须是数字")
        if "users" in cfg:
            if not isinstance(cfg["users"], list):
                raise ValueError("users 必须是用户 id 数组")
            merged["users"] = [int(u) for u in cfg["users"]]
        if "note" in cfg:
            merged["note"] = str(cfg["note"])[:40]
        out[name] = merged
    return out


def save(db, patch: dict, updated_by: int = 0) -> dict:
    """合并保存。返回新的完整文档；同时刷新缓存并同步模块常量。"""
    from app.database import AppConfig

    row = db.get(AppConfig, CONFIG_KEY)
    cur = _merge(json.loads(row.value) if row and row.value else None)

    if "params" in patch:
        cur["params"].update(_validate_params(patch["params"]))
    if "flags" in patch:
        cur["flags"].update(_validate_flags(patch["flags"]))
    if "texts" in patch:
        for k, v in (patch["texts"] or {}).items():
            if k not in DEFAULT_TEXTS:
                raise ValueError(f"未知文案 {k}")
            if not isinstance(v, str) or len(v) > 500:
                raise ValueError(f"文案 {k} 必须是 500 字以内的字符串")
            cur["texts"][k] = v

    cur["revision"] = int(cur.get("revision", 0)) + 1
    cur["updated_at"] = _now_iso()
    cur["updated_by"] = int(updated_by or 0)

    text = json.dumps(cur, ensure_ascii=False)
    if row is None:
        db.add(AppConfig(key=CONFIG_KEY, value=text))
    else:
        row.value = text
    db.commit()

    with _lock:
        _cache["doc"] = cur
        _cache["ts"] = time.time()
    sync(cur)
    return cur


def reset(db, updated_by: int = 0) -> dict:
    return save(db, {"params": dict(DEFAULT_PARAMS),
                     "flags": json.loads(json.dumps(DEFAULT_FLAGS)),
                     "texts": dict(DEFAULT_TEXTS)}, updated_by=updated_by)


# ---- 客户端视图 ----

def _stable_bucket(user_id: int, name: str) -> int:
    """0-99 稳定分桶：同一用户每次落到同一桶"""
    h = 0
    for ch in f"{user_id}:{name}":
        h = (h * 131 + ord(ch)) & 0x7FFFFFFF
    return h % 100


def resolve_flag(cfg: dict, user_id: int | None, version: int | None) -> bool:
    if not cfg or not cfg.get("on"):
        return False
    if version is not None:
        if version < int(cfg.get("min_version", 0)):
            return False
        if version > int(cfg.get("max_version", 9999)):
            return False
    users = cfg.get("users") or []
    if user_id is not None and user_id in users:
        return True
    percent = int(cfg.get("percent", 100))
    if percent >= 100:
        return True
    if percent <= 0:
        return False
    if user_id is None:
        return False
    return _stable_bucket(int(user_id), cfg.get("note") or "x") < percent


def public_view(user_id: int | None = None, version: int | None = None) -> dict:
    d = doc()
    flags = {name: resolve_flag(cfg, user_id, version) for name, cfg in d["flags"].items()}
    return {
        "revision": d.get("revision", 0),
        "updated_at": d.get("updated_at", ""),
        "params": d["params"],
        "flags": flags,
        "flag_notes": {name: cfg.get("note", "") for name, cfg in d["flags"].items()},
        "texts": d["texts"],
    }


def admin_view() -> dict:
    d = doc()
    return {
        "doc": d,
        "defaults": {"params": DEFAULT_PARAMS, "flags": DEFAULT_FLAGS, "texts": DEFAULT_TEXTS},
        "param_labels": PARAM_LABELS,
    }
