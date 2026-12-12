"""回填历史积分流水的 account_id（日费/阶梯费/刷步退款）。

背景：point_logs 原先没有 account_id 字段，累计扣费靠 ref 前缀「账号 {id}」匹配，
但带备注名的流水 ref 是「备注（脱敏） · 当日第 N 次」，匹配不到，导致累计扣费统计
恒为 0、早已扣满 10 分的账号仍每天被扣日费。本次给 point_logs 加了 account_id，
这里把历史流水按账号备注/账号 id 反查回填，让累计扣费能按账号精确汇总。

只回填日费/阶梯费/刷步失败退款这类账号维度流水；订单退款（revoke）ref 是订单号，
匹配不上账号，保持 account_id 为空，不误回填。

用法（容器内）：
    python /app/backend/scripts/backfill_point_account.py --dry-run
    python /app/backend/scripts/backfill_point_account.py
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

if "/app/backend" not in sys.path:
    sys.path.insert(0, "/app/backend")

CHARGE_REASONS = ("daily", "overuse", "refund")
RE_ACCT_ID = re.compile(r"^账号\s*(\d+)")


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

    # 账号表：id -> note（备注名用于匹配 ref 前缀）
    accts = {r["id"]: (r["note"] or "").strip() for r in db.execute(
        "SELECT id, note FROM zepp_accounts"
    ).fetchall()}
    # note 非空的账号：备注名 -> id
    note_map = {note: aid for aid, note in accts.items() if note}

    rows = db.execute(
        "SELECT id, reason, ref, account_id FROM point_logs "
        "WHERE account_id IS NULL AND reason IN (?,?,?)",
        CHARGE_REASONS,
    ).fetchall()

    changed = 0
    skipped = 0
    for row in rows:
        ref = row["ref"] or ""
        aid = None

        # 1) ref 备注名匹配（新口径 ref：备注（脱敏） · ...）
        for note, nid in note_map.items():
            if note and note in ref:
                aid = nid
                break
        # 2) 老口径 ref：账号 {id} · ...
        if aid is None:
            m = RE_ACCT_ID.match(ref)
            if m and int(m.group(1)) in accts:
                aid = int(m.group(1))

        if aid is None:
            skipped += 1  # 订单退款等无法关联账号，保持空
            continue

        changed += 1
        print(f"#{row['id']} [{row['reason']}] {ref}  ->  account_id={aid}")
        if not args.dry_run:
            db.execute(
                "UPDATE point_logs SET account_id=? WHERE id=?", (aid, row["id"])
            )

    if not args.dry_run:
        db.commit()
    db.close()
    print(f"\n{'待回填' if args.dry_run else '已回填'} {changed} 条；跳过 {skipped} 条无法关联账号的流水")


if __name__ == "__main__":
    main()
