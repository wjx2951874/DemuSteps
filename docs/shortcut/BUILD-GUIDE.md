# DemuSteps 快捷指令 · 手动拼接手册（iOS 15+）

> 这份是给人照着在「快捷指令」App 里一步步拖动作的说明书。机器读的规格在 `demu-steps.json`；
> 后端接口契约在 `../SHORTCUT.md`。本手册在原 spec 基础上，把后端已就绪、旧指令还没接进来的
> **注册、绑号、改随机区间、充值、订单登记** 分支一并列出，可按需挂进主菜单。
>
> 接口基址：`https://step.handemu.com/api/shortcut`，除注册/登录外，调用都在 URL 上带 `?token=令牌`。
> 返回全部是纯文本：成功首行 `[成功]`，失败首行 `[失败]`，用「包含」判断即可，不用解析 JSON。

## 0. 前置条件（先在网页/App 做好）

1. 已有 Demu 账户（邮箱 + 密码），并在网页 `https://step.handemu.com/` 绑定好 Zepp Life 账号。
2. 想在指令里直接登录：记住 Demu 邮箱/用户名和密码。
3. 不想在指令里输密码：先登录网页，到 `https://step.handemu.com/shortcut/` 签发一条令牌，
   复制下来备用（令牌长期有效，可在该页远程吊销）。

> 步数范围 **1000 ~ 98800**；随机默认区间 **18000 ~ 25000**；每个账号每日免费 25 次。

## 1. 新建指令

1. 打开「快捷指令」→ 右上角 `+` 新建。
2. 顶部名称改为 `DemuSteps`；点图标可换颜色（蓝）和符号。
3. 下面所有动作按顺序添加；动作左侧可拖动排序，顺序错了会取不到变量。

## 2. 第一段：拿到令牌（二选一）

### 方式 A：指令内账号密码登录（推荐，省得去网页复制）

| 序号 | 动作（App 内名称） | 怎么填 | 输出变量 |
|---|---|---|---|
| A1 | 询问输入 | 提示「Demu 邮箱或用户名」，类型 文本 | `ident` |
| A2 | 询问输入 | 提示「Demu 密码」，类型 文本（密码可不开“隐藏输入”） | `password` |
| A3 | 获取 URL 的内容 | URL：`https://step.handemu.com/api/shortcut/login`；方法 **POST**；请求体 **JSON**，字典键 `identifier`=插 `ident`，`password`=插 `password`，`label` 填文本 `iPhone 快捷指令` | `token` |
| A4 | 如果 | 输入 `token`，条件 **包含**，文本 `[失败]`；条件内加「显示结果」插 `token`，再加「停止此操作」 | — |

> 返回成功时 `token` 就是一串令牌纯文本；失败时首行带 `[失败]`，A4 拦下并退出。

### 方式 B：直接用网页签发的令牌（不存密码）

- 在登录方式菜单选「粘贴已有令牌」：加一个「询问输入」动作，提示「粘贴从 step.handemu.com/shortcut/ 复制的令牌」，类型文本，输出变量 `token`。
- 粘贴时把首尾空格、换行删掉；后续所有分支直接用 `token` 即可。令牌失效后到 `/shortcut/` 重新复制一条。

## 3. 第二段：主菜单

加「从列表中选择」，提示「选择功能」，列表选项（主菜单条目，对应下面各分支）：

```
刷步
账户概览
刷步记录
每日战报
兑换码
修改随机区间
绑定 Zepp 账号
充值 / 订单
绑定账号 / 充值 / 订单（跳网页）
```

> 下面每个分支都用一个「如果」或菜单分组包住：当选中对应条目时执行该段动作。

### 3.1 刷步（主功能）

| 序号 | 动作 | 怎么填 | 变量 |
|---|---|---|---|
| 1 | 获取 URL 的内容 | GET `https://step.handemu.com/api/shortcut/accounts?token={{token}}` | `accText` |
| 2 | 拆分文本 | 文本 `accText`，分隔符 **换行** | `accLines`（列表） |
| 3 | 从列表中选择 | 列表 `accLines`，提示「选择账号」 | `picked` |
| 4 | 拆分文本 | 文本 `picked`，分隔符 **其他字符**，填 `|` | `accParts` |
| 5 | 从列表获取项目 | 列表 `accParts`，取 **第一项** | `accountId` |
| 6 | 从列表中选择 | 提示「步数方式」，选项 `随机步数` / `指定步数` | `modePick` |

**随机步数** 分支：

- 获取 URL 的内容：GET
  `https://step.handemu.com/api/shortcut/run?token={{token}}&account={{accountId}}&mode=random`
  → 显示结果插返回值。

**指定步数** 分支：

1. 询问输入：提示「步数（1000~98800）」，类型 **数字** → `steps`
2. 获取 URL 的内容：GET
  `https://step.handemu.com/api/shortcut/run?token={{token}}&account={{accountId}}&mode=fixed&steps={{steps}}`
  → 显示结果。

> 账号列表首行固定 `all|全部账号`；选它时 `accountId=all`，后端会给本账户所有号一起刷。

### 3.2 账户概览

- 获取 URL 的内容：GET `https://step.handemu.com/api/shortcut/me?token={{token}}` → 显示结果。
- 返回余额、账号数、今日次数/消耗、各账号剩余、令牌到期时间。

### 3.3 刷步记录

- 获取 URL 的内容：GET `https://step.handemu.com/api/shortcut/logs?token={{token}}&limit=10` → 显示结果。
- `limit` 可改 1~50。

### 3.4 每日战报

- 获取 URL 的内容：GET `https://step.handemu.com/api/shortcut/digest?token={{token}}` → 显示结果。
- 适合挂「定时自动化」每天早上跑一次看昨日战绩和今日额度。

### 3.5 兑换码

| 序号 | 动作 | 怎么填 |
|---|---|---|
| 1 | 询问输入 | 提示「兑换码」，文本 → `code` |
| 2 | 获取 URL 的内容 | POST `https://step.handemu.com/api/shortcut/redeem`；请求体 JSON：`token`=`{{token}}`，`code`=`{{code}}` |
| 3 | 显示结果 | 插返回值（含新余额） |

### 3.6 修改随机区间（新增，旧 spec 未接）

改的是服务端账号记录，网页和 App 立刻同步同一份。

| 序号 | 动作 | 怎么填 | 变量 |
|---|---|---|---|
| 1 | 获取 URL 的内容 | GET `https://step.handemu.com/api/shortcut/settings?token={{token}}` | `setText` |
| 2 | 拆分文本 | 换行 | `setLines` |
| 3 | 从列表中选择 | 提示「选账号」 | `setPicked` |
| 4 | 拆分文本 | 分隔符 `|` | `setParts` |
| 5 | 从列表获取项目 | 第一项 | `setAccountId` |
| 6 | 询问输入 | 提示「随机下限（1000~98800）」，数字 | `rMin` |
| 7 | 询问输入 | 提示「随机上限（1000~98800）」，数字 | `rMax` |
| 8 | 获取 URL 的内容 | POST `https://step.handemu.com/api/shortcut/settings`；JSON：`token`=`{{token}}`，`account_id`=`{{setAccountId}}`，`random_min`=`{{rMin}}`，`random_max`=`{{rMax}}` | `setRes` |
| 9 | 显示结果 | `setRes` | — |

> 列表每行格式 `id|名称|下限|上限`。下限不能大于上限，越界后端会返回 `[失败]`。

### 3.7 绑定 Zepp Life 账号（新增，备用；扣 5 积分）

| 序号 | 动作 | 怎么填 | 变量 |
|---|---|---|---|
| 1 | 询问输入 | Zepp Life 账号（手机号/邮箱） | `zeppUser` |
| 2 | 询问输入 | Zepp Life 密码 | `zeppPwd` |
| 3 | 询问输入 | 备注名（可留空） | `note` |
| 4 | 获取 URL 的内容 | POST `https://step.handemu.com/api/shortcut/bind`；JSON：`token`=`{{token}}`，`zepp_user`=`{{zeppUser}}`，`zepp_password`=`{{zeppPwd}}`，`note`=`{{note}}` | `bindRes` |
| 5 | 显示结果 | `bindRes` | — |

> 绑定前后端会先验证 Zepp 凭据，失败不扣费；一个 Zepp 号只能绑在一个 Demu 账户下，
> 被别的账户占了需在网页消耗 10 积分强制换绑。**密码只走请求体，不要拼进 URL。**

### 3.8 充值 / 订单登记（新增，备用）

**查充值方式**：GET `https://step.handemu.com/api/shortcut/recharge?token={{token}}` → 显示结果，
里面有爱发电地址、绑定码/掩码邮箱、当前余额。

**登记订单号**：

| 序号 | 动作 | 怎么填 | 变量 |
|---|---|---|---|
| 1 | 询问输入 | 爱发电订单号（至少 10 位） | `orderNo` |
| 2 | 获取 URL 的内容 | POST `https://step.handemu.com/api/shortcut/order`；JSON：`token`=`{{token}}`，`order_no`=`{{orderNo}}` | `orderRes` |
| 3 | 显示结果 | `orderRes` | — |

### 3.9 注册 Demu 账户（新增，备用；建议仍走网页）

> 注册要收邮箱 6 位验证码，iOS 切到邮件 App 时指令会被挂起，存在状态丢失风险；
> 下面链路能跑通，但新用户优先在网页一次完成。

1. 询问邮箱 → `email`；POST `/signup/send`，JSON `{email}` → 显示「验证码已发送」。
2. 依次询问：6 位验证码 `code`、用户名 `username`（4–16 位小写字母/数字/下划线）、密码 `password`。
3. POST `https://step.handemu.com/api/shortcut/signup`，JSON
   `{email, password, username, code}` → 返回值直接就是长期令牌，存为 `token`。
4. 返回含 `[失败]` 就显示并停止；成功后可继续进主菜单。

### 3.10 跳网页（重交互功能）

- 绑定/换绑 Zepp、付款、订单对账等在网页更稳：加「打开 URL」`https://step.handemu.com/`。

## 4. 进阶：令牌存 iCloud 文件，下次不再问密码

当前上面的 `token` 只在本次运行内有效。要做到首次登录后免重登：

1. **首跑登录成功后**（方式 A 的 A3 之后），加「存储到文件」：
   - 位置：iCloud Drive → `Shortcuts/`；文件名 `DemuToken.txt`；覆盖写入打开。
   - 存入内容：`token`。
2. **每次运行最前面**加「从文件读取」：路径 `Shortcuts/DemuToken.txt`，找不到文件不报错 → `savedToken`。
3. 加「如果」：`savedToken` **不为空** 且 **不包含** `[失败]` → 直接把 `savedToken` 设为 `token`，跳过登录段；
   否则走第 2 节登录流程，成功后再覆盖写文件。
4. 令牌失效（返回 `[失败] 令牌无效/已吊销`）时，删掉 `DemuToken.txt` 重跑即可。

> 文件存取的具体动作标识符在不同 iOS 小版本略有差异，首跑在真机上按提示接好即可；
> 后端对存进来的报错文本（含中文/全角符号）会粗筛拦下，不会被当成令牌。

## 5. 接口速查

| 用途 | 方法 | 路径 | 关键参数 |
|---|---|---|---|
| 服务状态/公告 | GET | `/status` | 无鉴权 |
| 登录换令牌 | POST | `/login` | `identifier,password,label?` |
| 账号列表 | GET | `/accounts` | `token` |
| 查看设置 | GET | `/settings` | `token,account?` |
| 保存设置 | POST | `/settings` | `token,account_id,random_min?,random_max?,note?` |
| 刷步 | GET | `/run` | `token,account,mode=fixed\|random,steps?` |
| 账户概览 | GET | `/me` | `token` |
| 刷步记录 | GET | `/logs` | `token,limit` |
| 绑号 | POST | `/bind` | `token,zepp_user,zepp_password,note?` |
| 兑换码 | POST | `/redeem` | `token,code` |
| 充值引导 | GET | `/recharge` | `token` |
| 订单登记 | POST | `/order` | `token,order_no` |
| 每日战报 | GET | `/digest` | `token` |
| 发注册验证码 | POST | `/signup/send` | `email` |
| 注册 | POST | `/signup` | `email,password,username,code` |

鉴权两种写法都行：URL 上 `?token=xxx`（最省动作），或请求头 `Authorization: Bearer xxx`。
写接口同时认 JSON 体、表单体、URL 参数；**密码不要放 URL**（会进访问日志）。

## 6. 调试与常见报错

- 接口默认返回 HTTP 200（含失败），不要靠状态码判断成败，看返回首行是否 `[失败]`。
- 看不到中文原因：检查「获取 URL 的内容」是否把错误也接进了显示动作；失败文本全在返回体里。
- `令牌无效/已吊销`：重新登录，或到 `/shortcut/` 重发令牌。
- `未匹配到账号`：先跑 `/accounts` 看可用 id，别手填。
- `Zepp Life 验证失败`：Zepp 账号/密码不对，回网页重新绑定。
- `固定模式缺少 steps`：fixed 必须带步数；random 不需要。
- 同账号 30 秒内重复刷会提示冷却，属正常风控。

## 7. 关于签名与分发（Linux 出不了成品）

iOS 15 起导入的指令必须是 Apple 签名归档（文件头 `AEA1`）。Linux 侧 `shortcut-forge` 只能生成
未签名包（`demu-steps.unsigned.shortcut`），签名必须在一台登录过 Apple ID 的 Mac 上跑
`shortcuts sign --mode anyone`。iCloud 分享链接只能在设备上的 App 内生成，服务端程序化创建不了。
手动在 iPhone 上拼好后，可直接在本机运行；要发给别人，在 App 内「分享 → 拷贝 iCloud 链接」。
