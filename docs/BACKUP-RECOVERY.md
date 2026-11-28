# DemuSteps 备份恢复密钥（务必离线存好）

> 这份文件只出现一次风险点：**VPS 一旦跑路，加密备份就没人能解开**。请把它存到你自己的电脑/密码管理器/纸上。
> 生成时间：2026-11-14 02:32（北京时间）

## 1. AES-256 解密密码

```
Ww123321123
```

用途：解开 GitHub 私有库 `wjx2951874/demu-steps-backup` 里所有 `.tar.gz.enc`
指纹（sha256 前 16 位）：`d395324322436376`

## 2. Cloudflare D1 API Token（只用于 D1 导出，可读写 D1）

```
cfat_W0ZYucWHps2FvmxfprtI7jzOmZWSjWvnhDewSSCo74cc895b
```

D1 库 ID：`facd34c4-a726-4a19-9e68-746469f150cf`（库名 DemuAccount）
用途：VPS 没了以后，可以拿它在别处重新导出 DemuAccount 数据，或做新备份。

## 3. 解密一条备份（在任意 Linux/macOS 上）

```bash
# 下载最新一条（浏览器打开私有库，或 gh/curl 带 PAT）
openssl enc -d -aes-256-cbc -pbkdf2 -pass pass:'Ww123321123' \
  -in demu-backup-20261113-1815.tar.gz.enc -out bk.tar.gz
tar xzf bk.tar.gz          # 得到 demu.db + .env
sqlite3 demu.db 'pragma integrity_check'   # 应输出 ok
```

## 4. 整体还原到一台新服务器

```bash
# 1) 装好 docker + 拉主仓库 wjx2951874/DemuSteps
# 2) 解开某一条备份，得到 demu.db 与 .env
# 3) 放到 /root/demusteps/data/demu.db 与 /root/demusteps/.env
# 4) bash scripts/start.sh   （或 docker compose up -d）
# 5) 把 domain 指回来；状态/公告在 Cloudflare（KV DEMU_STATUS），不用还原
```

## 5. 备份都包含什么 / 不包含什么

包含（每 15 分钟 + 每天一份，保留 14 天）：
- `demu.db`：users / zepp_accounts / step_logs / point_accounts / point_logs / recharge_orders / redeem_codes / shortcut_tokens / legacy_orders / account_daily_usage / automation_rules
- `.env`：JWT 密钥、Zepp 凭据加密密钥、SMTP、CF token
- DemuAccount（CF D1）全量 SQL：`demu-account-*.enc`

不包含（靠别处兜底）：
- 代码本身 → 主仓库 `wjx2951874/DemuSteps`（private）
- 网页/手册/安装单 → 同上仓库 + Cloudflare KV `DEMU_WEB`（`web.handemu.com`）
- 状态与公告 → Cloudflare KV `DEMU_STATUS`（不依赖 VPS）
- Android 安装包 → CI 产物，仓库里只有源码

## 6. 还原后必须核对的 `.env` 关键项

备份里的 `.env` 会原样带回，但下面这几项**少一项就会静默失效**，还原后逐条 grep 确认：

| 变量 | 少了会怎样 | 校验方式 |
|---|---|---|
| `DEMU_JWT_SECRET` | 与 account.handemu.com 不同签名 → 所有接口 401「登录已过期」 | 登录 App 后调 `/api/points/balance`，200 即对 |
| `ADMIN_EMAIL` | 管理端邮箱验证码发不出去 → 无法导出老用户单号（503「管理员邮箱未配置」） | `POST /api/admin/legacy/otp` 应返回 `sent_to` 打码邮箱 |
| `DEMU_SMTP_USER` / `DEMU_SMTP_PASSWORD` / `DEMU_SMTP_HOST`(=`smtp.qiye.aliyun.com`) / `DEMU_SMTP_PORT`(=`465`) | 验证码邮件发不出、账户注册验证码也发不出 | 发一封测试码，能收到即对 |
| `DEMU_ZEPP_ENC_KEY` | 已绑的 Zepp Life 密码解不开 → 刷步全失败 | 老账户刷一次步 |
| `CF_API_TOKEN` / `CF_D1_DATABASE_ID` | D1 每日备份断掉 | `bash scripts/backup_d1.sh` 有输出 |

`ADMIN_EMAIL` 当前值：`support@handemu.com`（固定收件人，**不要改成会变的东西**；代码里绝不取「当前登录用户的邮箱」）。
