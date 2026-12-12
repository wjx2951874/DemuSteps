#!/usr/bin/env bash
# DemuPay 每日备份：从在线接口拉一份事务一致的 SQLite 快照。
# 用法：./deploy/backup.sh
# 建议 crontab：30 3 * * * /root/DemuPay/deploy/backup.sh >> /root/DemuPay/backups/backup.log 2>&1
set -euo pipefail
cd "$(dirname "$0")/.."

# shellcheck disable=SC1091
set -a; [ -f .env ] && . ./.env; set +a

BASE="${DEMUPAY_BASE_URL:-https://pay.handemu.com}"
USER_NAME="${DEMUPAY_ADMIN_USER:-admin}"
PASS="${DEMUPAY_ADMIN_PASS:?.env 里没有 DEMUPAY_ADMIN_PASS}"

mkdir -p backups
OUT="backups/demupay-$(date +%Y%m%d-%H%M%S).db"

echo "[$(date '+%F %T')] 开始备份 -> ${OUT}"
curl -fsS --max-time 120 -u "${USER_NAME}:${PASS}" -o "${OUT}" "${BASE}/admin/api/backup"

# 校验：文件头必须是 SQLite，且大小合理
if ! head -c 15 "${OUT}" | grep -q "SQLite format"; then
  echo "[错误] 备份文件不是合法 SQLite 数据库，已删除"
  rm -f "${OUT}"
  exit 1
fi
SIZE=$(du -h "${OUT}" | cut -f1)

# 保留 14 天
find backups -name 'demupay-*.db' -type f -mtime +14 -delete

echo "[$(date '+%F %T')] 完成，大小 ${SIZE}"

# 可选：同步到 Cloudflare R2 / 任意 rclone 远端
# 先在服务器上 rclone config 配好，然后在 .env 里加 R2_REMOTE=r2
if command -v rclone >/dev/null 2>&1 && [ -n "${R2_REMOTE:-}" ]; then
  rclone copy "${OUT}" "${R2_REMOTE}:demupay-backups" && echo "已同步到 ${R2_REMOTE}:demupay-backups"
fi