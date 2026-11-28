# -*- coding: utf-8 -*-
"""远程配置接口：客户端拉取 + 后台编辑（见 docs/REMOTE_CONFIG.md）"""
from typing import Any, Optional

from fastapi import APIRouter, Depends, HTTPException, Request
from pydantic import BaseModel
from sqlalchemy.orm import Session

from demu_auth.security import decode_token

from app import remote_config
from app.deps import get_db, get_current_user

router = APIRouter(tags=["config"])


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
