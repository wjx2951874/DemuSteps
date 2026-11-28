# 远程配置（Remote Config）

> 目的：**不发版**就能改规则、改文案、开关功能。这是「用户不更新客户端，功能也能从无到有 / 从有到无」的实现方式。

## 三层

| 层 | 作用 | 例子 |
| --- | --- | --- |
| `params` | 规则数值，服务端**真正按它计算**（不是只改文案） | 试用积分、绑定费、日费、免费次数、充值换算、套餐价目 |
| `flags` | 功能开关 / 灰度，客户端按解析后的布尔决定入口显隐 | `admin_archive`（后台「用户档案」入口）、`home_notice`（首页公告条） |
| `texts` | 公告、提示文案 | `home_notice` 文本 |

## 接口

- `GET /api/app/config?ver=<versionCode>`（token 可选）
  - 不带 token：全量规则 + 未登录视角的 flags（只受 `percent` 影响）
  - 带 token：flags 按「版本区间 + 白名单用户 + 稳定分桶」解析成布尔
  - 返回 `{revision, updated_at, params, flags, flag_notes, texts}`
- `GET /api/admin/remote-config`（管理员）：完整文档 + 默认值 + 字段中文名
- `POST /api/admin/remote-config`（**仅超级管理员**）
  - 只传要改的键，服务端合并 + 校验：`{"params": {...}, "flags": {...}, "texts": {...}}`
  - `{"reset": true}` 恢复出厂默认

## 生效机制

1. `app/remote_config.py` 把库里的参数写回各模块的模块级常量（`billing` / `afdian` / `trial_guard` / 路由里复制的副本），
   因为历史代码大量 `from app.billing import DAILY_FEE`，直接改名会牵一发动全身。
2. `main.py` 的中间件对 `/api/*` 做 60 秒 TTL 刷新：**后台保存后，最迟一分钟内线上就按新规则算钱**。
3. 保存接口本身会立刻 `sync()`，所以「改完立刻生效」是成立的，60 秒只是兜底。

## 客户端

`data/RemoteConfig.kt`：

- 冷启动 `refresh(Store.token)`，TTL 6 小时；`force=true` 忽略 TTL（后台保存后立刻拉一次）
- 落盘 `SharedPreferences`（`remote_config_cache` + 时间戳）
- 拉取失败 / 首启无缓存 → 用**内置默认表**（与后端 `DEFAULT_PARAMS` 一致），不白屏、不乱跳规则
- 读法：`RemoteConfig.paramInt("free_requests", 25)`、`RemoteConfig.flag("admin_archive")`、`RemoteConfig.text("home_notice")`

## 使用约定

- 开关只包「已经写好的分支」，不要往里塞业务逻辑，否则等于养第二套版本管理
- 每个开关都应能**安全地长期关闭**；灰度先 5% → 观察 → 100%
- 关掉入口只是第一层，敏感能力要在服务端接口同时拒绝（否则旧包直接调接口照样能用）
- 规则改了要同步改「积分规则文案」，否则用户看到的价格和实际扣费不一致

## 已知边界

- 只覆盖 App 与网页都走同一套 `/api` 的部分；纯客户端本地逻辑（如底栏形态）不受远程配置影响
- 下发的 `params` 目前不做客户端本地计费，客户端只用于展示与提前提示；真实扣费一律以服务端为准
