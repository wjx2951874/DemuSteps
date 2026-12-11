# -*- coding: utf-8 -*-
"""远程配置接口：客户端拉取 + 后台编辑（见 docs/REMOTE_CONFIG.md）"""
import json
from datetime import datetime, timezone
from typing import Any, Optional

from fastapi import APIRouter, Depends, HTTPException, Request
from pydantic import BaseModel
from sqlalchemy.orm import Session

from demu_auth.security import decode_token

from app import remote_config
from app.deps import get_db, get_current_user

router = APIRouter(tags=["config"])

# 当前服务端记录的最新安卓版本；后台可通过 texts.latest_app（JSON）覆盖，无需改代码发版
_DEFAULT_LATEST = {
    "version_code": 48,
    "version_name": "0.6.44-beta",
    "download_url": "",
    "release_note": "",
    "force": False,
}


def _latest_app() -> dict:
    """合并内置默认与后台下发的 latest_app JSON。解析失败回退默认，不拖垮版本检查。"""
    latest = dict(_DEFAULT_LATEST)
    raw = (remote_config.texts().get("latest_app") or "").strip()
    if raw:
        try:
            override = json.loads(raw)
            if isinstance(override, dict):
                for k in ("version_code", "version_name", "download_url", "release_note", "force"):
                    if k in override and override[k] is not None:
                        latest[k] = override[k]
        except (json.JSONDecodeError, ValueError, TypeError):
            pass
    try:
        latest["version_code"] = int(latest.get("version_code") or 0)
    except (TypeError, ValueError):
        latest["version_code"] = _DEFAULT_LATEST["version_code"]
    latest["force"] = bool(latest.get("force"))
    return latest


def _optional_user(request: Request) -> int | None:
    """没带 token 也能拿配置（登录页/注册页需要文案），带 token 则按用户分桶"""
    auth = request.headers.get("Authorization", "")
    if not auth.startswith("Bearer "):
        return None
    payload = decode_token(auth.removeprefix("Bearer ").strip())
    if not payload:
        return None
    try:
        uid = int(payload.get("sub", 0))
    except (TypeError, ValueError):
        return None
    return uid if uid > 0 else None


@router.get("/api/app/config")
def app_config(request: Request, ver: Optional[int] = None, db: Session = Depends(get_db)):
    """客户端远程配置：params（规则数值）/ flags（已按当前用户解析）/ texts（文案）"""
    uid = _optional_user(request)
    view = remote_config.public_view(user_id=uid, version=ver)
    # 顺手保证进程内常量是最新的（改完规则后即使缓存没到期也不影响本次返回）
    return view


@router.get("/api/app/latest")
def app_latest():
    """版本检查：返回服务端记录的最新安卓版本，客户端比对 version_code 判断是否提示更新。

    未登录也能拉（更新提示不依赖登录态）；下载地址/更新说明可在后台远程配置里改。
    """
    return {
        "latest": _latest_app(),
        "server_time": datetime.now(timezone.utc).isoformat(),
    }


class RemoteConfigIn(BaseModel):
    params: Optional[dict[str, Any]] = None
    flags: Optional[dict[str, Any]] = None
    texts: Optional[dict[str, str]] = None
    reset: bool = False


@router.get("/api/admin/remote-config")
def admin_remote_config(request: Request, db: Session = Depends(get_db)):
    from app.routers.admin import _require_admin

    _require_admin(request, db)
    return remote_config.admin_view()


@router.post("/api/admin/remote-config")
def admin_save_remote_config(body: RemoteConfigIn, request: Request, db: Session = Depends(get_db)):
    from app.routers.admin import _require_super

    admin = _require_super(request, db)
    try:
        if body.reset:
            doc = remote_config.reset(db, updated_by=admin.id)
        else:
            patch: dict[str, Any] = {}
            if body.params is not None:
                patch["params"] = body.params
            if body.flags is not None:
                patch["flags"] = body.flags
            if body.texts is not None:
                patch["texts"] = body.texts
            if not patch:
                raise HTTPException(status_code=400, detail="没有要保存的内容")
            doc = remote_config.save(db, patch, updated_by=admin.id)
    except ValueError as e:
        raise HTTPException(status_code=400, detail=str(e))
    return {"ok": True, "doc": doc}
