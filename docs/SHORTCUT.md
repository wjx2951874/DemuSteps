# 快捷指令（iOS Shortcuts）方案

> 取代 2022 年版「运动刷步助手」那套：不再把 API 地址藏在飞书文档第 53 行、
> 不再用 ikey + pushplus 手工激活、不再在捷径里存 Zepp 账号密码。
> 新版捷径约 14 个 action，逻辑全在后端，**改功能不用动捷径、不用重发 iCloud 链接**。

## 一、接口契约（全部纯文本，方便捷径直接展示）

| 接口 | 鉴权 | 说明 |
|---|---|---|
| `GET /api/shortcut/status` | 无 | 服务状态 / 版本 / 公告，返回 JSON |
| `GET /api/shortcut/accounts` | token | 账号清单，每行 `id｜名称`，首行 `all｜全部账号` |
| `GET /api/shortcut/run` | token | 刷步，纯文本结果，首行以「成功」/「失败」开头 |
| `POST /api/shortcut/token` | Bearer JWT | 签发长期捷径令牌（网页用） |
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

## 三、捷径拼装清单（约 14 个动作，5 分钟）

> 在「快捷指令」App 新建，按下面顺序加。带「」的是动作名称，其余是字段值。
> 文本动作里插入变量：长按输入框 → 「插入变量」。

**① 令牌**

1. 「文本」→ 内容粘贴你在 `/shortcut/` 拿到的令牌
2. 「设定变量」→ 变量名 `令牌`，输入为 ①

**② 服务状态闸门**

3. 「获取 URL 的内容」→ URL `https://step.handemu.com/api/shortcut/status`，方法 `GET`
4. 「获取字典值」→ 获取 `service`，来自 ③
5. 「如果」→ 输入为 ④，条件「是」，值 `down`
6. 　「显示提醒」或「显示结果」→ 文本：服务维护中，请稍后再试
7. 　「停止此快捷指令」
8. 「结束如果」

**③ 选账号**

9. 「获取 URL 的内容」→ URL：`文本` 动作里写
   `https://step.handemu.com/api/shortcut/accounts?token=` + 变量 `令牌`
10. 「从列表中选择」→ 输入为 ⑨，拆分方式「换行」→ 得到 `1｜主号` 这种字符串
11. 「拆分文本」→ 输入为 ⑩，分隔符 `|`；「从列表中获取项目」→ 第 1 项 → 变量 `账号ID`

**④ 选步数方式**

12. 「从菜单中选取」→ 选项：`随机步数` / `指定步数`
13. 指定步数分支：　「要求输入」→ 类型「数字」，提示「今天想刷多少步（1000~98800）」→ 变量 `步数`
    随机步数分支：　「文本」→ `random` → 变量 `模式`；指定分支里 `模式` 设为 `fixed`

**⑤ 刷步**

14. 「获取 URL 的内容」→ URL 用「文本」动作拼：
    `https://step.handemu.com/api/shortcut/run?token=〔令牌〕&account=〔账号ID〕&mode=〔模式〕&steps=〔步数〕`
    方法 `GET`
15. 「显示结果」→ 输入为 ⑭

完成。建议再加：

- 「添加到主屏幕」或放到小组件，一步点开；
- 「自动化」里设"每天 22:00 运行"，替掉 App 的定时刷步；
- 「如果」判断结果文本包含「失败」时可加通知，成功就不打扰。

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
- 改完立即生效，**不用重建镜像、不用动捷径**。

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

2022 版的 `ikey` / 激活码体系在这里彻底停用：捷径只认 Demu 账户令牌。

- 老用户按第三节重新拼一条捷径（或你直接发一条新的 iCloud 链接给他们）；
- 原激活码不做自动抵扣，若要补偿，用后端「兑换码」批量生成积分发给老用户（需你定额度和名单口径）；
- 老用户没有 Demu 账户的，先在 App / 网页注册，再绑 Zepp 账号，最后拿令牌。
