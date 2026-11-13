# DemuSteps 付费与积分规则（定稿）

> 定稿日：2026-11-01（用户多轮确认）；2026-11-05 补齐 APK 用户侧积分中心 + 本文档。
> 实现位置：`backend/app/billing.py`（规则与常量）、`backend/app/routers/points.py`（接口）。
> 本文档是**规则唯一权威口径**：任何参数调整先改 `billing.py` 常量，再同步本文档。

---

## 1. 规则总览

| 项目 | 规则 | 说明 |
|---|---|---|
| 积分归属 | Demu 账户总池 | 一个账户下所有 Zepp 账号共用一份积分余额 |
| 计次单位 | 按 **Zepp 账号**独立计次 | 每个账号每天独立 25 次额度 |
| 注册试用 | 赠送 **10 积分** | 仅一次（`trial_granted` 标记），够绑 1 个号 + 体验 5 天 |
| 绑定账号 | 一次性扣 **5 积分** | 余额不足直接拒绝绑定 |
| 绑定后前 10 天 | 每天扣 **1 积分** | 买到当日 25 次请求额度；当天无请求则不扣 |
| 第 11 天起 | 每日 25 次内**免费** | 不写「永久免费」，文案写「平台保留调整权」 |
| 超额阶梯 | 26~100 次 +2；101~200 +3；201~500 +5；501 起每 500 次 +5 | **跨档才扣，不重复累积** |
| 「次」口径 | 每小时增量写入请求 | 渐进式刷步一天最多 24 次；超 25 次/日基本为异常或滥用 |
| 充值方式 | 兑换码 / 爱发电订单号 | 兑换码即时到账；爱发电订单登记后人工核销 |

## 2. 常量（`billing.py` 顶部，可按运营调整）

```python
TRIAL_POINTS   = 10    # 注册试用赠送（绑定 5 + 体验 5 天）
BIND_FEE       = 5     # 绑定一个 Zepp 账号
DAILY_FEE      = 1     # 前 10 天每日费用（含当日 25 次额度）
FREE_DAYS      = 10    # 绑定后前 N 天收日费
FREE_REQUESTS  = 25    # 每日免费请求次数
```

阶梯函数：`tier_index(count)` 返回档位序号，`tier_fee(idx)` 返回跨入该档的一次性费用。

## 3. 计费流程

### 3.1 绑定账号（`accounts.py` → `bind_check_and_charge`）
1. 发放试用积分（若未发放过）；
2. 校验余额 ≥ 5，不足则拒绝：`绑定账号需要 5 积分（当前余额 X），请先充值后再绑定`；
3. 扣 5 积分，流水 reason=`bind`。

### 3.2 刷步（`steps.py` → `request_due` → `settle_request`）
1. **预检**：计算本次请求需扣多少（当日首个请求且绑定后前 10 天 → 日费 1；跨入新档 → 档位费）；
2. 余额不足 → 拒绝本次刷步：`积分不足（本次刷步需 X 积分，余额 Y），请先充值`；
3. **成功后结算**：当日计数 +1、更新档位、按 due 扣费（日费 reason=`daily`，超额 reason=`overuse`）；
4. **失败不扣费**（只有成功刷步才 `settle_request`）。

### 3.3 兑换码（`redeem_code`）
- 16 位大写字母数字（去易混字符 ABCDEFGHJKLMNPQRSTUVWXYZ23456789）；
- 状态：`unused` → 兑换后 `used`（记录 used_by/used_at）；`disabled` 不可用；过期码不可用；
- 成功即时入账，流水 reason=`redeem`。

### 3.4 爱发电订单（`create_order` / `verify_order`）
- 用户提交订单号 → 状态 `pending`（重复订单号拒绝）；
- 管理员核销：`verified`（指定积分数入账，reason=`order`）或 `void`（驳回）；
- 同一订单不可重复核销。

## 4. 接口清单（`routers/points.py`）

| 接口 | 方法 | 说明 |
|---|---|---|
| `/api/points/balance` | GET | 余额 + 累计充值 + 今日/累计已用（顺带发放试用） |
| `/api/points/logs` | GET | 积分流水（倒序，limit ≤ 200） |
| `/api/points/redeem` | POST | 兑换码兑换 `{code}` |
| `/api/points/order` | POST | 登记爱发电订单 `{order_no, platform, amount_cny, points}` |
| `/api/points/orders` | GET | 我的订单（最近 50 条） |
| `/api/admin/points/codes` | POST/GET | 批量生成兑换码 / 激活码管理（搜索+状态过滤） |
| `/api/admin/points/orders` | GET | 订单列表（pending/verified/void） |
| `/api/admin/points/orders/{id}/verify` | POST | 核销或驳回 |

## 5. 客户端入口

| 端 | 入口 | 内容 |
|---|---|---|
| APK | 设置 → 积分 → 积分中心（二级页） | 余额大卡（今日/累计/充值）、完整规则、兑换码、爱发电订单、我的订单、积分流水 |
| APK（管理员） | 设置 → 平台管理 | 兑换码生成、订单核销、平台积分统计 |
| 网页 | 首页积分余额卡 → 积分中心 | 兑换码 / 爱发电 / 积分流水 三 tab |
| 网页（管理员） | 管理后台 | 激活码生成/搜索/核销、订单核销、平台积分 |

## 6. 文案口径（重要）

- 不写「永久免费」；统一写「服务规则按当前方案执行，平台保留调整权」。
- 余额不足提示必须给出**本次需要多少 + 当前余额**，避免用户困惑。
- 试用积分文案：「注册试用赠送」，不承诺"长期赠送"。

## 7. 调整规则的操作清单

1. 改 `backend/app/billing.py` 常量（TRIAL_POINTS/BIND_FEE/DAILY_FEE/FREE_DAYS/FREE_REQUESTS 或阶梯函数）；
2. 同步本文件 §1/§2 表格；
3. 重新部署后端（`docker compose up -d --build backend`）；
4. 客户端规则展示文案（APK `PointsPage.kt` 规则弹窗 / 网页积分中心说明）同步修改；
5. 不追溯已发生的扣费记录（PointLog 是账本，只增不改）。
