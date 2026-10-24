# DemuSteps 交接引导（给下一个 AI 工具 / 开发者）

> 本文档是「接手指令」。如果你是接手 DemuSteps 项目的下一个 AI 工具或开发者，**先完整读完本文，再动手**。
> 本文档不含任何密码、PAT、密钥、Zepp 账号凭据；内部凭据见文末「敏感信息获取」。

---

## 0. 一句话项目定位

DemuSteps（Demu 刷步）= **自建的 Zepp Life（原小米运动）刷步服务**，形态：自建后端 API + 网页端 + 原生 Android App（Miuix / HyperOS 风格），支持多用户、Zepp 账号绑定、手动刷步、每用户独立定时自动刷步。作者酷安@翰德姆。

- 私有仓库：`https://github.com/wjx2951874/DemuSteps`（branch: main，当前为私人仓库）
- **上线状态（2026-10-24）**：公网 `https://step.handemu.com` 已通过 cloudflared 命名隧道上线（后端 + 网页端）；Beta APK `0.2.0-beta`（release 签名）已构建
- 定位：**娱乐为主**，用户明确非欺诈用途；Zepp 侧通道受平台风控，无法绝对保证可用
- 统一账户：**已独立为 DemuAccount**（`demu-auth-worker/`，Cloudflare Workers + D1，域名 `account.handemu.com`）。刷步端不再自管注册/登录，只验签 DemuAccount 签发的 JWT（同一 `DEMU_JWT_SECRET`）。**接入改造已完成（后端/网页/APK 代码），待 Worker 部署上线后全链路生效**；详见 §8。

---

## 1. 接手第一步：按顺序读这些文档

| 顺序 | 文件 | 你能获得什么 |
|---|---|---|
| 1 | `HANDOFF.md`（本文） | 项目定位、硬约束、环境、已踩坑、敏感信息位置、§8 接入 DemuAccount 状态 |
| 2 | `docs/PROGRESS.md` | 逐项完成状态：已完成 / 进行中 / 待办，含已验证事实 |
| 3 | `backend/app/main.py` | 后端入口、路由注册顺序（StaticFiles 挂载坑见 §5） |
| 4 | `demu-auth-worker/`（尤其 `README.md` + `src/index.js`） | 【当前账户体系】DemuAccount：接口契约、部署步骤、JWT 约定 |
| 5 | `android/`（尤其 `app/build.gradle.kts`） | Miuix APK 工程；构建环境坑见 §5 |
| 6 | `.env.example` | 全部环境变量及注释（真实密钥不入库） |

---

## 2. 环境与启动

### 后端（本机已验证可跑）

```bash
cd demu-steps/backend
python3 -m venv .venv && .venv/bin/pip install -r requirements.txt   # 首次
.venv/bin/python run.py          # uvicorn 127.0.0.1:3210
# 验证：curl http://127.0.0.1:3210/api/health
```

- 依赖清单：`backend/requirements.txt`；启动入口：`backend/run.py`
- 数据库：SQLite，路径由 `DEMU_DATABASE_URL` 决定（默认 `sqlite:///../data/demu.db`，**含真实用户的 Zepp 凭据加密存储，绝不入库/泄露**）
- 网页端：`web/index.html` 由 FastAPI 静态托管，根路径 `/` 直接访问

### Android APK（构建）

```bash
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
export ANDROID_HOME=/opt/android-sdk
export GRADLE_OPTS="-Djavax.net.ssl.trustStore=/etc/ssl/certs/java/cacerts -Djavax.net.ssl.trustStorePassword=changeit"
cd android && /opt/gradle/current/bin/gradle :app:assembleRelease
# 产物：android/app/build/outputs/apk/release/app-release.apk
```

- 工具链版本（已实际构建成功）：Gradle 8.14.3 / AGP 8.5.2 / Kotlin 2.4.0 / Miuix 0.9.2 / compileSdk&targetSdk 35 / minSdk 33
- **签名（release）**：keystore `android/demu-release.jks`（gitignore 不入库；100 年有效期，请用户务必备份此文件 + `.env` 里的 `DEMU_KEYSTORE_PASSWORD`，丢了无法升级安装）。签名配置从环境变量读取：`DEMU_KEYSTORE_PASSWORD`（密码，key 与 store 同密），可选 `DEMU_KEYSTORE_FILE`/`DEMU_KEYSTORE_ALIAS`（默认 `../demu-release.jks`/`demu`）
- **内存注意**：本机 3.9G 内存，`gradle.properties` 已调 `-Xmx2g -XX:MaxMetaspaceSize=768m`（原 -Xmx4g 会直接 OOM 起不来）
- App 默认服务器地址 `https://step.handemu.com`（`Store.kt` 的 `DEFAULT_BASE_URL`），登录页与「我的」页均可改

---

## 3. 核心约束（用户硬规则，违反会被打回）

1. **自建 API，不依赖第三方刷步站**：本服务协议层复用开源项目 mimotion（`vendor/mimotion`，GPL-3.0，Zepp 官方协议），HTTP API 为自建封装；不要把请求再转发给 code410 之类第三方站。
2. **娱乐用途红线**：不做积分/奖励/竞技作弊类用途；Zepp 侧风控存在，接口失败要如实提示，不承诺"绝对可用"。
3. **凭据安全**：Zepp 账号密码必须 AES-CBC 加密后入库（key 来自 `DEMU_ZEPP_ENC_KEY`，默认 dev 值，**部署前必须改**）；任何 token/PAT/密钥不落代码、不落日志、不落交接文档。
4. **统一 Demu 账户**：认证走 `demu-auth` 包（共享 users 表 + JWT），后续项目通过同样的 `DEMU_DATABASE_URL` / `DEMU_JWT_SECRET` 互信接入，不要给刷步单独再造一套用户体系。
5. **APK 必须 Miuix / HyperOS 风格，不自绘 UI**：组件全部用 Miuix（`top.yukonga.miuix.kmp:*:0.9.2`）；液态玻璃用 `FloatingNavigationBar + textureBlur + rememberLayerBackdrop`（官方示例方案），**backdrop 自捕获不能嵌在内容 Box 内**（会自捕获递归打崩）；已有「外观选择」（跟随系统/浅色/深色，动态 ThemeController，在「我的」页）。玻璃高亮用 `Highlight.GlassStrokeMiddleLight/Dark`（深浅色按外观选择判断，不只看系统）。
6. **minSdk 33**：玻璃（textureBlur/blur）需要 Android 13+。
7. **每用户独立定时配置**：`GET/PUT /api/cron` 按用户隔离，由 APScheduler 按各自配置触发。

---

## 4. API 一览（JWT Bearer 认证，除注册/登录/发码外）

> **⚠️ 账户 API 已移交 DemuAccount**：以下 4 个认证接口**不再由本服务提供**，统一走 `https://account.handemu.com/api/auth/*`（网页端/APK 已指向该域名，见 §8）。业务 API 仍由本服务提供（`Authorization: Bearer <JWT>`，验签用同一 `DEMU_JWT_SECRET`）。

| 方法 | 路径 | 说明（迁移后归属） |
|---|---|---|
| POST | `/api/auth/send-code` | 发注册验证码 → **account.handemu.com** |
| POST | `/api/auth/register` | 注册（email/password/code/nickname可选）→ **account.handemu.com** |
| POST | `/api/auth/login` | 登录（email/password）→ **account.handemu.com** |
| GET | `/api/auth/me` | 当前用户信息 → **account.handemu.com** |
| GET/PUT | `/api/zepp` | 查看/绑定 Zepp Life 账号（PUT body: zepp_user/zepp_password） |
| POST | `/api/steps` | 刷步（body: steps）→ {ok, message} |
| GET | `/api/steps/history?page=&page_size=` | 刷步历史（分页，success 字段区分成败） |
| GET/PUT | `/api/cron` | 定时配置（enabled/hour/minute/min_step/max_step） |

响应风格：`{ok, message, ...}`；错误统一 `{"detail": "..."}`（FastAPI 默认）。定时刷步在 `min_step~max_step` 间取随机值，避免步数恒同。
**账户体系**：邮箱为主登录标识（唯一），昵称可选；注册必须通过邮箱验证码（6 位 / 10 分钟 / 错误 5 次作废），防恶意注册。验证码内存存储（Worker 单实例），邮件走阿里云企业邮箱 SMTP（`smtp.qiye.aliyun.com:465`，**登录密码即可，无需客户端授权码**；`smtp.aliyun.com` 消费版主机会 526 拒绝）。

---

## 5. 已踩坑与已知限制（重要，别重走）

1. **StaticFiles 挂载顺序**：FastAPI 里 `/api/health` 等路由**必须写在 `app.mount("/", StaticFiles(...))` 之前**，否则被静态托管抢占比配 → 404。已修复，见 `main.py` 路由顺序。
2. **SDK 下载环境坑**：本机 sdkmanager 受代理劫持影响连不上 Google 仓库；实际采用 **curl 直连 dl.google.com 手动下载 zip 解压**（platform-tools / platforms;android-35=platform-35_r02.zip / build-tools;35.0.0=build-tools_r35_linux.zip）。**build-tools 解压出的目录名是 `android-15`，必须改名为 `35.0.0`** AGP 才找得到。另需手工写入 `/opt/android-sdk/licenses/android-sdk-license`（内容为 hash `24333f8a63b6825ea9c5514f83c2829b004d1fee`），否则 AGP 报 license 未接受。
3. **JVM 证书坑**：本环境 HTTPS 被劫持代理签发证书，JDK 默认 cacerts 不信任 → Gradle 依赖解析秒挂（PKIX path building failed）。必须给 Gradle JVM 指定系统证书库：`GRADLE_OPTS="-Djavax.net.ssl.trustStore=/etc/ssl/certs/java/cacerts -Djavax.net.ssl.trustStorePassword=changeit"`。
4. **Miuix 版本链**：Miuix 0.9.x 全系用较新 Kotlin 编译（0.9.1=Kotlin 2.3.21，0.9.2=Kotlin 2.4.0），且 AAR 声明 minCompileSdk=37（API 37 尚未发布稳定版）。本项目方案：**Kotlin 2.4.0 + 跳过 AAR metadata 检查**（`tasks.withType<CheckAarMetadataTask> { enabled = false }`，Miuix 实际只用到常规 API）。0.9.1 的 preference 签名是 `(checked, onCheckedChange, title)` 与 0.9.2 不同，0.9.1 没有 squircle 模块——**直接用 0.9.2 最省事**。
5. **Miuix 0.9.2 发布物缺失**：AAR 里 `Badge` 组件与 `Home` 图标缺失（源码有、发布物没有）。已规避：状态标签用 Text+颜色实现，导航栏用 `Alarm/Timer/ListView/Settings` 图标。别再用 Badge/Home。
6. **Zepp 平台风控**：刷步接口偶发 401（历史记录里有"登录获取accessToken失败 401"），属平台侧限制，非本服务 bug；失败记录会以 success=false 入库，便于排查。
7. **免费部署形态**：本机 FastAPI + cloudflared 免费隧道（用户点名 CF，token 见 §6）；代码保持 Docker 可迁移，后期可能换海外服务器。
8. **APK 构建状态**：`assembleRelease` 已成功产出 ~25MB release APK（包名 com.demu.steps，minSdk 33，**versionName 0.3.0-beta / versionCode 3**，release 签名，认证指向 https://account.handemu.com，业务默认地址 https://step.handemu.com）。
9. **release 构建坑**：keystore 路径在 `app/build.gradle.kts` 里相对 app 模块解析——文件在 `android/demu-release.jks`，路径必须写 `../demu-release.jks`（写成 `demu-release.jks` 会报 "Keystore file not found for signing config"）。
10. **lintVital 告警非阻断**：`assembleRelease` 中 lintVitalAnalyzeRelease 会报 Miuix/kotlin-stdlib 的 "incompatible version of Kotlin (metadata 2.4.0 vs expected 2.0.0)" 类错误行，但**不阻断构建**（BUILD SUCCESSFUL），不要被吓到去降 Kotlin 版本。
11. **cloudflared 命名隧道**：`cloudflared tunnel create` 需要交互式 origin cert，本环境用不了；改用 **CF API 直建远程托管隧道**（config_src=cloudflare），`cloudflared tunnel run --token <token>` 即可运行，无需 cert.pem。隧道 token 已存 `.env` 的 `CLOUDFLARE_TUNNEL_TOKEN`（gitignore）。
12. **进程管理**：后端 + 隧道均为 nohup 后台进程，重启用 `scripts/start.sh` / `scripts/stop.sh`（token 从 `.env` 读取）。
13. **环境重置（2026-10-24 重要）**：本机环境被重置——cloudflared 二进制（`/usr/local/bin/cloudflared`）被清掉；**Android 工具链已重建完成**（2026-10-24：JDK17 `/usr/lib/jvm/java-17-openjdk-amd64` + Gradle 8.14.3 `/opt/gradle/current` + SDK `/opt/android-sdk`，`0.3.0-beta` APK 已重新构建）。恢复隧道需手动安装 cloudflared（被安全系统拦截的操作不能由 AI 重试）：
    ```bash
    curl -L https://github.com/cloudflare/cloudflared/releases/latest/download/cloudflared-linux-amd64 -o /tmp/cloudflared
    sudo mv /tmp/cloudflared /usr/local/bin/cloudflared && chmod +x /usr/local/bin/cloudflared
    cd demu-steps && cloudflared tunnel run --token "$(grep CLOUDFLARE_TUNNEL_TOKEN .env | cut -d= -f2)"
    ```
    APK 构建需重建工具链（JDK17 + Android SDK + Gradle，步骤见本文 §2 / PROGRESS.md）。
14. **DemuAccount 部署（接入前置）**：Worker 未部署（`account.handemu.com` DNS 未解析）。部署：`npx wrangler d1 migrations apply demu-auth-db --remote` → `npx wrangler secret put DEMU_JWT_SECRET / DEMU_SMTP_HOST / DEMU_SMTP_PORT / DEMU_SMTP_USER / DEMU_SMTP_PASSWORD / DEMU_SMTP_FROM`（**DEMU_JWT_SECRET 必须与刷步 `.env` 同一值**，否则 token 互信失败）→ `npx wrangler deploy`（custom domain 自动绑定）。本地 `demu-auth-worker/.dev.vars` 已与 `.env` 统一为同一 JWT 值。

---

## 6. 敏感信息获取

本文档与仓库内**没有任何凭据原文**。接手者需要以下凭据时，向作者（酷安@翰德姆 / GitHub wjx2951874）单独索取：

| 凭据 | 用途 | 存放方式建议 |
|---|---|---|
| GitHub PAT | 推送本仓库 / 读 HyperFlow（仅作者授权范围内使用） | 环境变量 `GH_TOKEN`，不落文件 |
| Cloudflare API token | 已用于创建命名隧道 `demu-steps`；勿再泄露 | 仅本次会话使用，未落库 |
| 隧道 token（`CLOUDFLARE_TUNNEL_TOKEN`） | `cloudflared tunnel run --token` 运行隧道 | 已存 `.env`（gitignore），重启脚本读取 |
| `DEMU_JWT_SECRET` / `DEMU_ZEPP_ENC_KEY` | 后端 JWT 签名 / Zepp 凭据加密 | `.env`（gitignore），**已替换为生产随机值**；`DEMU_JWT_SECRET` 必须与 DemuAccount Worker 线上 secret 同一值（JWT 互信前提） |
| `DEMU_KEYSTORE_PASSWORD` | release APK 签名（keystore 与 key 同密码） | `.env`（gitignore）；**keystore 文件 `android/demu-release.jks` 请作者备份，丢失即失去升级签名能力** |
| `DEMU_SMTP_USER` / `DEMU_SMTP_PASSWORD` | 阿里云企业邮箱发信（noreply@handemu.com） | `.env`（gitignore）；**实测 `smtp.qiye.aliyun.com:465` 用登录密码即可发送，无需客户端授权码**（`smtp.aliyun.com` 消费版主机会 526 拒绝） |
| 真实 Zepp 测试账号 | 端到端验证刷步 | 仅作者掌握，验证时向作者索取 |

**安全红线**：任何凭据一旦被 commit 进 git 历史，必须视为已泄露并立即作废重发。

---

## 7. 目录速览

```
demu-steps/
├── backend/            # FastAPI 服务（app/ 源码 + run.py + requirements.txt）
├── demu-auth/          # 旧统一账户包（本地 FastAPI 版；已被 demu-auth-worker 取代，保留作参考）
├── demu-auth-worker/   # 【当前账户体系】DemuAccount：Cloudflare Workers + D1（src/ + migrations/ + wrangler.toml）
├── web/                # HyperOS 风格网页端（index.html，静态托管；认证指向 account.handemu.com）
├── android/            # Miuix 原生 APK（Kotlin + Compose + Miuix 0.9.2；认证指向 account.handemu.com）
├── vendor/mimotion/    # Zepp 官方协议刷步库（GPL-3.0，submodule 形式 vendor）
├── data/               # SQLite 数据（gitignore，含加密 Zepp 凭据）
├── docs/PROGRESS.md    # 进度文档
└── .env.example        # 环境变量模板（真实密钥不入库）
```

---

## 8. 接入 DemuAccount（2026-10-24 当前主线）

**背景**：用户把账户体系独立为 DemuAccount（`demu-auth-worker/`，Cloudflare Workers + D1，域名 `account.handemu.com`），
供所有 Demu 项目共用。刷步端从此**不碰注册/登录/验证码**，只验签其 JWT。

### 已完成（代码 + 本地验证）
- 后端：`main.py` 移除 auth 路由；`app/deps.py` JWT 验签直通（`CurrentUser(id, nickname)`，`sub`=user_id）；三个业务路由改 `app.deps`。
  本地验证：`/api/auth/*` 落空 405；同一 JWT secret 签发 token 调 `/api/cron` 返回业务数据 ✓
- 网页端：`AUTH="https://account.handemu.com"` + `authApi()`，登录/发码/注册/me 走账户服务
- APK：`Api.kt` `AUTH_BASE_URL`，认证 4 接口走账户服务，业务仍走 `Store.baseUrl`
- `demu-auth-worker/.dev.vars` 的 `DEMU_JWT_SECRET` 已统一为 `.env` 同值

### ✅ Worker 已部署上线（2026-10-24，完整验收记录见 `demu-auth-worker/ACCEPTANCE.md`）
- D1 迁移已应用；6 个线上 secrets 已写入（`DEMU_JWT_SECRET` 与刷步 `.env` 同值，`DEMU_SMTP_*` 走阿里云企业邮箱登录密码）
- `account.handemu.com` custom domain 已绑定、DNS 已解析；send-code/login/me/register 各分支线上验收通过
- **SMTP 生产链路实测**：`smtp.qiye.aliyun.com:465` 用登录密码即可（无需客户端授权码），greeting→EHLO→AUTH LOGIN→MAIL→RCPT→DATA 全通；RCPT 对不存在的收件人返回 554 属正常
- **全链路 JWT 互信已复核**：account.handemu.com 登录 token → 业务后端 `/api/cron`、`/api/zepp` 均 200

### 待办（剩余项）
1. **恢复刷步公网**（环境重置清掉 cloudflared，被安全系统拦截的操作须用户手动执行）：
   ```bash
   curl -L https://github.com/cloudflare/cloudflared/releases/latest/download/cloudflared-linux-amd64 -o /tmp/cloudflared
   sudo mv /tmp/cloudflared /usr/local/bin/cloudflared && chmod +x /usr/local/bin/cloudflared
   cd demu-steps && cloudflared tunnel run --token "$(grep CLOUDFLARE_TUNNEL_TOKEN .env | cut -d= -f2)"
   curl -s https://step.handemu.com/api/health   # 期望 {"status":"ok",...}
   ```
2. **注册快乐路径复核**（可选）：send-code 已真实发信到作者 QQ 邮箱，回传 6 位验证码跑通 register 200 + 新 token `me` 200（ACCEPTANCE.md §五）
3. **公网业务接口验证**：隧道恢复后 `curl https://step.handemu.com/api/zepp`（带生产 token）预期 200；若 401「登录已过期」= Worker 线上 secret ≠ 刷步 `.env`，重放 `wrangler secret put DEMU_JWT_SECRET`
4. **（可选）重建 APK**：环境重置丢掉了 /opt/android-sdk、/opt/gradle、JDK17，重建后构建认证指向 account.handemu.com 的新 release APK（HANDOFF.md §2/§5）

### 验证互信的关键
Worker 签发 token 的 `DEMU_JWT_SECRET` **必须等于** 刷步 `.env` 的 `DEMU_JWT_SECRET`（HS256）。不一致表现为：登录成功但业务接口全部 401 "登录已过期"。
