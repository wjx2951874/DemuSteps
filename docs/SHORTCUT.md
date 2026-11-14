# 快捷指令（iOS Shortcuts）方案

> 取代 2022 年版「运动刷步助手」那套：不再把 API 地址藏在飞书文档第 53 行、
> 不再用 ikey + pushplus 手工激活、不再在快捷指令里存 Zepp Life 账号密码。
> 新版快捷指令约 14 个 action，逻辑全在后端，**改功能不用动快捷指令、不用重发 iCloud 链接**。

## 一、接口契约（全部纯文本，方便快捷指令直接展示）

| 接口 | 鉴权 | 说明 |
|---|---|---|
| `GET /api/shortcut/status` | 无 | 服务状态 / 版本 / 公告，返回 JSON |
| `GET /api/shortcut/settings` | 令牌 | 账号设置：`id|名称|下限|上限`（可带 `account=id` 过滤） |
| `POST /api/shortcut/settings` | 令牌 | 保存随机区间 / 备注到服务端，网页与 APP 同源 |
| `GET /api/shortcut/me` | 令牌 | 余额 / 今日用量与额度 / 账号数 / 令牌到期（纯文本） |
| `GET /api/shortcut/logs` | 令牌 | 最近 N 条刷步记录，`limit=1~50`（纯文本） |
| `GET /api/shortcut/accounts` | token | 账号清单，每行 `id｜名称`，首行 `all｜全部账号` |
| `GET /api/shortcut/run` | token | 刷步，纯文本结果，首行以「成功」/「失败」开头 |
| `POST /api/shortcut/token` | Bearer JWT | 签发长期快捷指令令牌（网页用） |
| `GET /api/shortcut/token` | Bearer JWT | 列出已签发令牌 |
| `DELETE /api/shortcut/token/{id}` | Bearer JWT | 吊销令牌 |

`run` 参数：`token`（必填）、`account`（`all` 或 `1` 或 `1,2`）、`mode`（`fixed`/`random`）、`steps`（fixed 时必填，1000~98800）。

返回示例：

```
成功｜1/1 个账号已刷步｜余额 9
主号 成功：15000 步
```

```
失败｜0/1 个账号刷步失败｜余额 9
主号 失败：账号或密码错误
```

## 二、令牌从哪来

打开 `https://step.handemu.com/shortcut/` → 输入 Demu 账户邮箱和密码 → 生成令牌 → 复制。

- 令牌只存 sha256 摘要，数据库里看不到明文；
- 长期有效（不受 JWT 7 天限制），可随时在页面里吊销；
- 换了手机就再生成一条，旧的在列表里吊销即可。

## 三、快捷指令拼装清单（约 14 个动作，5 分钟）

> 在「快捷指令」App 新建，按下面顺序加。带「」的是动作名称，其余是字段值。
> 文本动作里插入变量：长按输入框 → 「插入变量」。

**① 登录并自动保存令牌（不用去网页复制）**

快捷指令内直接登录，一次性把邮箱+密码换成长期令牌，存到自己的文件里，之后不再问。

1. 「获取文件」→ 路径 `Shortcuts/DemuToken.txt`（iCloud Drive 里 Shortcuts 文件夹）
2. 「如果」→ 输入为 ①，条件「没有值」（文件不存在或为空才走登录）
3. 　「要求输入」→ 提示「Demu 邮箱」→ 「设定变量」`账号`
4. 　「要求输入」→ 提示「Demu 密码」（纯文本）→ 「设定变量」`密码`
5. 　「获取 URL 的内容」→ URL `https://step.handemu.com/api/shortcut/login`
　 　方法 `POST`；请求头加 `Content-Type: application/json`；
　 　请求体选 `JSON`，内容：`{"identifier":"〔账号〕","password":"〔密码〕"}`
　 　（返回纯文本：成功就是一串 `ds_` 令牌，失败是 `失败｜...`）
6. 　「存储文件」→ 把第 5 步结果存到 `Shortcuts/DemuToken.txt`（覆盖已存在）
7. 　「设定变量」`令牌` = 第 5 步结果
8. 「结束如果」；若文件本来就有值，「设定变量」`令牌` = 第 1 步结果

> 密码**不落盘**：只有令牌存进文件。令牌泄漏就在 `/shortcut/` 页面吊销重登。
> 第一次运行会弹两次输入；之后每次都直接跳过，不再问。

**①·补充：没有账号的人，在快捷指令里直接注册 + 绑号**

三个接口，全程不用开网页：

```
POST /api/shortcut/signup/send   {"email":"…"}                        → 成功｜验证码已发到邮箱
POST /api/shortcut/signup        {"email":"…","password":"…","username":"…","code":"123456"} → 返回 ds_ 令牌
POST /api/shortcut/bind?token=…  {"zepp_user":"…","zepp_password":"…","note":"主号"} → 成功｜已绑定 主号 / 账号ID=3｜余额 5
```

快捷指令里的顺序（接在「登录失败」分支后面）：

1. 「要求输入」邮箱 → 变量 `邮箱`
2. 「获取 URL 的内容」POST `/api/shortcut/signup/send`，JSON `{"email":"〔邮箱〕"}`
3. 「显示提醒」→ 提示「验证码已发到邮箱，去收一下」
4. 「要求输入」验证码（数字）→ `验证码`；「要求输入」密码 → `密码`；「要求输入」用户名 → `用户名`
5. 「获取 URL 的内容」POST `/api/shortcut/signup`，JSON 把四个变量填进去 → 得到 `ds_` 令牌
6. 「存储文件」`Shortcuts/DemuToken.txt`（覆盖）→ 设变量 `令牌`
7. 绑号： 「要求输入」Zepp Life 账号 / 密码 → POST `/api/shortcut/bind?token=〔令牌〕`
   JSON `{"zepp_user":"…","zepp_password":"…","note":"主号"}` → 首行「成功」，返回里的 `账号ID=` 直接拿去刷步

注意三点：

- 注册**必须邮箱验证码**（6 位，10 分钟内有效），所以新用户至少要弹 4 次输入；嫌烦就直接「打开 URL」跳到 `/shortcut/` 注册页，回来再跑一次自动登录
- 密码规则来自账户服务：**6-16 位，且至少包含大写字母、小写字母、数字、特殊符号中的两类**
- 新注册赠送 10 积分（绑 1 个号 5 + 5 天日费），所以首次绑号不会卡在余额

**①·备用（手动粘贴令牌，不想让快捷指令碰密码就用这个）**

1. 「文本」→ 粘贴你在 `/shortcut/` 拿到的令牌
2. 「设定变量」→ 变量名 `令牌`，输入为 ①

**② 服务状态闸门 + 取端点**

3. 「获取 URL 的内容」→ URL `https://step.handemu.com/api/shortcut/status`，方法 `GET`
   （**整个快捷指令里唯一写死的地址**，只当"总机号"用）
4. 「获取字典值」→ 获取 `service`，来自 ③
5. 「如果」→ 输入为 ④，条件「是」，值 `down`
6. 　「显示提醒」或「显示结果」→ 文本：服务维护中，请稍后再试
7. 　「停止此快捷指令」
8. 「结束如果」
8b. 「获取字典值」→ 获取 `run_url`，来自 ③ → 「设定变量」`刷步URL`
8c. 「获取字典值」→ 获取 `accounts_url`，来自 ③ → 「设定变量」`账号URL`

**③ 选账号**

9. 「获取 URL 的内容」→ URL：「文本」里写 变量 `账号URL` + `?token=` + 变量 `令牌`
10. 「从列表中选择」→ 输入为 ⑨，拆分方式「换行」→ 得到 `1｜主号` 这种字符串
11. 「拆分文本」→ 输入为 ⑩，分隔符 `|`；「从列表中获取项目」→ 第 1 项 → 变量 `账号ID`

**④ 选步数方式**

12. 「从菜单中选取」→ 选项：`随机步数` / `指定步数`
13. 指定步数分支：　「要求输入」→ 类型「数字」，提示「今天想刷多少步（1000~98800）」→ 变量 `步数`
    随机步数分支：　「文本」→ `random` → 变量 `模式`；指定分支里 `模式` 设为 `fixed`

**⑤ 刷步**

14. 「获取 URL 的内容」→ URL 用「文本」动作拼：
    变量 `刷步URL` + `?token=〔令牌〕&account=〔账号ID〕&mode=〔模式〕&steps=〔步数〕`
    方法 `GET`
15. 「显示结果」→ 输入为 ⑭

完成。建议再加：

- 「添加到主屏幕」或放到小组件，一步点开；
- 「自动化」里设"每天 22:00 运行"，替掉 App 的定时刷步；
- 「如果」判断结果文本包含「失败」时可加通知，成功就不打扰。

## 三·五、换域名怎么办（快捷指令零改动）

快捷指令只把 `https://step.handemu.com/api/shortcut/status` 当"总机号"，真正的 API 根地址由这个接口的
`endpoint` / `accounts_url` / `run_url` 下发（服务端读 `PUBLIC_BASE_URL`，没配就按转发头自动还原协议和主机）。

换域时按顺序做三步，用户端不用动：

1. 新域名先上 Caddy，`PUBLIC_BASE_URL` 改成新域并重启 backend —— 新请求立刻拿到新端点；
2. 旧域保留一条 308 跳到新域（`redir https://step.handemu.com{uri} permanent`）——
   iOS「获取 URL 的内容」会自动跟随重定向，写死旧域的快捷指令照旧能用；
3. 旧域彻底退役后再下线。真要换"总机号"本身，改一次快捷指令里的那一行即可（其余参数全是变量）。

> 想更省事：把总机号做成你自己的永久短域名（如 `d.handemu.com`），后端换几次都不影响它。

## 四、服务公告怎么改（不用发版）

服务器上 `data/shortcut_status.json`（后端每次请求实时读取）：

```json
{
  "service": "ok",
  "version": "0.6.9-beta",
  "notice": "",
  "update_url": "",
  "updated_at": "2026-11-13"
}
```

- `service`: `ok` 正常 / `degraded` 降级（能刷步但会附公告）/ `down` 维护（直接拦下并提示 notice）
- 改完立即生效，**不用重建镜像、不用动快捷指令**。

```bash
ssh root@<vps>
vi /root/demusteps/data/shortcut_status.json   # 改完即生效
```

## 五、部署

```bash
cd /root/demusteps            # 拉代码后
docker compose build backend && docker compose up -d backend
curl -s https://step.handemu.com/api/shortcut/status
```

新表 `shortcut_tokens` 由 `ensure_schema()` 里的 `create_all` 自动建，无需手工迁移。

## 六、老用户怎么迁

2022 版的 `ikey` / 激活码体系在这里彻底停用：快捷指令只认 Demu 账户令牌。

- 老用户按第三节重新拼一条快捷指令（或你直接发一条新的 iCloud 链接给他们）；
- 原激活码不做自动抵扣，若要补偿，用后端「兑换码」批量生成积分发给老用户（需你定额度和名单口径）；
- 老用户没有 Demu 账户的，先在 App / 网页注册，再绑 Zepp Life 账号，最后拿令牌。

## 版本号与公告怎么改（不需要 GitHub、不需要重建）

| 你要改的东西 | 改哪里 | 生效方式 |
|---|---|---|
| 快捷指令看到的版本号 / 公告 / 维护状态 | VPS 上 `data/shortcut_status.json` | 保存即生效（后端每次请求实时读文件） |
| 后端代码版本（发版记录） | git commit / 镜像 tag | 需重建镜像，与日常运营无关 |
| 快捷指令本体 | 用户手机上的动作 | 只有动作结构变了才需要动 |

一键命令（VPS 上已放在 `/root/demusteps/status.sh`）：

```bash
sh status.sh                          # 看当前
sh status.sh 0.7.0 "国庆期间照常服务"    # 改版本 + 公告（updated_at 自动写今天）
sh status.sh "" "" down                # 只标维护中（ok / degraded / down）
```

公告为空时，快捷指令的「版本公告」动作会退回文案库里的默认话术。


## 防滥用（2026-11-14 加）

| 机制 | 值 | 防的是什么 |
|---|---|---|
| 同账号冷却 | 30 秒 | 并发轰炸把 Zepp Life 号刷到风控；顺带挡住「连点把免费额度刷穿」 |
| 登录限速 | 每 IP 8 次 / 10 分钟 | 撞库 |
| 发验证码限速 | 每 IP 3 次 / 10 分钟 | 拿别人邮箱当靶子刷验证码、烧 SMTP 额度 |
| 令牌有效期 | 180 天 | 令牌被截图/日志泄露后永久可用 |
| 计费原子化 | `reserve_request()` 先原子计次+预扣，失败 `release_request()` 退款退次 | **并发绕过阶梯计费**：旧的两段式（预检→执行→结算）会被并发读同一 count，导致 26~100 次那档的 2 积分只扣一次 |

计费仍然只在服务端判定，客户端改不了积分；能拿到的最多是「合法额度内多刷几次」，超额一律先扣费后执行。


## 新用户主流程（2026-11-14 定稿）

```
跑一次
└ GET /status（第一步）→ service≠ok 就提示维护并停止；再看 updated_at 是否变化 → 弹公告
└ 令牌空 → 登录 / 注册菜单 → 拿 token 存文件
└ GET /accounts  → 变量「账号清单」
     包含「失败」？ ── 是 → 输 Zepp Life 账号密码 → POST /bind（扣 5 积分）
                  └─ 否 → 跳过
└ GET /run（随机范围读服务端存的 random_min/max）
```

- 绑号与刷步**同一次运行连着走**，不需要跑第二遍。
- 没号的人会被闸门挡住，只看到绑号输入；有号的人直接刷。
- 随机范围不在快捷指令里现填，统一存 `ZeppAccount.random_min/max`，网页端账号卡片、APP 刷步页、快捷指令 `/settings` 三处读同一张表。
