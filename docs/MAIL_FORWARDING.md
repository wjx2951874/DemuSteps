# 客服邮箱 support@handemu.com 与自动转发

## 账号
- 地址：`support@handemu.com`（阿里邮箱免费版，5GB）
- 用途：App/网页协议、帮助页对外公开的联系邮箱
- 密码：只保存在服务器 `/root/demusteps/.env` 的 `SUPPORT_IMAP_PASSWORD`，禁止写进仓库
- 登录入口：`https://qiye.aliyun.com/`（普通账号进网页邮箱，域管用 `postmaster@handemu.com`）

## 为什么自建转发
阿里邮箱免费版不开放「自动转发」：
- 设置 → Mail → Forwarding：提示当前版本未开放
- 设置 → Mail → Rules 的「Automatically Forwarded To」：同样提示需升级付费版
- 域管 → 邮件 → 邮件规则：需标准版及以上

因此在自有服务器上跑 `demu-mail-forwarder`：每 30 秒用 IMAP 拉一次 support 收件箱，把新邮件原样转发到 `2864945262@qq.com`，主题加 `[Demu Support]` 前缀，`Reply-To` 指向原发件人。

## 组成
- 脚本：`tools/mail_forwarder.py`（纯标准库，无第三方依赖）
- 容器：`demu-mail-forwarder`（`python:3.12-alpine`，`restart: unless-stopped`）
- 状态：`./data/mail-forwarder/state.json`，记录 `uidvalidity` 与 `last_uid`，重启不重发
- 首次启动以当前最大 UID 为基线，只转发之后的新邮件

## 常用命令
```bash
cd /root/demusteps
docker logs --tail 30 demu-mail-forwarder       # 看转发日志
docker restart demu-mail-forwarder              # 改完 .env 后重启
cat data/mail-forwarder/state.json              # 当前进度
```

改转发目标：编辑 `docker-compose.yml` 中 `mail-forwarder` 的 `FORWARD_TO`，再
`docker compose up -d --force-recreate mail-forwarder`。

改 support 密码后必须同步 `.env` 的 `SUPPORT_IMAP_PASSWORD` 并重建容器，否则 IMAP 登录失败、转发停止（日志会持续报 `LOGIN failed`）。

## 验证
1. 用 `noreply@handemu.com` 给 support 发一封测试信；
2. 等 ≤40 秒，`docker logs` 出现「已转发 UID=…」；
3. 到 `2864945262@qq.com` 查收带 `[Demu Support]` 前缀的邮件。

## 注意
- support 账号的「第三方客户端安全密码（app password）」保持关闭，否则 IMAP/SMTP 不能直接用账号密码。
- 不要把 QQ 邮箱写进任何公开文案/网页/APK；QQ 只作为内部转发终点。
- 域名邮箱的公开联系方式统一用 `support@handemu.com`。
