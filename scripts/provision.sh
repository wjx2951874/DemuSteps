#!/bin/bash
# DemuSteps 一键搬家：把整套服务在【任意一台全新 Linux 服务器】上从零拉起来
# 目的：VPS 随时会挂，挂了不用手忙脚乱——找台新机器，跑这一条，10 分钟回到出事前 15 分钟的状态
#
# 用法（在全新 Ubuntu 22.04/24.04 或 Debian 12 上，root 执行）：
#   export REPO_PAT=ghp_xxx            # GitHub PAT（读私有库 DemuSteps / demu-steps-backup）
#   export BACKUP_PASS='xxxx'          # 备份 AES 密码（见仓库 docs/BACKUP-RECOVERY.md）
#   bash provision.sh
#   可选：export DOMAIN=step.handemu.com  export SKIP_BACKUP=1（不从备份还原，空库起）
#
# 做完以后要手动做的一件事：把域名 A 记录指向新机器的公网 IP（DNS 在 Cloudflare）。
set -euo pipefail

DOMAIN="${DOMAIN:-step.handemu.com}"
APP_DIR="${APP_DIR:-/root/demusteps}"
REPO="${REPO:-wjx2951874/DemuSteps}"
BACKUP_REPO="${BACKUP_REPO:-wjx2951874/demu-steps-backup}"
: "${REPO_PAT:?请先 export REPO_PAT=你的 GitHub PAT}"

log() { echo -e "\033[1;36m[provision]\033[0m $*"; }

# 1. 基础依赖
log "安装 docker / git / openssl / curl"
if command -v apt-get >/dev/null; then
  apt-get update -qq
  apt-get install -y -qq ca-certificates curl git openssl sqlite3 >/dev/null
  command -v docker >/dev/null || curl -fsSL https://get.docker.com | sh
else
  echo "只支持 Debian/Ubuntu 系；其他系统请手动装 docker 后从第 2 步继续" >&2; exit 1
fi
systemctl enable --now docker >/dev/null 2>&1 || true

# 2. 拉主仓库
log "拉取代码到 $APP_DIR"
if [ -d "$APP_DIR/.git" ]; then
  git -C "$APP_DIR" remote set-url origin "https://$REPO_PAT@github.com/$REPO.git"
  git -C "$APP_DIR" fetch -q origin main && git -C "$APP_DIR" reset -q --hard origin/main
else
  mkdir -p "$(dirname "$APP_DIR")"
  git clone -q "https://$REPO_PAT@github.com/$REPO.git" "$APP_DIR"
fi
mkdir -p "$APP_DIR/data"

# 3. 从备份还原最新一份（数据库 + .env）
if [ "${SKIP_BACKUP:-0}" != "1" ]; then
  : "${BACKUP_PASS:?请先 export BACKUP_PASS=备份AES密码}"
  log "从 $BACKUP_REPO 取最新一份备份"
  LATEST=$(curl -s -H "Authorization: Bearer $REPO_PAT" \
    "https://api.github.com/repos/$BACKUP_REPO/contents/?per_page=100" \
    | python3 -c "
import sys,json
fs=[f for f in json.load(sys.stdin) if f['name'].startswith('demu-backup-') and f['name'].endswith('.tar.gz.enc') and 'daily' not in f['name']]
fs.sort(key=lambda f: f['name'])
print(fs[-1]['name'] if fs else '')")
  [ -n "$LATEST" ] || { echo "备份库里找不到 demu-backup-*.enc" >&2; exit 1; }
  log "最新备份：$LATEST"
  curl -sL -H "Authorization: Bearer $REPO_PAT" -o /tmp/bk.json \
    "https://api.github.com/repos/$BACKUP_REPO/contents/$LATEST"
  python3 -c "
import json,base64
d=json.load(open('/tmp/bk.json')); open('/tmp/bk.enc','wb').write(base64.b64decode(d['content']))"
  openssl enc -d -aes-256-cbc -pbkdf2 -pass "pass:$BACKUP_PASS" -in /tmp/bk.enc -out /tmp/bk.tar.gz
  rm -rf /tmp/bkout && mkdir -p /tmp/bkout && tar xzf /tmp/bk.tar.gz -C /tmp/bkout
  sqlite3 /tmp/bkout/demu.db 'pragma integrity_check' | grep -q ok || { echo "备份数据库损坏" >&2; exit 1; }
  cp /tmp/bkout/demu.db "$APP_DIR/data/demu.db"
  cp /tmp/bkout/.env "$APP_DIR/.env"
  chmod 600 "$APP_DIR/.env"
  log "已还原：data/demu.db（$(sqlite3 /tmp/bkout/demu.db 'select count(*) from step_logs') 条步数记录）+ .env"
else
  log "跳过还原，从空库起"
  [ -f "$APP_DIR/.env" ] || cp "$APP_DIR/.env.example" "$APP_DIR/.env"
  log "⚠️  记得改 $APP_DIR/.env 里的 DEMU_JWT_SECRET / DEMU_ZEPP_ENC_KEY（换密钥=老用户令牌全失效）"
fi

# 4. 起容器
log "构建并启动 backend + caddy"
cd "$APP_DIR"
docker compose up -d --build

# 5. 自检
log "等待健康检查"
for i in $(seq 1 40); do
  if curl -fsS -m 3 "http://127.0.0.1:3210/api/health" >/dev/null 2>&1; then break; fi
  sleep 3
done
curl -fsS "http://127.0.0.1:3210/api/health" && echo

cat <<EOF

────────────────────────────────────────
✅ 服务已在本机跑起来（backend 监听 3210，caddy 占 80/443）

还需要你做 3 件事：
1) Cloudflare 里把 $DOMAIN 的 A 记录改成这台机器的公网 IP（开橙云/灰云都行，灰云更快）
2) 等 1~2 分钟 Caddy 自动签证书，然后验证：curl -I https://$DOMAIN/api/health
3) 想继续自动备份，恢复定时任务：
   - 放密码：echo '$BACKUP_PASS' > /root/.backup_pass && chmod 600 /root/.backup_pass
   - 放 D1 token：见 docs/BACKUP-RECOVERY.md 里的 token，写入 /root/.cf_d1_token
   - 初始化备份库：在 $APP_DIR/backup 里 git init 并 add remote（或跑 scripts/restore.sh 的说明）
   - crontab 加回两条 */15 * * * * 任务（见 docs/DEPLOY.md）

不用管的东西：网页、手册、安装单、状态公告已经在 Cloudflare 上，不在这台机器，也不用还原。
────────────────────────────────────────
EOF
