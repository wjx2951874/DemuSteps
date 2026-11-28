# DemuAccount（Demu 账户）· 独立认证服务

供所有 Demu 项目（刷步、课程表、未来新项目）共用的统一认证服务：邮箱验证码 + 用户名/密码登录 + 忘记密码重置 + JWT。
从 `demu-auth` 包（FastAPI）拎出部署为 Cloudflare Workers + D1，核心接口契约与原实现保持一致，在此基础上扩展了用户名与重置密码能力。

- 产品名：对外（邮件、界面展示）中文 **Demu 账户**；内部代码、接口标识沿用英文 `DemuAccount`
- 线上地址：`https://account.handemu.com`
- Worker：`demu-auth` · D1：`demu-auth-db`（与课程表业务库 demu-db 相互独立）

## 接口清单（统一前缀 `/api/auth`，全部 JSON，错误统一 `{"detail": "..."}`）

| 接口 | 请求 | 成功响应 | 错误 |
|---|---|---|---|
| `POST /api/auth/send-code` | `{"email"}` | `{"ok":true,"message":"验证码已发送..."}` | 409 已注册 / 429 频率限制 / 422 邮箱格式 / 502 发信失败 |
| `POST /api/auth/register` | `{"email","password","code","username","nickname"?}` | `{"token","email","username","nickname"}` | 409 邮箱已注册 / 409 用户名占用 / 400 验证码错误 / 422 |
| `POST /api/auth/login` | `{"identifier","password"}`（`identifier` 为邮箱或用户名；兼容旧字段 `email`） | `{"token","email","username","nickname"}` | 401 账号或密码错误 / 403 账户禁用 |
| `POST /api/auth/forgot-code` | `{"identifier"}`（邮箱或用户名） | `{"ok":true,"message":"..."}`（账号不存在返回同一提示，防枚举） | 429 频率限制 / 502 发信失败 |
| `POST /api/auth/reset-password` | `{"identifier","code","password"}` | `{"token","email","username","nickname"}` | 400 验证码错误或账号不存在 / 422 密码长度 / 422 验证码格式 |
| `GET /api/auth/me` | `Authorization: Bearer <JWT>` | `{"id","email","username","nickname","email_verified","is_admin","created_at"}` | 401 未登录/过期/版本失效/用户不存在 |
| `PATCH /api/auth/profile` | Bearer JWT `{"nickname"}` | `{"id","email","username","nickname",...}` | 401 未登录/版本失效 / 422 昵称格式或超长 |

### 关键约定（与原实现逐字一致的部分保持不变）

- **邮箱**：`strip().lower()`；格式 `^[^@\s]+@[^@\s]+\.[^@\s]+$`
- **用户名**：注册必填，4–16 位小写字母 / 数字 / 下划线，自动转小写，全局唯一；禁用 `admin/root/api/account/me/demu` 等保留名；**注册后不可修改**；登录、找回密码均支持「邮箱或用户名」双标识
- **密码**：6–64 位；PBKDF2-SHA256；新哈希 **100000 迭代**（Cloudflare Workers WebCrypto 的 PBKDF2 迭代上限），存储格式 `pbkdf2$100000$<b64 salt>$<b64 digest>`；验证按哈希串内的迭代数分发，≤100000 走 WebCrypto 快速路径，>100000（旧 Python 侧 120000 哈希）走手工 HMAC-SHA256 回退，旧库数据可直接迁移、无需重设密码
- **JWT**：HS256；payload `{"iss":"demu-auth","sub":"<user_id>","name":nickname,"v":<token_version>,"iat":...,"exp":now+7天}`；密钥 `DEMU_JWT_SECRET`（**所有 Demu 服务必须同一个值**，token 才互信；业务端只认 `sub` 里的 user_id）
- **会话版本（强制下线）**：`users.token_version` 初始 1；重置密码后 +1，`me` 校验 token 内 `v` 与库内版本不一致即 401，旧 token 立即失效、所有端重新登录；不含 `v` 的旧格式 token 一律视为失效
- **验证码**：6 位数字；10 分钟有效；最多错 5 次作废；同邮箱 60 秒内不可重发；每日上限 10 封。记录存 D1 表 `verify_codes`（migration 0002，0004 增加 `purpose` 列），Cloudflare 请求会落到不同 isolate，不能用进程内存存储；**注册码与重置码按 `purpose` 隔离**（register / reset 互不通用），限流按绑定邮箱计算
- **D1 表**：`users`（migration 0001 照 `models.py`；0003 增加 `username` 唯一索引与 `token_version`；0004 回填存量账号用户名）、`verify_codes`（migration 0002 验证码与限流状态，0004 增加 `purpose`）
- **昵称**：默认取邮箱 @ 前缀，最长 32 字符；可重复，通过 `PATCH /api/auth/profile` 修改，纯展示；注册即 `email_verified=true`
- **防枚举**：`forgot-code` 对不存在账号返回与成功一致的 200 提示、不发信；`reset-password` 对不存在账号统一返回 400「验证码错误或账号不存在」，不暴露账号是否注册
- **CORS**：`*` 全开（网页端与 App 都调）
- **邮件**：注册主题 `【Demu 账户】验证码`，重置主题 `【Demu 账户】重置密码验证码`；HTML 模板（品牌蓝 #1E6FFF + 600px 圆角卡片），品牌头/页脚/纯文本/发件人显示名均为「Demu 账户」，text/plain 兜底；阿里云企业邮箱 `smtp.qiye.aliyun.com:465`（SSL，完整邮箱地址为用户名；注意：`smtp.aliyun.com` 是消费版主机，企业邮箱走该主机会被 526 拒绝）

## 第三个项目接入（3 步以内）

1. 登录/注册/拿资料：
   `POST https://account.handemu.com/api/auth/register`（或 `/login`，`identifier` 支持邮箱或用户名）→ 拿到 JWT
2. 业务 API 带凭证：
   `Authorization: Bearer <JWT>`（如 `https://api.handemu.com/api/me?project=xxx`）
3. 业务后端验签：用**同一个** `DEMU_JWT_SECRET`（HS256）验 JWT，取 `sub`（user_id 整数）作为用户标识；新项目调用 `/api/auth/me` 校验用户态即可。忘记密码由前端调 `/forgot-code` → `/reset-password`，业务后端无需自己实现找回流程。

## 本地开发 / 部署

```bash
# 本地开发（D1 本地模拟 + .dev.vars 注入密钥）
npx wrangler d1 migrations apply demu-auth-db --local
npx wrangler dev --local --port 8787

# 首次创建远程 D1 库（生成 database_id 填入 wrangler.toml）
npx wrangler d1 create demu-auth-db

# 部署
npx wrangler d1 migrations apply demu-auth-db --remote
npx wrangler secret put DEMU_JWT_SECRET          # 与 demu-steps/.env 同值
npx wrangler secret put DEMU_SMTP_HOST
npx wrangler secret put DEMU_SMTP_PORT
npx wrangler secret put DEMU_SMTP_USER
npx wrangler secret put DEMU_SMTP_PASSWORD       # 阿里云企业邮箱登录密码（实测 smtp.qiye.aliyun.com:465 无需客户端授权码）
npx wrangler secret put DEMU_SMTP_FROM
npx wrangler deploy
# 自定义域名 account.handemu.com 已在 wrangler.toml routes 声明，deploy 时自动绑定
```

## 老用户迁移

```bash
python3 scripts/migrate_users.py <demu.db 路径> > users_import.sql   # 仅生成 INSERT，不打印哈希
npx wrangler d1 execute demu-auth-db --remote --file users_import.sql
rm users_import.sql    # 含哈希，导入后即删
```

## 验收记录

见 `ACCEPTANCE.md`（部署完成后逐条 curl 结果）。

## ⚠️ 部署基线（2026-11-28）

线上 `demu-auth`（account.handemu.com）当前以 `deployed/index.js` 为准。
`src/` 是早期源码，**缺少线上已有的 `/api/auth/change-email`、`/api/auth/change-password` 等端点**，
直接用 `src/` 重建会把这些功能打回去。改动线上逻辑请改 `deployed/index.js` 后用
Workers API（multipart：metadata + index.js）上传，并保留 `keep_bindings: ["secret_text"]`，
否则 SMTP / JWT 密钥会被清空。

已加的注册入口限流（2026-11-28）：按来源 IP 固定窗口计数（D1 表 `rate_limits`）——
`/api/auth/send-code` 10 次/小时、25 次/天；`/api/auth/register` 8 次/天；
`/api/auth/forgot-code` 5 次/小时；`/api/auth/change-email/send-code` 5 次/小时。
IP 只存加盐 SHA-256 前 16 字节；D1 异常时 fail-open。

