#!/usr/bin/env bash
# DemuPay 一键部署：在服务器上执行 ./deploy/deploy.sh
set -euo pipefail
cd "$(dirname "$0")/.."

DOMAIN="pay.handemu.com"
log() { printf '\033[1;34m[deploy]\033[0m %s\n' "$*"; }
die() { printf '\033[1;31m[错误]\033[0m %s\n' "$*"; exit 1; }

# 1. Docker
if ! command -v docker >/dev/null 2>&1; then
  log "未检测到 Docker，正在安装官方版本…"
  curl -fsSL https://get.docker.com | sh
fi
docker compose version >/dev/null 2>&1 || die "需要 docker compose v2（apt install docker-compose-plugin）"
systemctl enable --now docker >/dev/null 2>&1 || true

# 2. 配置文件
if [ ! -f .env ]; then
  cp .env.production.example .env
  die "已生成 .env，请填好支付宝密钥、后台密码、加密密钥后重新运行"
fi
grep -qE '^ALIPAY_APP_ID=$' .env && die ".env 里 ALIPAY_APP_ID 还是空的"
grep -qE '^ALIPAY_PRIVATE_KEY=$' .env && die ".env 里 ALIPAY_PRIVATE_KEY 还是空的"
grep -qE '^ALIPAY_PUBLIC_KEY=$' .env && die ".env 里 ALIPAY_PUBLIC_KEY 还是空的"
grep -qE '^DEMUPAY_ENC_KEY=$' .env && die ".env 里 DEMUPAY_ENC_KEY 还是空的（openssl rand -hex 16 生成）"
grep -qE '^DEMUPAY_ADMIN_PASS=$' .env && die ".env 里 DEMUPAY_ADMIN_PASS 还是空的"

# 3. 数据目录
mkdir -p data backups

# 4. 构建启动
log "构建并启动（首次需要几分钟编译）…"
docker compose -f docker-compose.prod.yml up -d --build

# 5. 等待健康
log "等待服务就绪…"
for i in $(seq 1 30); do
  if docker compose -f docker-compose.prod.yml exec -T demupay wget -qO- http://127.0.0.1:8080/api/health >/dev/null 2>&1; then
    break
  fi
  sleep 2
done

log "容器内健康检查："
docker compose -f docker-compose.prod.yml exec -T demupay wget -qO- http://127.0.0.1:8080/api/health || true
echo

log "状态："
docker compose -f docker-compose.prod.yml ps

cat <<EOF

✅ 部署完成

  买家页    https://${DOMAIN}
  后台      https://${DOMAIN}/admin.html
  回调地址  https://${DOMAIN}/api/notify/alipay

如果打不开，按顺序检查：
  1. 域名 A 记录是否已指向本机公网 IP（dig +short ${DOMAIN}）
  2. 阿里云安全组是否放行 TCP 80 和 443
  3. 证书签发日志：docker logs -f demupay-caddy

EOF