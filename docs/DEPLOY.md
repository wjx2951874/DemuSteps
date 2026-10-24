# DemuSteps 部署文档（Docker + Cloudflare）

> 目标：**不依赖豆包工作环境**，后端常驻你自己的机器（Linux 电脑 / VPS / 任何 24h 开机的 x86_64 设备），`step.handemu.com` 由该机器的 Docker 容器对外服务。豆包工作环境从此只做开发，可随时关闭。

## 架构说明（为什么"靠 CF 就行"不成立）

- `account.handemu.com`（DemuAccount Worker）→ 纯 Cloudflare Workers 云端，无需本地 ✅
- `step.handemu.com`（刷步业务 FastAPI）→ Python + SQLite + mimotion 协议，**不能**跑在 CF Workers 上；必须有一台常驻机器跑 Docker，cloudflared 隧道容器负责把公网域名转回本机 ✅ 本文档解决的就是这台机器

## 前置

- 一台常开机器：x86_64 Linux（你自己的电脑 / 树莓派 / 任何 VPS），已装 **Docker + Docker Compose**（`docker compose version` 可验证）
- 整个 `demu-steps/` 工程拷到该机器（可用 `git clone` 私有仓库）

## 部署步骤（在这台常开机器上执行）

```bash
# 1. 进入工程
cd demu-steps

# 2. 生成 .env 并填写三个必填项
cp .env.example .env
nano .env
#   - DEMU_JWT_SECRET：必须与 DemuAccount Worker 线上 secrets 同值（JWT 互信硬前提）
#   - DEMU_ZEPP_ENC_KEY：16/24/32 字符随机串（Zepp 凭据加密，务必改掉默认值）
#   - CLOUDFLARE_TUNNEL_TOKEN：Cloudflare 远程隧道 token（eyJ 开头长串，在 Cloudflare 控制台 Zero Trust → Networks → Tunnels 里复制）

# 3. 启动
docker compose up -d --build

# 4. 验证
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
| 备份数据 | 备份 `data/` 目录（SQLite 含加密 Zepp 凭据，**加密后仍属敏感数据**，妥善保管） |

## 迁移注意（从豆包工作环境搬过来时）

1. **数据**：把旧机的 `data/demu.db` 拷到新机 `data/`（首次启动前放好）
2. **密钥一致**：`DEMU_JWT_SECRET` 必须与 Worker secrets 相同，否则 APK 登录成功但业务接口 401「登录已过期」
3. **Zepp 凭据**：若 `DEMU_ZEPP_ENC_KEY` 与旧机不同，库内加密凭据无法解密 → 用户在 App 里重新绑定 Zepp 账号即可
4. **release keystore**：`demu-release.jks` 只用于构建 APK，不在部署机

## 换海外服务器

同上步骤即可，域名不变（DNS 在 Cloudflare，tunnel 配置不变），迁移成本仅数据 + .env。
