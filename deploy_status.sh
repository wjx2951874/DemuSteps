#!/bin/sh
# DemuSteps 状态/公告 一键更新（在 VPS 上跑，改完立即生效，不用重建、不碰 GitHub）
# 用法: sh status.sh                      # 只看当前
#       sh status.sh 0.7.0 "国庆照常"      # 改版本 + 公告（updated_at 自动设为今天）
#       sh status.sh "" "" down           # 只把服务标成维护中（第3个参数: ok/degraded/down）
python3 - "$@" <<'PY'
import json, sys, datetime, pathlib
f = pathlib.Path('/root/demusteps/data/shortcut_status.json')
cur = {"service":"ok","version":"","notice":"","update_url":"","updated_at":""}
if f.exists():
    try: cur.update(json.loads(f.read_text(encoding='utf-8')))
    except Exception: pass
args = sys.argv[1:]
if not args:
    print(json.dumps(cur, ensure_ascii=False, indent=2)); sys.exit()
if len(args) >= 1 and args[0]: cur['version'] = args[0]
if len(args) >= 2: cur['notice'] = args[1]
if len(args) >= 3 and args[2]: cur['service'] = args[2]
cur['updated_at'] = datetime.date.today().isoformat()
f.parent.mkdir(parents=True, exist_ok=True)
f.write_text(json.dumps(cur, ensure_ascii=False, indent=2), encoding='utf-8')
print("已写入："); print(json.dumps(cur, ensure_ascii=False, indent=2))
PY
