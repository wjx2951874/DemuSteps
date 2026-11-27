#!/bin/bash
# DemuSteps 自动备份脚本（在服务器上由 cron 每 15 分钟执行）
# 职责：在线安全导出 data/demu.db + .env → AES-256 加密 → push 到私有备份仓库
#       （wjx2951874/demu-steps-backup，跨环境持久，小鸡跑路也不丢数据）
# 依赖：
#   - 容器 demu-steps 运行中（在线 SQLite backup，避免直接拷文件损坏）
#   - /root/.backup_pass 存在（AES 加密密码，0600 权限；丢了=备份不可恢复，务必单独保管）
#   - /root/demusteps/backup/ 已初始化为 git 仓库，remote origin 指向备份仓库
set -e

# 防重入：与 backup_d1.sh 共用同一把锁（两者都往同一个 git 仓库 push，必须串行）
exec 9>/tmp/demusteps_backup.lock
if ! flock -w 180 9; then
    echo "BACKUP_SKIP $(date +%Y%m%d-%H%M) 已有备份进程持锁超过 180s，本次跳过"
    exit 0
fi

APP=/root/demusteps
BACKUP_DIR=$APP/backup
STAMP=$(date +%Y%m%d-%H%M)
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

mkdir -p "$BACKUP_DIR"

# 1. 在线安全导出 SQLite（Python backup API，容错回退 docker cp）
if timeout 120 docker exec demu-steps python -c 'import sqlite3; s=sqlite3.connect("/app/data/demu.db"); d=sqlite3.connect("/tmp/demu_backup_live.db"); s.backup(d); d.close(); s.close()' 2>/dev/null; then
    timeout 60 docker cp demu-steps:/tmp/demu_backup_live.db "$TMP/demu.db" >/dev/null 2>&1
else
    # 兜底：WAL 模式下直接拷主库会丢最近的写入，必须连 -wal 一起拷再 checkpoint
    echo "BACKUP_WARN 在线导出失败，改用 WAL 感知冷拷贝"
    cp "$APP/data/demu.db" "$TMP/demu.db"
    [ -f "$APP/data/demu.db-wal" ] && cp "$APP/data/demu.db-wal" "$TMP/demu.db-wal"
    python3 -c "import sqlite3,sys; c=sqlite3.connect(sys.argv[1]); c.execute('PRAGMA wal_checkpoint(TRUNCATE)'); c.close()" "$TMP/demu.db"
fi

# 2. 连同 .env 一起打包
cp "$APP/.env" "$TMP/.env"
tar czf "$TMP/demu-backup.tar.gz" -C "$TMP" demu.db .env

# 3. AES-256-CBC 加密（密码文件只读；文件名带时间戳，保留最近 30 份）
openssl enc -aes-256-cbc -pbkdf2 -salt -pass file:/root/.backup_pass \
    -in "$TMP/demu-backup.tar.gz" -out "$BACKUP_DIR/demu-backup-$STAMP.tar.gz.enc"

# 4. 保留最近 30 份：删除过期文件后再 commit+push，本地与 GitHub 远端同步清理（否则远端无限膨胀）
# 4a. 每日归档：每天留一份，保留 14 天（15 分钟粒度的 30 份只覆盖 7.5 小时，误删隔天才发现就没历史了）
DAILY="$BACKUP_DIR/demu-backup-daily-$(date +%Y%m%d).enc"
[ -f "$DAILY" ] || cp "$BACKUP_DIR/demu-backup-$STAMP.tar.gz.enc" "$DAILY"
ls -1t "$BACKUP_DIR"/demu-backup-daily-*.enc 2>/dev/null | tail -n +15 | xargs -r rm -f

# 4b. 高频份数轮转
ls -1t "$BACKUP_DIR"/demu-backup-[0-9]*.enc 2>/dev/null | grep -v daily | tail -n +31 | xargs -r rm -f

cd "$BACKUP_DIR"
git add -A
git -c user.name=handemu -c user.email=wjx2951874@users.noreply.github.com \
    commit -m "backup $STAMP" --allow-empty -q || true
git push -q origin HEAD:main

echo "BACKUP_OK $STAMP $(stat -c%s demu-backup-$STAMP.tar.gz.enc)B"
