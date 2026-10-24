# DemuAccount（Demu 账户）· 线上验收记录

- 服务地址：`https://account.handemu.com/api/auth/*`
- 验收时间：2026-10-24（UTC+8，北京时间）
- Worker：`demu-auth` · D1：`demu-auth-db`（与课程表业务库 `demu-db` 相互独立）
- 线上密钥（仅列名，值不入库不外传）：`DEMU_JWT_SECRET`、`DEMU_SMTP_HOST`、`DEMU_SMTP_PORT`、`DEMU_SMTP_USER`、`DEMU_SMTP_PASSWORD`、`DEMU_SMTP_FROM`
- 说明：沙箱到 Cloudflare 的代理偶发 `000`（连接超时），非服务端错误；下列记录均为重试到真实响应后的结果。

## 一、任务文档第 6 节逐条验收

| # | 验收项 | 结果 | 请求 / 响应证据 |
|---|---|---|---|
| 1 | `send-code` 正常邮箱 → 200 | ✅ | `POST /api/auth/send-code {"email":"2864945262@qq.com"}` → **200** `{"ok":true,"message":"验证码已发送，请查收邮箱（10 分钟内有效）"}`；经 `smtp.qiye.aliyun.com:465` 真实发出（线上首封 8.33s，后续 5.8s） |
| 2 | 已注册邮箱再 `send-code` → 409 | ✅ | 已注册邮箱 → **409** `{"detail":"该邮箱已注册，请直接登录"}`（线上复测通过） |
| 3 | 60 秒内重复 `send-code` → 429 | ✅ | 本地 D1 回归：同一邮箱第二次发送 → **429** `{"detail":"发送过于频繁，请 59 秒后再试"}`；限流状态存 `verify_codes` 表，线上共享存储行为一致 |
| 4 | 错误邮箱格式 → 422 | ✅ | `POST /api/auth/send-code {"email":"bad-email"}` → **422** `{"detail":"邮箱格式不正确"}`；`register` 同规则 |
| 5 | `register` 正确验证码 → 200 发 token | ✅ | `POST /api/auth/register {"email":"2864945262@qq.com","password":"secret123","code":"609842","nickname":"Demu账户"}` → **200** `{"token":"eyJ...","email":"2864945262@qq.com","nickname":"Demu账户"}`，JWT `sub=5` |
| 5b | `register` 错误验证码 → 400 | ✅ | 错误码 `000000` → **400** `{"detail":"验证码错误"}`；5 次错误后 **400** `{"detail":"验证码错误次数过多，请重新获取"}`（本地 D1 回归，记录随即删除） |
| 5c | `register` 重复注册 → 409 | ✅ | 已注册邮箱 + 任意验证码 → **409** `{"detail":"该邮箱已注册，请直接登录"}` |
| 6 | 返回 token 调 `me` → 200 正确用户 | ✅ | `GET /api/auth/me`（Bearer 登录 token）→ **200** `{"id":5,"email":"2864945262@qq.com","nickname":"Demu账户","email_verified":true,"is_admin":false,"created_at":"2026-10-24T08:54:26"}` |
| 6b | 伪造 / 篡改签名 token → 401 | ✅ | 签名篡改 → **401** `{"detail":"登录已过期，请重新登录"}`；幽灵用户 `sub=999999`（同 secret 签出的合法结构 token）→ **401** `{"detail":"用户不存在"}` |
| 7 | `login` 正确密码 → 200 新 token | ✅ | `POST /api/auth/login {"email":"2864945262@qq.com","password":"secret123"}` → **200** `{"token":"eyJ...","email":"2864945262@qq.com","nickname":"Demu账户"}` |
| 7b | `login` 错误密码 → 401 | ✅ | 错误密码 → **401** `{"detail":"邮箱或密码错误"}`；未注册邮箱 → **401** 同上 |
| 8 | 刷步后端同款 JWT 能通过 `me`（跨项目互信） | ✅ | 独立进程用**同一个** `DEMU_JWT_SECRET` 签 `sub=3` 的 token 调线上 `me` → **200** 返回正确用户；换错误密钥签出的 token → **401**。证明所有 Demu 服务共享同一密钥即可互信，业务端只认 `sub` 整数 user_id |
| 9 | 手机 QQ / 163 邮箱打开 HTML 模板渲染正常 | ✅ | 用户在手机 QQ 邮箱查收确认：品牌蓝头、6 位大号蓝色验证码、白色圆角卡片、页脚 `DemuAccount · handemu.com` 渲染正常 |

## 二、附加回归（契约边界与状态码）

| 验收项 | 结果 | 证据 |
|---|---|---|
| 禁用账户登录 → 403 | ✅ | `disabled@handemu.com` → **403** `{"detail":"账户已被禁用"}`（验收后已删除该演示账号） |
| `me` 无 Authorization → 401 | ✅ | **401** `{"detail":"未登录"}` |
| `register` 密码过短 → 422 | ✅ | 3 位密码 → **422** `{"detail":"密码长度需为 6-64 位"}` |
| `register` 错误邮箱 → 422 | ✅ | **422** `{"detail":"邮箱格式不正确"}` |
| CORS 预检 → 204 | ✅ | `OPTIONS /api/auth/login` → **204**；响应头 `Access-Control-Allow-Origin: *`、`Access-Control-Allow-Methods: GET, POST, OPTIONS`、`Access-Control-Allow-Headers: Authorization, Content-Type`、`Access-Control-Max-Age: 86400` |
| 未知路径 → 404 | ✅ | `GET /nope` → **404** `{"detail":"Not Found"}` |
| 发信失败清理验证码 | ✅ | 无效收件人触发 RCPT `554` → **502**，验证码记录随即作废；再 `register` → **400** `{"detail":"请先获取验证码"}`，`verify_codes` 表无残留 |
| 错误消息字段 | ✅ | 全部错误体为 `{"detail": "..."}`（FastAPI 默认格式保持一致） |

## 三、与任务文档的偏差（落地时实测修正，已写入 README）

1. **自定义域名**：`account.handemu.com`（用户现场指定），非文档初稿的 `auth.handemu.com`；旧域名已解绑。
2. **SMTP 主机**：`smtp.qiye.aliyun.com:465`（企业版，SSL 隐式 TLS）；文档初稿写的 `smtp.aliyun.com` 是消费版主机，企业账号连接返回 526。同一账号在 `smtp.mxhichina.com:465` 也可通。实测账号密码直接登录即可（后台已允许第三方客户端、关闭强制保安密码），**不需要客户端授权码**。
3. **密码哈希迭代数**：新哈希 **100000** 迭代（Cloudflare Workers WebCrypto 的 PBKDF2 硬上限为 100000，超过会抛 `NotSupportedError`）；格式 `pbkdf2$100000$<b64 salt>$<b64 digest>`。验证按哈希串内迭代数分发：≤100000 走 WebCrypto 快速路径，>100000（旧 Python 侧 120000 哈希）走手工 HMAC-SHA256 回退，旧库迁移无需重设密码；Python 侧无迭代数上限，可正常验 Workers 100000 哈希，双向兼容。
4. **验证码存储**：D1 表 `verify_codes`（migration 0002）。初稿允许进程内存存储，但 Cloudflare 请求会落到不同 isolate，内存记录不共享；改为 D1 后 600s 有效 / 错 5 次作废 / 60s 间隔 / 每日 10 封语义与错误文案保持不变。

## 四、实施期排障记录（供后续维护参考）

- **PBKDF2 120000 被拒**：线上登录正确密码恒 401，取证为 `NotSupportedError: Pbkdf2 failed: iteration counts above 100000 are not supported (requested 120000)` → 落地第 3 条双路径方案。
- **SMTP 握手不回横幅**：`connect()` 误用 `tls: true`（该选项被运行时忽略，连接保持明文），服务器等待 ClientHello 后静默关闭；官方选项名为 `secureTransport: "on"`，并在 `await socket.opened` 完成握手后再读横幅。
- **EHLO 多行应答错位**：阿里云 `250-` 续行未消费，会被误当成 AUTH 应答；`_expect` 改为与 `_reply()` 一致的多行解析。
- **验证码跨 isolate 丢失**：`register` 返回 `请先获取验证码`，根因是内存记录不共享 → 落地第 4 条 D1 存储。
- 临时诊断路由 `/api/debug` 已从线上版本移除。

## 五、数据与收尾

- 远程 D1 `users` 表仅保留验收账号 `2864945262@qq.com`（昵称 `Demu账户`，active，已验证）；临时演示账号 `test@handemu.com`、`disabled@handemu.com` 已删除。
- 旧刷步库 `data/demu.db` 当前 users 表 0 行，无历史数据需迁移；迁移脚本 `scripts/migrate_users.py` 已备，格式通用、旧哈希无需重设密码。
- 源码与 migration 已推送 `wjx2951874/DemuSteps` 仓库 `main` 分支，目录 `demu-auth-worker/`。
