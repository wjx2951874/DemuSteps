"""把积分流水里「给用户看的备注（ref）」统一成新口径。

背景：ref 早期版本直接拼内部 id（`账号 2 当日第 1 次请求`、`管理员调整（#5）`），
在 App「积分记录」里等于什么都没说。新口径：

    小太阳（138****5678）· 当日第 1 次      # 日费/阶梯扣费，能看出是哪个号、第几次
    管理员 小太阳                          # 管理员手动调整，不再暴露内部编号
    爱发电赞助 · <单号>                    # 老订单/爱发电到账
    爱发电汇率补差 · <单号>
    老订单补发 · <单号>
    兑换码 · <码>

不动的部分：
- `DemuPay <单号>` / `DemuPay-revoke <单号>` —— 这是**入账幂等键**，
  demupay.py 用它查重，改了就可能在回调重投时重复加分。App 侧负责把它显示成「支付宝赞助 · 单号」。

用法（容器内）：
    python /app/backend/scripts/normalize_point_refs.py --dry-run
    python /app/backend/scripts/normalize_point_refs.py
"""
from __future__ import annotations

import argparse
import re
import shutil
import sqlite3
import sys
from datetime import datetime
from pathlib import Path

DB = Path("/app/data/demu.db")

# 脚本是 `python scripts/xxx.py` 跑的，sys.path[0] 是 scripts/，得手动加回包根目录
if "/app/backend" not in sys.path:
    sys.path.insert(0, "/app/backend")

RE_DAILY = re.compile(r"^账号\s*(\d+)\s*当日第\s*(\d+)\s*次请求$")
RE_ADMIN = re.compile(r"^管理员调整（#(\d+)）$")
RE_AFDIAN = re.compile(r"^爱发电订单\s*(\d+)\s*(自动到账|汇率修正补差)?$")
RE_LEGACY = re.compile(r"^订单\s*(\d+)\s*核销$")
RE_REDEEM = re.compile(r"^兑换码\s*([A-Z0-9]+)$")


def mask_account(raw: str) -> str:
    v = (raw or "").strip()
    if not v:
        return ""
    if "@" in v:
        name, _, domain = v.partition("@")
        return f"{name[:1]}***@{domain}"
    if len(v) >= 7:
        return f"{v[:3]}****{v[-4:]}"
    return v[:2] + "***"


def decrypt(raw: str) -> str:
    try:
        from app.security import decrypt_zepp_secret

        return decrypt_zepp_secret(raw) or ""
    except Exception:
        return ""


def account_label(acct) -> str:
    note, masked = (acct["note"] or "").strip(), mask_account(decrypt(acct["zepp_user"]))
    if note and masked:
        return f"{note}（{masked}）"
    return note or masked or f"账号 {acct['id']}"


def user_label(db: sqlite3.Connection, uid: int) -> str:
    cols = {r[1] for r in db.execute("PRAGMA table_info(users)")}
    picks = [c for c in ("nickname", "username", "email") if c in cols]
    if not picks:
        return ""
    row = db.execute(f"SELECT {', '.join(picks)} FROM users WHERE id=?", (uid,)).fetchone()
    if not row:
        return ""
    for v in row:
        if v:
            return str(v)
    return ""


def convert(db: sqlite3.Connection, ref: str, reason: str) -> str:
    m = RE_DAILY.match(ref)
    if m:
        acct = db.execute(
            "SELECT id, note, zepp_user FROM zepp_accounts WHERE id=?", (int(m.group(1)),)
        ).fetchone()
        label = account_label(acct) if acct else f"账号 {m.group(1)}"
        return f"{label} · 当日第 {m.group(2)} 次"

    m = RE_ADMIN.match(ref)
    if m:
        name = user_label(db, int(m.group(1)))
        return f"管理员 {name}" if name else "管理员手动调整"

    m = RE_AFDIAN.match(ref)
    if m:
        tag = "爱发电汇率补差" if m.group(2) == "汇率修正补差" else "爱发电赞助"
        return f"{tag} · {m.group(1)}"

    m = RE_LEGACY.match(ref)
    if m:
        return f"老订单补发 · {m.group(1)}"

    m = RE_REDEEM.match(ref)
    if m:
        return f"兑换码 · {m.group(1)}"

    return ref


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()

    if not DB.exists():
        raise SystemExit(f"没找到数据库 {DB}")

    if not args.dry_run:
        backup = DB.with_suffix(f".db.bak-{datetime.now():%Y%m%d%H%M%S}")
        shutil.copy2(DB, backup)
        print(f"已备份 {backup}")

    db = sqlite3.connect(DB)
    db.row_factory = sqlite3.Row
    rows = db.execute("SELECT id, reason, ref FROM point_logs ORDER BY id").fetchall()
    changed = 0
    for lid, reason, ref in rows:
        new = convert(db, ref or "", reason)
        if new != ref:
            changed += 1
            print(f"#{lid} [{reason}] {ref}  ->  {new}")
            if not args.dry_run:
                db.execute("UPDATE point_logs SET ref=? WHERE id=?", (new, lid))
    if not args.dry_run:
        db.commit()
    db.close()
    print(f"\n{'待改' if args.dry_run else '已改'} {changed} 条 / 共 {len(rows)} 条")


if __name__ == "__main__":
    main()