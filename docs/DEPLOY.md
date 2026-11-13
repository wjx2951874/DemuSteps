# DemuSteps 部署文档（Docker + Caddy 香港直连）

> 目标：**不依赖豆包工作环境**，后端常驻你自己的香港 VPS（Linux / 任何 24h 开机的 x86_64 设备），`step.handemu.com` 由该机器的 Docker 容器对外服务。豆包工作环境从此只做开发，可随时关闭。
> **2026-10-31 起弃用 Cloudflare 隧道**：香港直连 IP 延迟 30–80ms（CF 隧道绕行 150–250ms+），Caddy 自动 HTTPS（Let's Encrypt 免费证书自动续期）。

## 架构说明

- `account.handemu.com`（DemuAccount Worker）→ 纯 Cloudflare Workers 云端，无需本地 ✅
- `step.handemu.com`（刷步业务 FastAPI）→ Python + SQLite + mimotion 协议，跑在香港 VPS 的 Docker 上，**Caddy 容器**负责公网 443 → 容器内 3210 反代 + 自动 HTTPS ✅

## 服务器选择（免备案 ✅）

- **香港轻量**：阿里云香港轻量 2核1G 月付 24 元起（30M 带宽 / 40G 盘 / 不限流量，支付宝直付）；腾讯云香港 2核2G 类似价位。香港免备案、大陆直连延迟 30–80ms。
- 系统选 **Debian 12/13 或 Ubuntu 22.04+**（Docker 安装最顺）。
- 防火墙/安全组**放行 80、443**（Caddy 签发证书与对外服务需要）；SSH 端口可自定义（示例用 5460）。

## 前置

- 一台香港常开机器（x86_64 Linux），已装 **Docker + Docker Compose**（`docker compose version` 可验证）
- 整个工程拷到该机器（可用 `git clone` 私有仓库，或直接 `scp` 打包目录）
- 域名 `step.handemu.com` 的 **A 记录指向该机器公网 IP**（在域名 DNS 控制台改，生效后 Caddy 才能签发证书）

## 部署步骤（在这台香港机器上执行）

```bash
# 0. 首次安装 Docker（Debian/Ubuntu 一键脚本）
curl -fsSL https://get.docker.com | sh

# 1. 拉工程（私有仓库，需要 GitHub 凭据；或 scp 打包上传）
git clone https://github.com/wjx2951874/DemuSteps.git
cd DemuSteps

# 2. 放好 .env（从旧环境整体复制，含全部键；关键三个值必须一致）
#   - DEMU_JWT_SECRET：必须与 DemuAccount Worker 线上 secrets 同值（JWT 互信硬前提）
#   - DEMU_ZEPP_ENC_KEY：Zepp Life 凭据加密 key，与旧环境相同才能解密库内账号
#   - DEMU_KEYSTORE_PASSWORD：APK 签名密码（仅构建 APK 用，部署机可留默认占位）
#   首次全新部署则 cp .env.example .env 后逐项填写

# 3. 放好数据（迁移场景）：把旧机 data/demu.db 拷到本机 data/ 目录

# 4. 启动
docker compose up -d --build

# 5. 验证
curl https://step.handemu.com/api/health   # 期望 {"status":"ok","service":"demu-steps"}
curl https://account.handemu.com/api/auth/send-code -X POST -H "Content-Type: application/json" -d '{"email":"bad"}'
# 期望 422 {"detail":"邮箱格式不正确"}（Worker 在线）
```

## 日常运维

| 操作 | 命令 |
|---|---|
| 查看日志 | `docker compose logs -f` |
| 重启 | `docker compose restart` |
| 升级代码 | `git pull && docker compose up -d --build` |
| 备份数据 | 备份 `data/` 目录（SQLite 含加密 Zepp Life 凭据，**加密后仍属敏感数据**，妥善保管） |
| 证书续期 | 无需操作（Caddy 自动续期；卷 `caddy_data` 保存证书，勿删） |

## 自动备份与恢复（防小鸡跑路，务必落实）

> 服务器可能随时消失（小厂 VPS）。**代码不怕丢（GitHub），真正怕丢的是 `data/demu.db`（账号/规则/日志）与 `.env`（密钥）**。以下方案把这两个文件**每 15 分钟自动加密备份到 GitHub 私有仓库** `wjx2951874/demu-steps-backup`，换机/跑路后一条命令全量恢复。

**备份链路**（已在服务器配置好，无需干预）：
- `scripts/backup.sh`：容器内在线安全导出 SQLite（Python backup API，避免直接拷文件损坏）→ 连同 `.env` 打包 → **AES-256-CBC 加密**（密码 `/root/.backup_pass`，0600）→ push 到私有备份仓库，本地保留最近 30 份
- `scripts/backup_d1.sh`：**DemuAccount（CF D1）全量导出备份**——走 CF export API（file 模式返回签名下载链接，纯 curl，无需 node/wrangler）→ 同样 AES-256 加密（`/root/.cf_d1_token` 持 CF API Token，0600）→ push 同一仓库 `demu-account-*.enc`。用户账户表（邮箱/昵称/密码哈希/验证码）不随服务器丢，CF 侧数据同样防误删/封号
- cron：`*/15 * * * * /root/demusteps/scripts/backup.sh` + `*/15 * * * * /root/demusteps/scripts/backup_d1.sh`（丢失窗口 ≤ 15 分钟，日志 `/var/log/demusteps_backup.log`）

**一键恢复**（新服务器/跑路后）：
```bash
# 1. 部署工程（同「部署步骤」0-3，可先只放脚本）
# 2. 把备份密码写入 /root/.backup_pass（chmod 600）——密码丢失则备份无法解密！
# 3. 拉取备份并恢复：
cd /root/demusteps && bash scripts/restore.sh
# 输出 RESTORE_OK 即数据已放回、服务已启动
```

**⚠️ 备份密码（作者保管，恢复的唯一钥匙，丢了=备份作废）**：
`0fc39cd3e84e13e022122796193bf3f9`（服务器 `/root/.backup_pass` 同步存在）

**安全说明**：备份是加密后入库，GitHub 仓库本身私有；即使仓库/凭据泄露，无密码也解不开 `.env` 与库内数据。

## 迁移注意（换机/从旧环境搬过来时）

1. **数据**：把旧机的 `data/demu.db` 拷到新机 `data/`（首次启动前放好）——迁移的全部成本
2. **密钥一致**：`DEMU_JWT_SECRET` 必须与 Worker secrets 相同，否则 APK 登录成功但业务接口 401「登录已过期」
3. **Zepp Life 凭据**：若 `DEMU_ZEPP_ENC_KEY` 与新机不同，库内加密凭据无法解密 → 用户在 App 里重新绑定 Zepp Life 账号即可
4. **域名**：A 记录改指新机 IP（DNS 生效前可用 `curl --resolve step.handemu.com:443:新IP https://step.handemu.com/api/health` 提前验证）
5. **release keystore**：`demu-release.jks` 只用于构建 APK，不在部署机

## 弃用 Cloudflare 隧道说明（2026-10-31 起）

- 旧方案 `docker-compose.yml` 含 `cloudflared` 服务（CF 远程隧道，域名无需 A 记录、服务器只需主动出站）。
- 新方案：Caddy 容器反代 + Let's Encrypt 自动证书，**域名必须 A 记录指向本机 IP，防火墙放行 80/443**。
- 不再需要 `CLOUDFLARE_TUNNEL_TOKEN`（.env 中可保留，不参与启动）。
