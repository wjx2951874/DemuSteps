# Demu 法律文本说明

本目录保留法律文本的归档版本；**线上唯一生效源是 `backend/app/legal_docs.json`**。

## 唯一数据源

`backend/app/legal_docs.json` 同时供以下入口读取：

- 网页端登录/注册页的《Demu 统一账户服务协议》《隐私政策》
- 网页端法律页面 `/legal/account`、`/legal/steps`、`/legal/privacy`
- 安卓端登录页的协议弹窗（WebView 加载同一法律页面）
- API `/api/legal/{slug}`

因此修改法律文本时，只需要改 `backend/app/legal_docs.json` 这一处。网页端、安卓端和法律页面会读取同一版本。

## 不缓存

- 后端对 `/api/legal/*`、`/legal/*` 返回 `Cache-Control: no-store, no-cache, must-revalidate, max-age=0`。
- Caddy 对 `/legal`、`/legal/*`、`/api/legal`、`/api/legal/*` 强制 `no-store`。
- 网页端 `fetch` 使用 `cache: "no-store"` 并附加时间戳。
- 安卓 WebView 使用 `LOAD_NO_CACHE`，加载时附加时间戳，并在关闭时销毁 WebView。

## 三份文本

- `account`：《Demu 统一账户服务协议》。只规定账户注册、登录、账户安全、资料、通知、注销等账户通用事项；不规定刷步、积分、赞赏记录、服务期限或项目售后。
- `steps`：《Demu 刷步服务协议》。规定刷步功能、档位、积分、赞赏记录、服务期限、赞赏款退还、第三方接口依赖和第三方平台风险。与统一账户协议并列适用，不是其附件、补充协议或专项协议。
- `privacy`：《Demu 隐私政策》。适用于统一账户及 Demu 各项目，说明收集范围、处理目的、敏感个人信息、第三方共享、保存期限、用户权利和未成年人保护。

## 归档文件

- `Demu账户服务协议_V1.0_草案.docx`
- `DemuStep数据服务协议_V1.0_草案.docx`

以上 docx 仅作归档和线下审阅使用，不是线上客户端的读取来源。线上以 `backend/app/legal_docs.json` 为准。

## 更新流程

1. 修改 `backend/app/legal_docs.json` 中对应 `documents.<slug>.body`。
2. 更新顶层 `version` 和 `effective_date`。
3. 部署后端（或重启后端进程）。
4. 网页端与安卓端无需发版；重新打开法律页面即可看到新版本。

## 发布前仍需确认

1. 生效日期已写为 2026 年 11 月 29 日；如实际上线日期不同，修改 JSON 顶层 `effective_date` 及正文对应日期。
2. 项目负责人署名：线上协议不展示签字占位，保留“Demu 个人项目”口径。
3. 客服渠道：统一为 `support@handemu.com`。
4. 争议管辖：当前采用“有管辖权的人民法院”的稳妥写法。
5. 赞赏款退还：当前采用“已交付虚拟服务不退还赞赏款，平台未交付、重复扣减等例外可退”的写法；正式上线前建议由执业律师结合实际业务流程复核格式条款、未成年人保护、赞赏款退还和第三方平台风险。
