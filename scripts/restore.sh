#!/bin/bash
# DemuSteps 一次性恢复脚本（在【新服务器】上执行：小鸡跑路/换机后全量恢复）
# 职责：从私有备份仓库拉最新加密备份 → 解密 → 放回 data/demu.db + .env → 起服务
# 依赖：
#   - /root/.backup_pass 存在（与备份时相同的 AES 密码——密码丢失则备份无法解密）
#   - 已部署工程目录 /root/demusteps（docker-compose.yml / Dockerfile 等）
# 用法：bash scripts/restore.sh
set -e

APP=/root/demusteps
BACKUP_DIR=$APP/backup
RESTORE_TMP=$(mktemp -d)
trap 'rm -rf "$RESTORE_TMP"' EXIT

mkdir -p "$BACKUP_DIR"
cd "$BACKUP_DIR"

# 1. 拉取备份仓库最新提交（首次则 clone；已存在则 pull）
if [ ! -d .git ]; then
    git init -q
    git remote add origin https://github.com/wjx2951874/demu-steps-backup.git
fi
git fetch -q origin main 2>/dev/null || { echo "FETCH_FAIL: 无法访问备份仓库（网络或凭据）"; exit 1; }
git reset -q --hard origin/main

# 2. 取最新一份加密备份
LATEST=$(ls -1t demu-backup-*.tar.gz.enc 2>/dev/null | head -1)
[ -n "$LATEST" ] || { echo "NO_BACKUP: 备份仓库里没有加密备份文件"; exit 1; }
echo "RESTORE_FROM $LATEST"

# 3. 解密
openssl enc -d -aes-256-cbc -pbkdf2 -salt -pass file:/root/.backup_pass \
    -in "$LATEST" -out "$RESTORE_TMP/demu-backup.tar.gz"

# 4. 放回数据与配置
mkdir -p "$RESTORE_TMP/x" "$APP/data"
tar xzf "$RESTORE_TMP/demu-backup.tar.gz" -C "$RESTORE_TMP/x"
cp "$RESTORE_TMP/x/demu.db" "$APP/data/demu.db"
cp "$RESTORE_TMP/x/.env" "$APP/.env"

# 5. 起服务
cd "$APP"
docker compose up -d --build

# 6. 验证
sleep 3
if curl -fsS http://localhost:3210/api/health >/dev/null 2>&1; then
    echo "RESTORE_OK 数据已恢复，服务已启动"
else
    echo "RESTORE_WARN 数据已放回，但服务健康检查未通过，请查看 docker compose logs"
fi
