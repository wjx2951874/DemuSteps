# DemuAccount（Demu 账户）· 线上验收记录

- 服务地址：`https://account.handemu.com/api/auth/*`
- 验收时间：2026-10-24（UTC+8，北京时间）
- Worker：`demu-auth` · D1：`demu-auth-db`（与课程表业务库 `demu-db` 相互独立）
- 线上密钥（仅列名，值不入库不外传）：`DEMU_JWT_SECRET`、`DEMU_SMTP_HOST`、`DEMU_SMTP_PORT`、`DEMU_SMTP_USER`、`DEMU_SMTP_PASSWORD`、`DEMU_SMTP_FROM`
- 说明：沙箱到 Cloudflare 的代理偶发 `000`（连接超时），非服务端错误；下列记录均为重试到真实响应后的结果。

## 一、任务文档第 6 节逐条验收

| # | 验收项 | 结果 | 请求 / 响应证据 |
|---|---|---|---|
| 1 | `send-code` 正常邮箱 → 200 | ✅ | `POST /api/auth/send-code {"email":"support@handemu.com"}` → **200** `{"ok":true,"message":"验证码已发送，请查收邮箱（10 分钟内有效）"}`；经 `smtp.qiye.aliyun.com:465` 真实发出（线上首封 8.33s，后续 5.8s） |
| 2 | 已注册邮箱再 `send-code` → 409 | ✅ | 已注册邮箱 → **409** `{"detail":"该邮箱已注册，请直接登录"}`（线上复测通过） |
| 3 | 60 秒内重复 `send-code` → 429 | ✅ | 本地 D1 回归：同一邮箱第二次发送 → **429** `{"detail":"发送过于频繁，请 59 秒后再试"}`；限流状态存 `verify_codes` 表，线上共享存储行为一致 |
| 4 | 错误邮箱格式 → 422 | ✅ | `POST /api/auth/send-code {"email":"bad-email"}` → **422** `{"detail":"邮箱格式不正确"}`；`register` 同规则 |
| 5 | `register` 正确验证码 → 200 发 token | ✅ | `POST /api/auth/register {"email":"support@handemu.com","password":"secret123","code":"609842","nickname":"Demu账户"}` → **200** `{"token":"eyJ...","email":"support@handemu.com","nickname":"Demu账户"}`，JWT `sub=5` |
| 5b | `register` 错误验证码 → 400 | ✅ | 错误码 `000000` → **400** `{"detail":"验证码错误"}`；5 次错误后 **400** `{"detail":"验证码错误次数过多，请重新获取"}`（本地 D1 回归，记录随即删除） |
| 5c | `register` 重复注册 → 409 | ✅ | 已注册邮箱 + 任意验证码 → **409** `{"detail":"该邮箱已注册，请直接登录"}` |
| 6 | 返回 token 调 `me` → 200 正确用户 | ✅ | `GET /api/auth/me`（Bearer 登录 token）→ **200** `{"id":5,"email":"support@handemu.com","nickname":"Demu账户","email_verified":true,"is_admin":false,"created_at":"2026-10-24T08:54:26"}` |
| 6b | 伪造 / 篡改签名 token → 401 | ✅ | 签名篡改 → **401** `{"detail":"登录已过期，请重新登录"}`；幽灵用户 `sub=999999`（同 secret 签出的合法结构 token）→ **401** `{"detail":"用户不存在"}` |
| 7 | `login` 正确密码 → 200 新 token | ✅ | `POST /api/auth/login {"email":"support@handemu.com","password":"secret123"}` → **200** `{"token":"eyJ...","email":"support@handemu.com","nickname":"Demu账户"}` |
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

- 远程 D1 `users` 表仅保留验收账号 `support@handemu.com`（昵称 `Demu账户`，active，已验证）；临时演示账号 `test@handemu.com`、`disabled@handemu.com` 已删除。
- 旧刷步库 `data/demu.db` 当前 users 表 0 行，无历史数据需迁移；迁移脚本 `scripts/migrate_users.py` 已备，格式通用、旧哈希无需重设密码。
- 源码与 migration 已推送 `wjx2951874/DemuSteps` 仓库 `main` 分支，目录 `demu-auth-worker/`。

---

# 扩展：用户名（唯一不可改）+ 忘记密码重置 + 会话版本强制下线

- 扩展时间：2026-10-24（UTC+8，北京时间）
- 决策记录：用户名注册必填、4–16 位小写字母/数字/下划线、唯一不可改；登录与找回支持邮箱/用户名双标识；重置密码走加强版强制下线（`token_version` +1，旧 JWT 立即失效）。
- 变更范围：migration 0003（`users.username` 唯一索引、`users.token_version` 默认 1、存量账号回填）；JWT payload 增加 `v`；新增 `/forgot-code`、`/reset-password`；`me` 响应增加 `username`；`login` 错误文案改为「账号或密码错误」。

## 六、本地 D1 回归（wrangler dev --local，2026-10-24）

| # | 验收项 | 结果 | 证据 |
|---|---|---|---|
| L1 | 用户名过短 / 超长 / 保留名 / 中文 / 缺省 → 422 | ✅ | `ab`、`admin`、`小杨`、缺 `username`、17 位串均返回 **422** `{"detail":"用户名格式不正确（4-16 位小写字母、数字或下划线，不可使用保留名）"}` |
| L2 | 注册成功带用户名，token 含 `v:1` | ✅ | `register {email:"reg@handemu.test",username:"xiaoyang123",nickname:"小杨",code:"111111"}` → **200** `{token,email,username:"xiaoyang123",nickname:"小杨"}`；payload 解码 `sub=2, v=1` |
| L3 | 用户名重复 → 409 | ✅ | 另一邮箱占用 `xiaoyang123` → **409** `{"detail":"用户名已被占用，请更换"}` |
| L4 | 用户名登录 → 200 | ✅ | `login {identifier:"xiaoyang123",password:"pass123456"}` → **200** 返回 email/username/nickname |
| L5 | 邮箱登录 → 200 | ✅ | `login {identifier:"reg@handemu.test",...}` → **200** |
| L6 | 用户名大写归一化登录 → 200 | ✅ | `identifier:"XiaoYang123"` → **200**（服务端自动转小写匹配） |
| L7 | 不存在账号 / 错密码 → 401 | ✅ | `nobody999`、错误密码均 **401** `{"detail":"账号或密码错误"}` |
| L8 | `me` 返回 username，伪造签名 → 401 | ✅ | 合法 token → **200** `{id:2,email,username:"xiaoyang123",nickname:"小杨",email_verified:true,...}`；签名篡改 → **401** `登录已过期，请重新登录` |
| L9 | `forgot-code` 不存在账号 → 200 泛化提示（防枚举） | ✅ | `ghost@x.test` → **200** `{"ok":true,"message":"若该账号已注册，重置验证码已发送到绑定邮箱"}`，未发信 |
| L10 | `forgot-code` 存在账号 → 200，SMTP 握手通过 | ✅ | `identifier:"xiaoyang123"` → **200** `验证码已发送，请查收邮箱（10 分钟内有效）` |
| L11 | `reset-password` 不存在账号 → 400 泛化文案 | ✅ | **400** `{"detail":"验证码错误或账号不存在"}`，不暴露账号是否存在 |
| L12 | 重置错码 → 400 | ✅ | `code:"333333"` → **400** `{"detail":"验证码错误"}` |
| L13 | 重置正确码 → 200 发新 token（`v:2`） | ✅ | `reset-password {identifier:"reg@handemu.test",code:"222222",password:"newpass999"}` → **200** 新 token，payload `v=2` |
| L14 | 重置后旧 token 立即失效（强制下线） | ✅ | 重置前签发的 `v=1` token 调 `me` → **401** `登录已过期，请重新登录` |
| L15 | 旧密码登录失败 / 新密码登录成功 | ✅ | 旧密码 `pass123456` → **401**；新密码 `newpass999` → **200** 新 token |
| L16 | 新 token `me` → 200，版本一致 | ✅ | `v=2` token 调 `me` → **200** 正常返回用户资料 |
| L17 | 无 `v` 字段的旧格式 token → 401 | ✅ | 同密钥手工签发无 `v` 旧格式 token → **401** `登录已过期，请重新登录`（升级后历史会话全部失效，符合预期） |
| L18 | 注册 / 重置密码过短 → 422 | ✅ | 3 位密码两处均 **422** `{"detail":"密码长度需为 6-64 位"}` |
| L19 | CORS 预检 204、未知路径 404 | ✅ | `OPTIONS /api/auth/me` → **204**；`GET /nope` → **404** `Not Found` |
| L20 | `PATCH /api/auth/profile` 修改昵称 → 200；缺昵称 → 422 | ✅ | Bearer token + `{"nickname":"改名测试"}` → **200** 返回新昵称；空体 → **422** `{"detail":"请填写昵称"}` |
| L21 | 注册码不能用于重置（purpose 隔离） | ✅ | 种入 `purpose='register'` 的码 `333333` 调 `/reset-password` → **400** `{"detail":"验证码错误"}`；反之亦然（`verify_codes.purpose` 列，migration 0004） |
| L22 | 重置码 60 秒内重发 → 429 | ✅ | 同一账号第二次 `forgot-code` → **429** `{"detail":"发送过于频繁，请 59 秒后再试"}` |
| L23 | 邮件对外品牌全部为「Demu 账户」 | ✅ | 主题 `【Demu 账户】验证码` / `【Demu 账户】重置密码验证码`；HTML 品牌头、页脚、纯文本正文、发件人显示名均为 Demu 账户；源码扫描确认对外文案无 `DemuAccount` 残留（仅代码注释保留英文内部标识） |

## 七、线上验收（2026-10-24 部署后逐条 curl，域名 `https://account.handemu.com`）

部署版本 ID：`ac1a1220-d054-43d8-8f86-32218b95b7b2`；远程 D1 已应用 migration 0001–0004。

| # | 验收项 | 结果 | 证据 |
|---|---|---|---|
| R1 | 线上 `me` 无 token → 401 | ✅ | `GET /api/auth/me` 无 Authorization → **401** `{"detail":"未登录"}` |
| R2 | 错误邮箱 / 非法用户名 / 保留名 → 422 | ✅ | `email:"bad"` → **422** 邮箱格式不正确；`username:"ab"` → **422** 用户名格式不正确；`username:"admin"` → **422** 同一文案 |
| R3 | `forgot-code` 不存在账号 → 200 泛化（防枚举） | ✅ | `ghost-not-exist@x.test` → **200** `{"ok":true,"message":"若该账号已注册，重置验证码已发送到绑定邮箱"}`，未发信 |
| R4 | `reset-password` 不存在账号 → 400 泛化 | ✅ | **400** `{"detail":"验证码错误或账号不存在"}`，不暴露账号是否存在 |
| R5 | 存量账号（id=5）用户名回填 `sun2951874`，`me` 正常 | ✅ | 重置后新 token 调 `me` → **200** `{id:5,email:"support@handemu.com",username:"sun2951874",nickname:"Demu账户",email_verified:true,is_admin:false,created_at:"2026-10-24T08:54:26"}` |
| R6 | 线上重置密码全流程：发码 → 验码 → 新 token；旧 token 401；旧密码 401、新密码 200 | ✅ | `forgot-code {identifier:"sun2951874"}` → **200** 发信；错码 `000000` → **400** 验证码错误；正确码 `544277` → **200** 新 token `v=3`；重置前 `v=2` token 调 `me` → **401** 登录已过期；错误密码登录 → **401** 账号或密码错误；新密码用户名登录 → **200**、邮箱登录 → **200**，均返回 `username:"sun2951874"`；`PATCH /profile` 200、缺昵称 422 |
| R7 | 跨项目 JWT 互信：同密钥按当前版本号签 token → `me` 200；错密钥 / 版本不符 → 401 | ✅ | 同 `DEMU_JWT_SECRET` 手工签发 `v=3` token → `me` **200**（证明刷步/课程表/新项目同密钥可互信）；错密钥 token → **401**；`v=2` 旧版本 token → **401** 登录已过期 |
| R8 | 重置密码邮件（主题 `【Demu 账户】重置密码验证码`）手机邮箱渲染正常 | ⏳ | 服务端已发信（`forgot-code` 200，SMTP 接受）；待用户在手机 QQ/163 邮箱肉眼确认品牌头、蓝色大号验证码、圆角卡片与新主题文案渲染正常 |

### 附加线上回归（同轮执行）

- `OPTIONS /api/auth/me` → **204**；`GET /nope` → **404** `Not Found`
- 已注册邮箱 `send-code` → **409** `该邮箱已注册，请直接登录`；占用用户名注册 → **409** `用户名已被占用，请更换`

> 说明：R6 重置时设置的新登录密码未写入本仓库与文档（凭据红线），由会话内单独告知用户；旧密码已随重置失效。
