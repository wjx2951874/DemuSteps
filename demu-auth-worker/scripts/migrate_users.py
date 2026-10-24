#!/usr/bin/env python3
"""demu.db users 表 → D1 导入 SQL 生成（password_hash 格式通用，直接搬，无需重设密码）

用法:
    python3 scripts/migrate_users.py <demu.db 路径> > users_import.sql
    npx wrangler d1 execute demu-auth-db --remote --file users_import.sql

说明:
    - 输出仅含 INSERT 语句，不会打印任何密码哈希值。
    - created_at 由 SQLite 的 'YYYY-MM-DD HH:MM:SS' 转为 'YYYY-MM-DDTHH:MM:SS'（与接口 isoformat 一致）。
    - 导入后建议删除 users_import.sql（内含哈希，属敏感数据）。
"""
import sqlite3
import sys

src = sys.argv[1] if len(sys.argv) > 1 else "data/demu.db"
con = sqlite3.connect(src)
rows = con.execute(
    "SELECT id, email, password_hash, nickname, email_verified, is_admin, status, created_at FROM users"
).fetchall()
con.close()

if not rows:
    print("-- users 表为空，无需导入")
    sys.exit(0)


def esc(v):
    if v is None:
        return "NULL"
    return "'" + str(v).replace("'", "''") + "'"


for _id, email, pwd_hash, nickname, ev, admin, status, created in rows:
    created_out = esc(str(created).replace(" ", "T")) if created else "NULL"
    print(
        f"INSERT INTO users (email,username,password_hash,nickname,email_verified,is_admin,status,token_version,created_at) "
        f"VALUES ({esc(email)},NULL,{esc(pwd_hash)},{esc(nickname)},{1 if ev else 0},{1 if admin else 0},{esc(status)},1,{created_out});"
    )
