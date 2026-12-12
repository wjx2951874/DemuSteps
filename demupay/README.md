# DemuPay

支付宝**当面付** + **自动发卡** + **主动对账** 的独立支付网关。单二进制、SQLite、零外部依赖，一台 1 核 1G 的机器就能跑。

## 它解决什么问题

虚拟商品（卡密）自动售卖有三个必踩的坑，DemuPay 就是围绕这三件事设计的：

1. **重复发卡** —— 支付宝回调会重复投递，前端轮询也会重复触发。订单状态用 CAS 迁移（`pending → delivering`），只有抢到的那一次才发货。
2. **掉单** —— 回调丢了但钱到账了。后台每 30 秒主动 `TradeQuery` 对账，发现已付就补发。
3. **超卖** —— 下单时用一条 `UPDATE ... LIMIT n` 原子预锁卡密，`RowsAffected` 不足就直接拒单。

## 功能

- 商品管理、卡密批量导入（自动去重、AES-256-GCM 加密存储）
- 支付宝当面付预下单，桌面扫码 / 手机唤起 App（`alipays://` 深链，失败自动降级二维码）
- 异步通知验签 + AppID 校验 + 金额强校验（差一分都不发货）
- 主动对账补发、超时关单释放库存
- 一次性交付链接（24 小时有效），支持复制卡密
- 后台：统计、商品上下架、导卡密、订单检索、手动补发、退款

## 快速开始（本地联调，不需要支付宝账号）

```bash
cp .env.example .env
# 本地先用 mock 通道，不碰真实支付
sed -i 's/^DEMUPAY_PROVIDER=.*/DEMUPAY_PROVIDER=mock/' .env
sed -i 's/^DEMUPAY_BASE_URL=.*/DEMUPAY_BASE_URL=http:\/\/127.0.0.1:8080/' .env

go run ./cmd/demupay
```

然后跑一遍冒烟脚本，把「建商品 → 导卡密 → 下单 → 模拟付款 → 取卡密」全流程走通：

```bash
./scripts/smoke.sh
```

浏览器打开 <http://127.0.0.1:8080> 是买家页，`/admin.html` 是后台（用 `.env` 里的账号密码）。

## 接真实支付宝

1. 在[支付宝开放平台](https://open.alipay.com)创建**网页/移动应用**，签约 **当面付**（`face_to_face_payment`）。
2. 生成 **RSA2 应用私钥**，把**应用公钥**上传到开放平台，再从平台拿到**支付宝公钥**。
3. 填进 `.env`：

```ini
DEMUPAY_PROVIDER=alipay
ALIPAY_APP_ID=2021xxxxxxxxxxxx
ALIPAY_PRIVATE_KEY=MIIEv...（单行，不含 BEGIN/END 头尾）
ALIPAY_PUBLIC_KEY=MIIBIjANBg...（支付宝公钥，不是应用公钥）
ALIPAY_SANDBOX=false
```

4. `DEMUPAY_BASE_URL` 必须填公网可访问的地址，支付宝回调是 `POST {BASE_URL}/api/notify/alipay`。

> 没有营业执照也能签约当面付，只是有额度限制：单笔 ≤ 2000 元、单日 ≤ 20000 元。

## 部署

生产环境（香港阿里云 · `pay.handemu.com`）的完整步骤见 **[docs/DEPLOY.md](docs/DEPLOY.md)**，一条命令搞定：

```bash
cp .env.production.example .env && vim .env    # 填密钥
./deploy/deploy.sh
```

生产用的是 `docker-compose.prod.yml`：后端只在内网 `expose: 8080`，公网入口交给 Caddy 容器自动签 HTTPS 证书。

## API

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/products` | 在售商品与库存 |
| POST | `/api/orders` | 下单 `{product_id, qty, email}` |
| GET | `/api/orders/{no}` | 订单详情（含二维码、深链、交付链接） |
| POST | `/api/orders/{no}/refresh` | 轮询状态，顺带补一次对账 |
| GET | `/api/orders/{no}/qr.png` | 二维码图片 |
| GET | `/api/orders/{no}/delivery?token=` | 取卡密 |
| POST | `/api/notify/alipay` | 支付宝异步通知 |
| GET | `/api/health` | 健康检查 |
| GET | `/admin/api/stats` | 后台统计（Basic Auth） |
| POST | `/admin/api/cards/import` | 批量导卡密 |
| POST | `/admin/api/orders/{no}/refund` | 退款 |
| POST | `/admin/api/orders/{no}/redeliver` | 库存不足时补发 |

## 状态机

```
pending ──付款──> delivering ──卡密足够──> delivered ──退款──> refunded
   │                    └────卡密不足────> paid_shortage ──补发──> delivered
   └──超时/下单失败──> closed
```

## 安全说明

- 卡密以 AES-256-GCM 加密落库，`DEMUPAY_ENC_KEY` 泄露等于卡密泄露，请单独保管。
- 回调只认验签结果，且校验 `app_id` 与 `total_amount`，不信任任何明文参数。
- 交付链接是一次性 token + 24 小时时效，订单号本身不泄露卡密。
- 后台走 Basic Auth，生产环境务必改密码并只在内网或加 IP 白名单暴露。

## 已知边界

- 只支持单商户、单币种、支付宝一个通道。多商户分账、优惠券、自动退款没有做。
- SQLite 单写者模型适合日均几千单以内；要上多实例需换 Postgres 并改 `store` 层。
- 订单号即交付凭证的一半，别在公开场合贴完整订单号截图。

## 目录

```
cmd/demupay      入口
internal/api     HTTP 接口 / 后台 / 二维码
internal/svc     订单、发卡、对账（核心逻辑）
internal/pay     支付通道抽象 + 支付宝 + mock
internal/store   SQLite schema 与连接
internal/cipher  卡密加解密封装
internal/web     内嵌前端（买家页 / 支付页 / 交付页 / 后台）
```