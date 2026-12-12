# -*- coding: utf-8 -*-
"""官方交流群入群口令。

- 用户侧：GET /api/group/join 登录后返回群号与自己的专属口令（首次惰性生成）。
- 机器人侧：GET /api/group/resolve?code=xxxx 用共享令牌按口令反查用户，审批入群时核对身份。
"""
import secrets

from fastapi import APIRouter, Depends, Header, HTTPException, Request
from sqlalchemy.orm import Session

from app import config
from app.database import GroupInvite
from app.deps import CurrentUser, get_current_user, get_db
from app.routers.user_meta import load_user_meta

router = APIRouter(prefix="/api/group", tags=["group"])

# 去歧义字符集：去掉 O/I/0/1，避免审批时看错；纯字母+数字，无符号
_CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
_CODE_LEN = 6


def _generate_code(db: Session) -> str:
    """生成一个全局唯一的 6 位纯字母数字口令。"""
    for _ in range(20):
        code = "".join(secrets.choice(_CODE_ALPHABET) for _ in range(_CODE_LEN))
        exists = db.query(GroupInvite.id).filter(GroupInvite.join_code == code).first()
        if not exists:
            return code
    raise HTTPException(status_code=500, detail="口令生成失败，请稍后重试")


def _resolve_bot_token(request: Request) -> None:
    token = request.headers.get("X-Group-Token", "").strip()
    if not config.GROUP_BOT_TOKEN or token != config.GROUP_BOT_TOKEN:
        raise HTTPException(status_code=403, detail="无权限")


@router.get("/join")
def join_group(
    user: CurrentUser = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    invite = db.query(GroupInvite).filter(GroupInvite.user_id == user.id).first()
    if invite is None:
        invite = GroupInvite(user_id=user.id, join_code=_generate_code(db))
        db.add(invite)
        db.commit()
        db.refresh(invite)
    group_url = config.GROUP_JOIN_URL or (
        f"https://qm.qq.com/cgi-bin/qm/qr?group_code={config.GROUP_CHAT_NO}"
    )
    return {
        "group_no": config.GROUP_CHAT_NO,
        "join_code": invite.join_code,
        "group_url": group_url,
        "notice": "加群时在验证问题里填写你的专属口令，管理员/机器人核对通过后邀请入群。",
    }


@router.get("/resolve")
def resolve_invite(
    code: str,
    request: Request,
    db: Session = Depends(get_db),
):
    _resolve_bot_token(request)
    code = (code or "").strip().upper()
    invite = db.query(GroupInvite).filter(GroupInvite.join_code == code).first()
    if invite is None:
        raise HTTPException(status_code=404, detail="口令不存在")
    meta = load_user_meta(db, [invite.user_id]).get(invite.user_id, {})
    return {
        "user_id": invite.user_id,
        "email": meta.get("email") or "",
        "username": meta.get("username") or "",
        "nickname": meta.get("nickname") or "",
        "join_code": invite.join_code,
        "used_at": invite.used_at.isoformat() if invite.used_at else None,
    }
