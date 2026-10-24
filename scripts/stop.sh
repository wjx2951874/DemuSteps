#!/usr/bin/env bash
# DemuSteps 停止：后端 + 隧道
for pid in $(pgrep -f "backend/.venv/bin/python run.py"); do kill "$pid" 2>/dev/null && echo "后端已停止 (pid $pid)"; done
for pid in $(pgrep -f "cloudflared tunnel run"); do kill "$pid" 2>/dev/null && echo "隧道已停止 (pid $pid)"; done
echo "全部停止"
