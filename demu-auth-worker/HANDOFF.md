# DemuAccount Worker · 交接文档（给下一个 AI 工具 / 维护者）

> 最后更新：2026-10-24（UTC+8）。本目录是独立认证服务 DemuAccount（对外品牌「Demu 账户」，内部代码标识 `DemuAccount`），供刷步、课程表及未来所有 Demu 项目共用。读完本文档即可接手，不需要其他会话记录。

## 1. 线上现状

- 线上地址：`https://account.handemu.com/api/auth/*`
- Worker 名：`demu-auth`；D1 库：`demu-auth-db`（database_id `facd34c4-a726-4a19-9e68-746469f150cf`，region WNAM/LAX）
- Cloudflare Account ID：`f7ef343bb134c6856c799e81d43ca14d`（Hdm2951874@gmail.com's Account）
- 线上存量账号：仅 `id=5`，邮箱 `support@handemu.com`，昵称 `Demu账户`，active，已验证；本轮 migration 0004 会把其用户名固定为 `sun2951874`。
- 课程表业务库 `demu-db` 与本库相互独立，**不要动**。

## 2. 目录结构（本目录 `demu-auth-worker/`）

```
src/
  index.js     路由入口：send-code / register / login / forgot-code / reset-password / me / PATCH profile
  security.js  PBKDF2 双路径哈希（100k WebCrypto + >100k 手工回退）、JWT 签发/验签、账号脱敏
  verify.js    验证码 D1 存储与限流（purpose: register / reset 隔离）
  mailer.js    手写 SMTPS 客户端 + 注册/重置两套 HTML/纯文本模板
  store.js     users 表访问层（email / username / id 查询、改密、改昵称、版本自增）
migrations/
  0001_create_users.sql              users 基础表
  0002_verify_codes.sql              验证码与限流表
  0003_username_and_token_version.sql username 唯一索引 + token_version 默认 1
  0004_verify_purpose_and_legacy_username.sql  verify_codes.purpose 列 + 存量账号用户名 sun2951874
scripts/migrate_users.py              旧 SQLite users → D1 INSERT 生成器（不打印哈希）
wrangler.toml                         Worker 配置、D1 binding、custom domain account.handemu.com
README.md                             接口清单、约定、新项目 3 步接入、部署命令
ACCEPTANCE.md                         线上 + 本地验收记录（含历史排障）
HANDOFF.md                            本文档
```

## 3. 接口契约速查（前缀 `/api/auth`，全部 JSON，错误体统一 `{"detail": "..."}`，CORS `*`）

| 接口 | 请求体 | 成功响应 | 关键错误 |
|---|---|---|---|
| `POST /send-code` | `{"email"}` | `{"ok":true,"message":"..."}` | 409 邮箱已注册 / 429 限流 / 422 邮箱格式 / 502 发信失败 |
| `POST /register` | `{"email","password","code","username","nickname"?}` | `{"token","email","username","nickname"}` | 409 邮箱已注册 / 409 用户名占用 / 400 验证码错误 / 422 |
| `POST /login` | `{"identifier","password"}`（identifier 邮箱或用户名；兼容旧字段 `email`） | `{"token","email","username","nickname"}` | 401 账号或密码错误 / 403 账户禁用 |
| `POST /forgot-code` | `{"identifier"}`（邮箱或用户名） | `{"ok":true,...}`（不存在账号同一提示，防枚举） | 429 / 502 |
| `POST /reset-password` | `{"identifier","code","password"}` | `{"token","email","username","nickname"}` | 400 验证码错误或账号不存在 / 422 |
| `GET /me` | Bearer JWT | `{"id","email","username","nickname","email_verified","is_admin","created_at"}` | 401 未登录/过期/版本失效/用户不存在 / 403 禁用 |
| `PATCH /profile` | Bearer JWT `{"nickname"}` | 同 me 资料体 | 401 / 422 昵称格式或超长 |

### 硬约定（改动前必须保持）

- 邮箱 `strip().lower()`；正则 `^[^@\s]+@[^@\s]+\.[^@\s]+$`。
- 用户名：注册必填，4–16 位小写字母/数字/下划线，自动转小写，全局唯一；保留名清单见 `index.js` `RESERVED_USERNAMES`；**注册后不可修改**；登录/找回双标识。
- 密码 6–64 位；PBKDF2-HMAC-SHA256，格式 `pbkdf2$<iterations>$<b64 salt>$<b64 digest>`；新 100000 迭代，旧 120000 哈希走手工 HMAC 回退验证，双向兼容。
- JWT HS256，payload `{"iss":"demu-auth","sub":"<str user_id>","name":nickname,"v":token_version,"iat":...,"exp":now+7天}`；密钥 `DEMU_JWT_SECRET`，**所有 Demu 服务必须同一个值**；业务端只认 `sub` 整数 user_id。
- `token_version`：初始 1，重置密码 +1；`me` 比对 `payload.v !== user.token_version` 即 401；无 `v` 的旧格式 token 一律失效。
- 验证码：6 位数字、10 分钟有效、错 5 次作废、同邮箱 60 秒间隔、每日 10 封；`verify_codes.purpose` 区分 `register` / `reset`，跨用途码互不复用。
- 防枚举：`forgot-code` 不存在账号返回 200 同一提示且不发信；`reset-password` 不存在账号统一 400「验证码错误或账号不存在」。
- 邮件品牌对外一律「Demu 账户」；主题 `【Demu 账户】验证码` / `【Demu 账户】重置密码验证码`；HTML table 布局 + 内联样式（禁 flex/grid），品牌蓝 `#1E6FFF`，600px 圆角卡片，multipart/alternative 同时带 text/plain 与 text/html。

## 4. 密钥与环境变量（红线：不写代码/文档/日志/仓库，不打印，用完即弃）

线上由 `wrangler secret put` 注入，本地 `demu-auth-worker/.dev.vars`（已在 `.gitignore`）：

- `DEMU_JWT_SECRET` —— 与刷步后端 `.env` 同一值，跨项目互信基础
- `DEMU_SMTP_HOST` / `DEMU_SMTP_PORT` / `DEMU_SMTP_USER` / `DEMU_SMTP_PASSWORD` / `DEMU_SMTP_FROM`
- SMTP 实测：`smtp.qiye.aliyun.com:465`（SSL 隐式 TLS），账号即邮箱 `noreply@handemu.com`，登录密码直接用，**不需要客户端授权码**；`smtp.aliyun.com` 是消费版主机，企业账号会 526。

## 5. 部署命令（在 `demu-auth-worker/` 目录下执行）

```bash
# 鉴权：Cloudflare API Token 从用户处临时获取，仅用环境变量传入，不落盘
export CLOUDFLARE_API_TOKEN=<用户提供，用完即弃>
npx wrangler whoami                       # 确认账户 f7ef343bb134c6856c799e81d43ca14d

# 本地
npx wrangler d1 migrations apply demu-auth-db --local
npx wrangler dev --local --port 8788

# 远程
npx wrangler d1 migrations apply demu-auth-db --remote
npx wrangler deploy
# custom domain account.handemu.com 在 wrangler.toml routes 声明，deploy 自动绑定
```

## 6. 已踩过的坑（勿重复排查）

1. **PBKDF2 迭代数上限 100000**：Workers WebCrypto 超过 100000 抛 `NotSupportedError`；新哈希 100k，旧 120k 走 `security.js` 手工 HMAC-SHA256 回退路径验证。
2. **SMTP 隐式 TLS**：`connect()` 合法选项是 `secureTransport: "on"`，`tls: true` 会被忽略导致握手卡死；必须 `await socket.opened` 完成握手后再读横幅。
3. **EHLO 多行应答**：`250-` 续行必须消费完，否则被误当成 AUTH 应答；`_reply()` 已做多行解析。
4. **验证码不能放进程内存**：Cloudflare 请求落到不同 isolate，内存记录不共享；必须存 D1 `verify_codes`。
5. **token_version 强制下线边界**：`me` 在校验；业务后端若自己直接验 JWT 而不调 `/me`，不会拦截旧 token（7 天自然过期前仍可用）。需要全端即时下线的业务，验签后应比对 `v` 与库内版本，或调用 `/me` 复核。
6. 仓库根目录 `android/` 是另一个工作区的刷步 APK 改动，**提交本服务时只 stage `demu-auth-worker/`**。

## 7. 本轮（2026-10-24 用户名 + 重置密码 + 品牌改名）进度

### 已完成

- [x] migration 0003（username 唯一索引、token_version）、0004（verify_codes.purpose、存量账号用户名 `sun2951874`），**远程 D1 已全部应用**
- [x] `register` 必填用户名校验/查重；`login` 邮箱/用户名双标识；`me` 返回 username 并校验版本；`forgot-code` / `reset-password` 防枚举；`PATCH /profile` 改昵称
- [x] JWT payload 带 `v`；重置密码版本 +1 强制旧会话下线
- [x] 邮件对外文案全部改为「Demu 账户」
- [x] 本地 D1 回归全绿（ACCEPTANCE.md 第六节 L1–L23）
- [x] Worker 已部署线上（版本 `ac1a1220-d054-43d8-8f86-32218b95b7b2`），线上验收 R1–R7 全部通过（ACCEPTANCE.md 第七节）
- [x] 代码与文档已推送 GitHub `main`（提交 `7f22833` 及后续文档提交）

### 待办（交接后接着做）

1. **R8 邮件肉眼确认**：用户在手机 QQ/163 邮箱打开 support@handemu.com 收到的「【Demu 账户】重置密码验证码」邮件，确认品牌头、蓝色大号验证码、圆角卡片、页脚 `Demu 账户 · handemu.com` 渲染正常；异常则修 `src/mailer.js` 模板后重新 `npx wrangler deploy`。
2. **线上无测试账号残留**：本轮线上只操作了存量 id=5，未新建测试账号；后续若本地/线上跑注册用例，验收后删除。
3. 若业务后端（课程表 DemuCloud）要自己验 JWT 而不调 `/me`，验签后必须比对 payload `v` 与库内 `token_version`，否则重置密码后旧 token 在 7 天自然过期前仍可用（见第 6 节坑 5）。

### 线上账号现状（2026-10-24 验收后）

- id=5：`support@handemu.com` / `sun2951874` / 昵称 `Demu账户` / `token_version=3` / active；验收时已重置密码，新密码由会话内单独告知用户，**不在仓库记录**。

### 本地回归快速手法（无需真实收信）

本地/远程可直接往 `verify_codes` 种码绕过 SMTP 读码：

```sql
INSERT OR REPLACE INTO verify_codes (email,code,expires_at,attempts,last_sent_at,sent_date,daily_count,purpose)
VALUES ('<邮箱>','123456',<now+600>,0,<now>,<today>,1,'register');  -- 或 'reset'
```

## 8. 参考资料位置（只读，勿改原 FastAPI 包）

- 原参考实现：`../demu-auth/demu_auth/`（router.py / security.py / verify.py / mailer.py / models.py / deps.py）
- 任务原始文档：`../../38447649732000770/band9-schedule/demu-cloud/AUTH_SERVICE_TASK.md`（如需追溯初始契约）
- 仓库：`https://github.com/wjx2951874/DemuSteps`，源码子目录 `demu-auth-worker/`，分支 `main`。
