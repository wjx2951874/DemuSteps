# 部署到香港阿里云（pay.handemu.com）

整条链路：`浏览器 → Caddy(80/443, 自动 HTTPS) → demupay:8080(内部网络) → SQLite 文件`

只需要装一个 Docker，其他都在容器里。

## 1. 域名解析

在 handemu.com 的 DNS 里加一条 A 记录：

| 主机记录 | 类型 | 记录值 | TTL |
|---|---|---|---|
| pay | A | 你香港服务器的公网 IP | 600 |

验证（在你电脑上跑）：

```bash
dig +short pay.handemu.com
```

必须返回那台服务器的 IP 才能继续，否则 Caddy 签不出证书。

## 2. 安全组放行

阿里云控制台 → 该实例 → 安全组 → 入方向，确认放行：

- `TCP 80`（证书签发需要，http-01 校验）
- `TCP 443`
- `TCP 22`（SSH，建议只对你自己 IP 开放）

⚠️ 阿里云默认安全组只开 22，80/443 没开的话表现就是「部署成功但网页打不开、证书一直签发中」，这是最常见的一坑。

## 3. 上传代码

服务器上（推荐 `/root/DemuPay`）：

```bash
apt update && apt install -y git
git clone https://github.com/wjx2951874/DemuPay.git /root/DemuPay
cd /root/DemuPay
```

私有仓库要输账号密码时，用 GitHub 的 Personal Access Token 当密码。

## 4. 填写配置

```bash
cp .env.production.example .env
openssl rand -hex 16          # 生成 DEMUPAY_ENC_KEY，复制进 .env
vim .env
```

必填四项：

```ini
DEMUPAY_ADMIN_PASS=你自己的强密码
DEMUPAY_ENC_KEY=<openssl 生成的那串>
ALIPAY_APP_ID=2021xxxxxxxxxxxx
ALIPAY_PRIVATE_KEY=MIIEv...      # 单行，去掉 BEGIN/END 头尾
ALIPAY_PUBLIC_KEY=MIIBIjAN...    # 支付宝公钥，不是应用公钥
```

首次建议保持 `ALIPAY_SANDBOX=true`，用沙箱把流程跑通再改 `false`。

> `DEMUPAY_ENC_KEY` 是卡密的加密密钥，**丢了卡密就解不开，泄露了卡密就等于泄露**。建议单独存一份到密码管理器。

## 5. 一键部署

```bash
chmod +x deploy/*.sh
./deploy/deploy.sh
```

脚本会：装 Docker（如果没有）→ 校验 `.env` 必填项 → 构建镜像 → 起 demupay + caddy → 等健康检查 → 打印入口地址。

首次构建要编译 Go，1 核机器大约 3–5 分钟，属正常。

## 6. 验证

```bash
curl -I https://pay.handemu.com/api/health
curl https://pay.handemu.com/api/health
```

返回 `{"ok":true,"provider":"alipay"}` 就通了。浏览器打开 <https://pay.handemu.com/admin.html> 用 `.env` 里的账号密码登录后台。

## 7. 支付宝后台配置

在[支付宝开放平台](https://open.alipay.com) → 你的应用：

- **授权回调地址 / 应用网关**：`https://pay.handemu.com/api/notify/alipay`
- 确认已签约 **当面付**（产品码 `FACE_TO_FACE_PAYMENT`），否则下单会报「未签约」
- 应用公钥用你上传的那把，**支付宝公钥**要和 `.env` 里的 `ALIPAY_PUBLIC_KEY` 一致，两者搞反是最典型的报错来源（表现为验签失败）

## 8. 每日备份

```bash
chmod +x deploy/backup.sh
./deploy/backup.sh                      # 先手动跑一次，确认能下到文件

crontab -e
# 每天凌晨 3:30 备份，保留 14 天
30 3 * * * /root/DemuPay/deploy/backup.sh >> /root/DemuPay/backups/backup.log 2>&1
```

备份是通过 `/admin/api/backup` 拉的事务一致快照（`VACUUM INTO`），不是直接拷文件——WAL 模式下拷 `.db` 会丢最近的写入。

想再稳一点，装个 rclone 挂到 Cloudflare R2，在 `.env` 里加一行 `R2_REMOTE=r2`，脚本会自动同步一份到对象存储。

## 9. 更新版本

```bash
cd /root/DemuPay
git pull
./deploy/deploy.sh          # 会重建镜像；data 目录挂载着，数据不受影响
```

## 10. 排错对照表

| 现象 | 原因 | 处理 |
|---|---|---|
| 网页打不开、`curl` 超时 | 安全组没放 80/443 | 控制台放行 |
| 证书一直「正在签发」 | 域名没解析到本机 / 80 被占 | `dig +short pay.handemu.com` 核对；`ss -ltnp \| grep :80` |
| 502 Bad Gateway | demupay 容器没起来 | `docker logs demupay-app` |
| 下单报「未返回 qr_code」 | 应用没签约当面付 | 开放平台签约 `face_to_face_payment` |
| 付款后不发卡 | 回调地址不对 / 验签失败 | `docker logs -f demupay-app` 看 notify 日志 |
| 回调正常但状态不更新 | 金额或 app_id 校验没通过 | 日志里会打 `金额不一致` / `app_id 不匹配` |
| 手机点支付没反应 | 微信内置浏览器拦了 scheme | 页面会自动降级成二维码，属预期行为 |

## 常用运维命令

```bash
docker compose -f docker-compose.prod.yml ps          # 状态
docker compose -f docker-compose.prod.yml logs -f demupay   # 后端日志
docker logs -f demupay-caddy                          # 证书/反代日志
docker compose -f docker-compose.prod.yml restart demupay   # 重启
du -sh data/demupay.db                                # 数据库体积
```
---

## 复用已有 Caddy（80/443 已被占用时）

香港这台机器上 80/443 已被 `demu-steps-caddy`（`step.handemu.com`）占用，同机还跑着 qqbot、MySQL 等业务。此时**不要**用 `docker-compose.prod.yml`（它会起第二个 Caddy 抢端口），改用现网形态：

```bash
cd /root/demupay
cp docker-compose.hk.yml docker-compose.override.yml   # 或者直接 -f 指定
docker compose -f docker-compose.hk.yml up -d --build
```

`docker-compose.hk.yml` 的差异有两点：不起 caddy 服务；后端不映射任何宿主端口，而是加入已有的 `demusteps_default` 网络，由宿主那个 Caddy 按容器名 `demupay-app:8080` 反代。

然后把 `deploy/Caddyfile.hk-snippet` 的内容追加到 `/root/demusteps/Caddyfile` 末尾，热加载：

```bash
cp /root/demusteps/Caddyfile /root/demusteps/Caddyfile.bak.$(date +%s)
cat /root/demupay/deploy/Caddyfile.hk-snippet >> /root/demusteps/Caddyfile
docker exec demu-steps-caddy caddy validate --config /etc/caddy/Caddyfile
docker exec demu-steps-caddy caddy reload --config /etc/caddy/Caddyfile
```

证书由这个 Caddy 统一申请续期，`pay.handemu.com` 的 A 记录必须是 **DNS only（灰云）**，走橙云会导致 HTTP-01 校验失败。

验证：

```bash
curl -sS -o /dev/null -w '%{http_code}\n' https://pay.handemu.com/api/health   # 期望 200
docker logs demu-steps-caddy --tail 30 | grep -i 'pay\.handemu'
# 若报 dial tcp ...:8080 connection refused：说明 Caddy 容器连不到后端，
# 检查两容器是否都在 demusteps_default 网络（docker inspect 的 Networks 字段）。
```
