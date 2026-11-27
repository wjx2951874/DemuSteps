#!/bin/bash
# DemuAccount（CF D1）自动备份脚本（服务器 cron 每 15 分钟执行，与 backup.sh 并跑）
# 职责：D1 全量导出（users/verify_codes）→ AES-256 加密 → push 到同一私有备份仓库
#       （wjx2951874/demu-steps-backup，demu-account-*.enc，防 CF 侧数据丢失/误删）
# 依赖：
#   - /root/.cf_d1_token（Cloudflare API Token，仅需 D1 读写权限，0600）
#   - /root/.backup_pass（AES 加密密码，与刷步备份同一把）
#   - curl / openssl / python3（Debian 默认自带）
# 说明：走 CF 官方 export API（file 模式返回 R2 签名下载链接），无需 node/wrangler
set -e

# 防重入：与 backup.sh 共用同一把锁（同一个 git 仓库，push 不能并发）
exec 9>/tmp/demusteps_backup.lock
if ! flock -w 180 9; then
    echo "D1_BACKUP_SKIP $(date +%Y%m%d-%H%M) 已有备份进程持锁超过 180s，本次跳过"
    exit 0
fi

CF_ACCOUNT=f7ef343bb134c6856c799e81d43ca14d
CF_DB=facd34c4-a726-4a19-9e68-746469f150cf
TOKEN_FILE=/root/.cf_d1_token
BACKUP_DIR=/root/demusteps/backup
STAMP=$(date +%Y%m%d-%H%M)
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

mkdir -p "$BACKUP_DIR"

# 1. 请求 D1 导出（file 模式），取签名下载链接
URL=$(timeout 90 curl -s -X POST \
  "https://api.cloudflare.com/client/v4/accounts/$CF_ACCOUNT/d1/database/$CF_DB/export" \
  -H "Authorization: Bearer $(cat "$TOKEN_FILE")" \
  -H "Content-Type: application/json" \
  -d '{"output_format":"file"}' \
  | python3 -c "import sys,json; d=json.load(sys.stdin); assert d['success'], d.get('errors'); print(d['result']['signed_url'])")

# 2. 下载 SQL 全量导出
timeout 120 curl -s "$URL" -o "$TMP/demu-account.sql"

# 3. 打包加密（与刷步备份同一密码，便于统一保管）
tar czf "$TMP/demu-account.tar.gz" -C "$TMP" demu-account.sql
openssl enc -aes-256-cbc -pbkdf2 -salt -pass file:/root/.backup_pass \
  -in "$TMP/demu-account.tar.gz" -out "$BACKUP_DIR/demu-account-$STAMP.tar.gz.enc"

# 4. 保留最近 30 份（本地+远端同步清理），push
ls -1t "$BACKUP_DIR"/demu-account-*.enc 2>/dev/null | tail -n +31 | xargs -r rm -f
cd "$BACKUP_DIR"
git add -A
git -c user.name=handemu -c user.email=wjx2951874@users.noreply.github.com \
  commit -m "backup d1 $STAMP" --allow-empty -q || true
git push -q origin HEAD:main

echo "D1_BACKUP_OK $STAMP"
