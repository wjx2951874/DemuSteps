# 快捷指令（iOS Shortcuts）方案

> 取代 2022 年版「运动刷步助手」那套：不再把 API 地址藏在飞书文档里、不再用 ikey + pushplus 手工激活、
> 不在快捷指令里存 Zepp Life 账号密码。逻辑全在后端，**改功能不用重发指令**。
>
> 指令规格文件：`docs/shortcut/demu-steps.json`（shortcut-forge 格式）；未签名产物：`docs/shortcut/demu-steps.unsigned.shortcut`。
> 在 iPhone 上手动照着拖动作的拼接步骤：`docs/shortcut/BUILD-GUIDE.md`。

## 一、能力分层

**指令内完成（轻交互、可脚本化）**

- 登录换长期令牌
- 选账号、选随机/指定步数、刷步
- 账户概览（余额/今日用量/账号数/令牌到期）
- 刷步记录、每日战报
- 兑换码入账

**引导跳网页（交互重、要切 App、要输 Zepp 密码/付款/对账）**

- 注册 Demu 账户（邮箱收验证码）
- 绑定/换绑 Zepp Life 账号
- 充值付款、订单号登记、积分流水核对

网页入口：`https://step.handemu.com/`；令牌管理：`https://step.handemu.com/shortcut/`。

## 二、接口契约（前缀 `/api/shortcut`，除网页令牌接口外返回纯文本）

### 2.1 免鉴权

| 接口 | 方法 | 入参 | 返回 |
|---|---|---|---|
| `/status` | GET | 无 | JSON：`service`/`version`/`notice`/`endpoint`/`accounts_url`/`run_url`/`min_steps`/`max_steps` |
| `/signup/send` | POST | JSON `{email}` | 纯文本：验证码已发送，10 分钟内有效 |
| `/signup` | POST | JSON `{email,password,username,code}` | 纯文本：长期令牌（注册成功自动登录换令牌） |

### 2.2 令牌鉴权（`?token=` 或 `Authorization: Bearer`）

| 接口 | 方法 | 入参 | 返回 |
|---|---|---|---|
| `/login` | POST | JSON `{identifier,password,label?}` | 纯文本长期令牌；失败首行 `[失败]` |
| `/accounts` | GET | `token` | 每行 `id｜名称`，首行 `all｜全部账号` |
| `/settings` | GET | `token`，可选 `account=id` | 每行 `id｜名称｜下限｜上限` |
| `/settings` | POST | `token` + `account_id`/`account`，可选 `random_min,random_max,note` | 纯文本保存结果 |
| `/run` | GET | `token`,`account`（`all`/`id`/`1,2`）,`mode`（`fixed`/`random`）,`steps`（fixed 必填，1000~98800） | 纯文本结果，首行 `[成功]`/`[失败]` |
| `/me` | GET | `token` | 余额、今日用量、账号数、令牌到期 |
| `/logs` | GET | `token`,`limit=1~50`（默认 10） | 最近 N 条刷步记录 |
| `/bind` | POST | `token` + `zepp_user,zepp_password,note?`，可选 `random_min,random_max` | 纯文本：成功带 `账号ID=`；扣 5 积分 |
| `/redeem` | POST | `token` + `code` | 纯文本入账结果与新余额 |
| `/recharge` | GET | `token` | 充值地址 + 绑定码/掩码邮箱 |
| `/order` | POST | `token` + `order_no` | 订单登记对账结果 |
| `/digest` | GET | `token` | 昨日战绩 + 今日剩余额度/余额 |

### 2.3 网页令牌管理（Bearer JWT，不给快捷指令用）

| 接口 | 方法 | 说明 |
|---|---|---|
| `/token` | POST | 签发一条长期令牌，可选 `label`（设备/指令标签）；返回 `{token,label,created_at}` |
| `/token` | GET | 列出当前账户已签发的快捷指令令牌（标签、创建时间、最近使用时间） |
| `/token/{id}` | DELETE | 吊销一条令牌（吊销后立刻失效，远程抹掉） |

### 2.4 参数与规则

- 步数范围：**1000 ~ 98800**；固定模式必须带 `steps`，随机模式不需要。
- 随机区间默认 `18000 ~ 25000`，存服务端账号记录，网页/APP/指令三处同源。
- 鉴权两种写法都行：`?token=xxx`（指令最省动作）或 `Authorization: Bearer xxx`。
- 写接口同时接受 JSON 体、表单体、URL 参数；密码不要放 URL（会进访问日志）。
- 令牌**长期有效**，不设过期；数据库只存 sha256 摘要，看不到明文。唯一失效方式是在网页端吊销。

### 2.5 返回示例

```
[成功]
2/2 个账号刷步完成，余额 27 积分
主号 23,690 步
小号 18,200 步
```

```
[失败]
0/2 个账号刷步失败，余额 27 积分，本次未扣费
主号：Zepp Life 登录失败
```

### 2.6 常见错误对照

| 返回首行 | 原因 | 处理 |
|---|---|---|
| `[失败] 请求未携带令牌` | 没传 token | 检查 `?token=` 或变量是否为空 |
| `[失败] 令牌无效/已吊销` | 令牌错/被吊销 | 重新登录，或到 `/shortcut/` 重新获取 |
| `[失败] 服务维护中` | `status.service=down` | 等公告恢复 |
| `[失败] mode 仅支持 fixed 与 random` | 模式拼错 | 固定写 `fixed`/`random` |
| `[失败] 固定模式缺少 steps` | fixed 没带步数 | 补 `&steps=` |
| `[失败] 步数必须在 1000 ~ 98800 之间` | 越界 | 按范围输入 |
| `[失败] 未匹配到账号` | account 传了不存在的 id | 先拉 `/accounts` 看 id |
| `[失败] Zepp Life 验证失败` | Zepp 账号/密码不对 | 核对后在网页重新绑定 |
| `[失败] 账号或密码错误` | Demu 登录失败 | 核对邮箱/密码 |
| `[失败] 该 Zepp 账号已绑定在另一个 Demu 账户` | 换绑归属冲突 | 登录原账户，或在网页消耗 10 积分强制换绑 |

## 三、指令规格（docs/shortcut/demu-steps.json）

主菜单动作链（与生成产物一致）：

1. **登录**：输入邮箱/用户名 + 密码 → POST `/login` 取令牌；返回含 `[失败]` 就提示并退出。
2. **主菜单**：
   - **刷步**：GET `/accounts` → 换行拆分 → 列表选号 → 竖线拆分 → 取首项为账号 ID → 选随机/指定步数 → GET `/run` → 显示结果。
   - **账户概览**：GET `/me` → 显示。
   - **刷步记录**：GET `/logs?limit=10` → 显示。
   - **每日战报**：GET `/digest` → 显示。
   - **兑换码**：输入码 → POST `/redeem` → 显示。
   - **绑定账号 / 充值 / 订单**：打开网页 `https://step.handemu.com/`。

### 3.1 本地构建与校验（Linux 任何系统）

```bash
# 安装 shortcut-forge（隔离 venv）
python3 -m venv /tmp/forge-venv && /tmp/forge-venv/bin/pip install -q shortcut-forge

# 由 spec 生成未签名 .shortcut
/tmp/forge-venv/bin/shortcut-forge build docs/shortcut/demu-steps.json \
  -o docs/shortcut/demu-steps.unsigned.shortcut

# 校验（0 errors）
/tmp/forge-venv/bin/shortcut-forge lint docs/shortcut/demu-steps.unsigned.shortcut
```

> lint 的 SF014 警告（"每次运行都请求、未做日缓存"）针对配置类动作；刷步/概览/记录本就应实时请求，**不需要缓存**，该警告可忽略。

### 3.2 签名与分发（必须 macOS）

iOS 15 起，导入的指令必须是 Apple 签名归档（文件头 `AEA1`）；未签名 plist 仅 Mac 可导入，**iOS 拒绝**。签名只能在 macOS 完成：

```bash
# 在 Mac 上（shortcut-forge 封装）
shortcut-forge build docs/shortcut/demu-steps.json --sign

# 或系统命令
shortcuts sign --mode anyone \
  -i docs/shortcut/demu-steps.unsigned.shortcut \
  -o DemuSteps.signed.shortcut
```

- `anyone`：任何设备可导入；`people-who-know-me`：仅通讯录联系人。
- iCloud 链接（`icloud.com/shortcuts/…`）只能在 iPhone/Mac 的 App 内分享生成，**不能服务端程序化生成或更新**。
- 签名时 Apple 会收副本校验；远程云 runner（无头）没有登录态、签名器也不认手写产物，闭环不成立。

## 四、令牌跨次持久化（文件缓存）

当前 spec 内令牌只在本次运行内有效。要做到"首次登录后不再问密码"，用 iCloud Drive 文件缓存令牌（iOS 15 可用；iOS 27 也可改用 Stored Content）。

文件路径：`Shortcuts/DemuToken.txt`。相关动作（raw 兜底，参数以真机实测为准）：

| 环节 | 动作标识符 | 关键参数 |
|---|---|---|
| 读取文件 | `is.workflow.actions.documentpicker.open` | `WFFileStorageService="iCloud Drive"`、`WFShowFilePicker=false`、`WFGetFilePath="Shortcuts/DemuToken.txt"`、`WFFileErrorIfNotFound=false` |
| 保存文件 | `is.workflow.actions.documentpicker.save` | `WFFileStorageService="iCloud Drive"`、`WFAskWhereToSave=false`、`WFFileDestinationPath="Shortcuts/DemuToken.txt"`、`WFSaveFileOverwrite=true` |

> 待真机核对：读取文件内容的动作标识符、文件输出到文本的接线；首跑在 Mac/iPhone 上导入后按提示调整。令牌失效时删掉 `DemuToken.txt` 重登即可。

## 五、注册 / 绑号 / 充值为什么留在网页

- **注册**：必须邮箱 6 位验证码（10 分钟有效）。iOS 15 切到邮件收码时指令会被挂起，存在状态丢失风险；指令内注册至少要弹 4 次输入。留网页一次完成更稳。
- **绑号**：要先向 Zepp Life 验证账号密码，失败直接不扣费；绑 1 个号扣 5 积分。网页表单校验提示更完整。
- **充值/订单**：走爱发电付款、订单号对账，网页内完成；指令只提供 `/recharge`、`/order` 备用接口。

后端注册链路本身已就绪（`/signup/send`、`/signup`）：若后续要在指令内做注册，按第三节菜单结构加一个分支，复用登录段的取令牌流程即可。

## 六、换域名怎么办（指令零改动）

指令只把 `https://step.handemu.com/api/shortcut/status` 当"总机号"，真正的 API 根地址由 `endpoint`/`accounts_url`/`run_url` 下发（服务端读 `PUBLIC_BASE_URL`，没配就按转发头自动还原协议和主机）。

1. 新域名先上 Caddy，`PUBLIC_BASE_URL` 改成新域并重启 backend；
2. 旧域保留一条 308 跳到新域（iOS「获取 URL 的内容」自动跟随重定向）；
3. 旧域彻底退役后再下线。真要换"总机号"本身，改指令里那一行即可。

## 七、服务公告（不用发版）

服务器 `data/shortcut_status.json`（后端每次请求实时读取）：

```json
{
  "service": "ok",
  "version": "0.6.9-beta",
  "notice": "",
  "update_url": "",
  "updated_at": "2026-11-13"
}
```

- `service`：`ok` 正常 / `degraded` 降级（能刷步但附公告）/ `down` 维护（拦下并提示 notice）。
- 改完立即生效，不用重建镜像、不用动指令。

VPS 一键命令（`/root/demusteps/status.sh`）：

```bash
sh status.sh                          # 看当前
sh status.sh 0.7.0 "国庆期间照常服务"    # 改版本 + 公告
sh status.sh "" "" down                # 只标维护中
```

## 八、部署

```bash
cd /root/demusteps
docker compose build backend && docker compose up -d backend
curl -s https://step.handemu.com/api/shortcut/status
```

新表 `shortcut_tokens` 由 `ensure_schema()` 的 `create_all` 自动建，无需手工迁移。

## 九、防滥用

| 机制 | 值 | 防的是什么 |
|---|---|---|
| 同账号冷却 | 30 秒 | 并发轰炸把 Zepp 号刷到风控；挡住连点刷穿免费额度 |
| 登录限速 | 每 IP 8 次 / 10 分钟 | 撞库 |
| 发验证码限速 | 每 IP 3 次 / 10 分钟 | 刷别人邮箱、烧 SMTP 额度 |
| 令牌吊销 | 网页端可随时吊销，吊销后立即失效 | 令牌泄露、换设备后及时作废；令牌本身长期有效 |
| 计费原子化 | `reserve_request()` 先原子计次预扣，失败 `release_request()` 退款退次 | 并发绕过阶梯计费 |

计费只在服务端判定，客户端改不了积分；超额一律先扣费后执行。

## 十、老用户迁移

2022 版 `ikey`/激活码体系彻底停用，指令只认 Demu 账户令牌。

- 老用户按第三节重新生成指令（或由你发新的 iCloud 链接）；
- 原激活码不自动抵扣，补偿用后端「兑换码」批量生成积分（额度和名单口径另定）；
- 没有 Demu 账户的，先在 App/网页注册，绑 Zepp Life 号，再拿令牌。
