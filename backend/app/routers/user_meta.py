# -*- coding: utf-8 -*-
"""管理后台通用：批量取账户展示信息、按邮箱/用户名/昵称搜索用户 id。

账号真相在 Cloudflare D1（Demu 账户服务），本地 SQLite 只有镜像，
username 仅 D1 有；缺项时回源 D1 补齐。
"""
from sqlalchemy import or_
from sqlalchemy.orm import Session

from app import d1
from demu_auth.models import User


def load_user_meta(db: Session, uids) -> dict[int, dict]:
    """返回 {uid: {"email":..., "username":..., "nickname":...}}。"""
    meta: dict[int, dict] = {}
    ids = list({u for u in uids if u is not None})
    if not ids:
        return meta
    for uid, email, nickname in db.query(User.id, User.email, User.nickname).filter(
        User.id.in_(ids)
    ).all():
        meta[uid] = {"email": email or "", "username": None, "nickname": nickname}
    if d1.enabled():
        try:
            placeholders = ",".join("?" * len(ids))
            rows = d1.query(
                f"SELECT id, email, username, nickname FROM users WHERE id IN ({placeholders})",
                ids,
            )
            for r in rows:
                uid = int(r["id"])
                cur = meta.setdefault(uid, {"email": "", "username": None, "nickname": None})
                cur["email"] = r.get("email") or cur["email"]
                cur["username"] = r.get("username")
                cur["nickname"] = r.get("nickname") or cur["nickname"]
        except Exception:
            pass
    return meta


def search_user_ids(db: Session, q: str) -> list[int] | None:
    """按邮箱/用户名/昵称模糊匹配；空串返回 None（不过滤）。"""
    if not q or not q.strip():
        return None
    kw = f"%{q.strip()}%"
    ids: set[int] = set()
    for (uid,) in db.query(User.id).filter(
        or_(User.email.like(kw), User.nickname.like(kw))
    ).all():
        ids.add(uid)
    if d1.enabled():
        try:
            rows = d1.query(
                "SELECT id FROM users WHERE email LIKE ? OR username LIKE ? OR nickname LIKE ?",
                [kw, kw, kw],
            )
            for r in rows:
                ids.add(int(r["id"]))
        except Exception:
            pass
    return list(ids)
