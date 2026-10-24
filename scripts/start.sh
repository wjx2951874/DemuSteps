#!/usr/bin/env bash
# DemuSteps 一键启动：后端 + cloudflared 隧道
set -e
cd "$(dirname "$0")/.."

# 载入 .env（不进 shell 的密钥从这取）
set -a; [ -f .env ] && . ./.env; set +a

# 1. 后端
if curl -s -o /dev/null --max-time 2 http://127.0.0.1:3210/api/health; then
  echo "后端已在运行，跳过"
else
  (cd backend && nohup .venv/bin/python run.py > /tmp/demu_backend.log 2>&1 &)
  sleep 4
  echo "后端已启动: $(curl -s http://127.0.0.1:3210/api/health)"
fi

# 2. cloudflared 隧道
if pgrep -f "cloudflared tunnel run" > /dev/null; then
  echo "隧道已在运行，跳过"
else
  nohup cloudflared tunnel run --token "$CLOUDFLARE_TUNNEL_TOKEN" > /tmp/cloudflared.log 2>&1 &
  sleep 6
  echo "隧道已启动"
fi

echo "公网地址: https://step.handemu.com"
