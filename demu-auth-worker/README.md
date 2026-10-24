# DemuAccount（Demu 账户）· 独立认证服务

供所有 Demu 项目（刷步、课程表、未来新项目）共用的统一认证服务：邮箱验证码 + 密码登录 + JWT。
从 `demu-auth` 包（FastAPI）拎出部署为 Cloudflare Workers + D1，接口契约与原实现逐字一致。

- 产品名：中文「Demu 账户」，英文 **DemuAccount**（对外展示一律用 DemuAccount）
- 线上地址：`https://account.handemu.com`
- Worker：`demu-auth` · D1：`demu-auth-db`（与课程表业务库 demu-db 相互独立）

## 接口清单（统一前缀 `/api/auth`，全部 JSON，错误统一 `{"detail": "..."}`）

| 接口 | 请求 | 成功响应 | 错误 |
|---|---|---|---|
| `POST /api/auth/send-code` | `{"email"}` | `{"ok":true,"message":"验证码已发送..."}` | 409 已注册 / 429 频率限制 / 422 邮箱格式 / 502 发信失败 |
| `POST /api/auth/register` | `{"email","password","code","nickname"?}` | `{"token","email","nickname"}` | 409 已注册 / 400 验证码错误 / 422 |
| `POST /api/auth/login` | `{"email","password"}` | `{"token","email","nickname"}` | 401 邮箱或密码错误 / 403 账户禁用 |
| `GET /api/auth/me` | `Authorization: Bearer <JWT>` | `{"id","email","nickname","email_verified","is_admin","created_at"}` | 401 未登录/过期/用户不存在 |

### 关键约定（与原实现逐字一致）

- **邮箱**：`strip().lower()`；格式 `^[^@\s]+@[^@\s]+\.[^@\s]+$`
- **密码**：6–64 位；PBKDF2-SHA256；新哈希 **100000 迭代**（Cloudflare Workers WebCrypto 的 PBKDF2 迭代上限），存储格式 `pbkdf2$100000$<b64 salt>$<b64 digest>`；验证按哈希串内的迭代数分发，≤100000 走 WebCrypto 快速路径，>100000（旧 Python 侧 120000 哈希）走手工 HMAC-SHA256 回退，旧库数据可直接迁移、无需重设密码
- **JWT**：HS256；payload `{"iss":"demu-auth","sub":"<user_id>","name":nickname,"iat":...,"exp":now+7天}`；密钥 `DEMU_JWT_SECRET`（**所有 Demu 服务必须同一个值**，token 才互信；业务端只认 `sub` 里的 user_id）
- **验证码**：6 位数字；10 分钟有效；最多错 5 次作废；同邮箱 60 秒内不可重发；每日上限 10 封。记录存 D1 表 `verify_codes`（migration 0002），Cloudflare 请求会落到不同 isolate，不能用进程内存存储
- **D1 表**：`users`（migration 0001，照 `models.py`）、`verify_codes`（migration 0002，验证码与限流状态）
- **昵称**：默认取邮箱 @ 前缀，最长 32 字符；注册即 `email_verified=true`
- **CORS**：`*` 全开（网页端与 App 都调）
- **邮件**：主题 `【DemuAccount】验证码`，HTML 模板（品牌蓝 #1E6FFF + 600px 圆角卡片），text/plain 兜底；阿里云企业邮箱 `smtp.qiye.aliyun.com:465`（SSL，完整邮箱地址为用户名；注意：`smtp.aliyun.com` 是消费版主机，企业邮箱走该主机会被 526 拒绝）

## 第三个项目接入（3 步以内）

1. 登录/注册/拿资料：
   `POST https://account.handemu.com/api/auth/register`（或 `/login`）→ 拿到 JWT
2. 业务 API 带凭证：
   `Authorization: Bearer <JWT>`（如 `https://api.handemu.com/api/me?project=xxx`）
3. 业务后端验签：用**同一个** `DEMU_JWT_SECRET`（HS256）验 JWT，取 `sub`（user_id 整数）作为用户标识；新项目调用 `/api/auth/me` 校验用户态即可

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
