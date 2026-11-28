# -*- coding: utf-8 -*-
"""Demu 刷步 - Cloudflare D1 只读/管理查询（账号数据源）

账号数据的唯一真相在 Cloudflare D1（库 demu-auth-db），后端本地 SQLite 的
users 表只是历史结构。管理后台若要展示真实用户、改角色、禁用账号，必须直连 D1，
否则会出现「入口看得到、列表空空、全部 403」的假面板。

凭据来自环境变量（服务器 .env）：
  CF_API_TOKEN        Cloudflare API Token（需 D1 Edit 权限）
  CF_ACCOUNT_ID       Cloudflare 账号 ID
  CF_D1_DATABASE_ID   D1 数据库 ID
"""
import os

import requests

CF_API_TOKEN = os.getenv("CF_API_TOKEN", "").strip()
CF_ACCOUNT_ID = os.getenv("CF_ACCOUNT_ID", "").strip()
CF_D1_DATABASE_ID = os.getenv("CF_D1_DATABASE_ID", "").strip()

_TIMEOUT = 8


def enabled() -> bool:
    return bool(CF_API_TOKEN and CF_ACCOUNT_ID and CF_D1_DATABASE_ID)


def query(sql: str, params: list | None = None) -> list[dict]:
    """执行一条 SQL，返回行列表（失败抛异常，由调用方降级处理）"""
    if not enabled():
        raise RuntimeError("D1 未配置")
    url = (
        f"https://api.cloudflare.com/client/v4/accounts/{CF_ACCOUNT_ID}"
        f"/d1/database/{CF_D1_DATABASE_ID}/query"
    )
    body: dict = {"sql": sql}
    if params:
        body["params"] = params
    resp = requests.post(
        url,
        headers={
            "Authorization": f"Bearer {CF_API_TOKEN}",
            "Content-Type": "application/json",
        },
        json=body,
        timeout=_TIMEOUT,
    )
    data = resp.json()
    if not data.get("success"):
        raise RuntimeError(f"D1 查询失败: {data.get('errors')}")
    result = data.get("result") or []
    if not result:
        return []
    return result[0].get("results") or []


def scalar(sql: str, params: list | None = None, default=0):
    rows = query(sql, params)
    if not rows:
        return default
    return list(rows[0].values())[0]


def users_page(q: str = "", status: str = "", page: int = 1, page_size: int = 20) -> tuple[list[dict], int]:
    """用户分页（邮箱/昵称/用户名模糊搜索）"""
    where = []
    params: list = []
    if q:
        like = f"%{q.strip()}%"
        where.append("(email LIKE ? OR nickname LIKE ? OR username LIKE ?)")
        params += [like, like, like]
    if status:
        where.append("status = ?")
        params.append(status)
    where_sql = (" WHERE " + " AND ".join(where)) if where else ""
    total = scalar(f"SELECT COUNT(*) FROM users{where_sql}", params, 0)
    offset = max(0, (page - 1) * page_size)
    rows = query(
        "SELECT id, email, username, nickname, is_admin, role, status, email_verified, created_at, "
        "(avatar IS NOT NULL AND avatar != '') AS has_avatar "
        f"FROM users{where_sql} ORDER BY id DESC LIMIT ? OFFSET ?",
        params + [page_size, offset],
    )
    return rows, int(total or 0)
