# DemuSteps 交接引导（给下一个 AI 工具 / 开发者）

> 本文档是「接手指令」。如果你是接手 DemuSteps 项目的下一个 AI 工具或开发者，**先完整读完本文，再动手**。
> 本文档不含任何密码、PAT、密钥、Zepp 账号凭据；内部凭据见文末「敏感信息获取」。

---

## 0. 一句话项目定位

DemuSteps（Demu 刷步）= **自建的 Zepp Life（原小米运动）刷步服务**，形态：自建后端 API + 网页端 + 原生 Android App（Miuix / HyperOS 风格），支持多用户、Zepp 账号绑定、手动刷步、每用户独立定时自动刷步。作者酷安@翰德姆。

- 私有仓库：`https://github.com/wjx2951874/DemuSteps`（branch: main，当前为私人仓库）
- 定位：**娱乐为主**，用户明确非欺诈用途；Zepp 侧通道受平台风控，无法绝对保证可用
- 统一账户：认证层独立为 `demu-auth` 包，供后续其他 Demu 项目（如 DemuSchedule）共用

---

## 1. 接手第一步：按顺序读这些文档

| 顺序 | 文件 | 你能获得什么 |
|---|---|---|
| 1 | `HANDOFF.md`（本文） | 项目定位、硬约束、环境、已踩坑、敏感信息位置 |
| 2 | `docs/PROGRESS.md` | 逐项完成状态：已完成 / 进行中 / 待办，含已验证事实 |
| 3 | `backend/app/main.py` | 后端入口、路由注册顺序（StaticFiles 挂载坑见 §5） |
| 4 | `demu-auth/demu_auth/` | 统一账户包：users 表 + JWT + /api/auth 路由 + 密码哈希 + 脱敏 |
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
export JAVA_HOME=/opt/jdk17
export ANDROID_HOME=/opt/android-sdk
export GRADLE_OPTS="-Djavax.net.ssl.trustStore=/etc/ssl/certs/java/cacerts -Djavax.net.ssl.trustStorePassword=changeit"
cd android && /opt/gradle/gradle-8.14.3/bin/gradle :app:assembleDebug
# 产物：android/app/build/outputs/apk/debug/app-debug.apk
```

- 工具链版本（已实际构建成功）：Gradle 8.14.3 / AGP 8.5.2 / Kotlin 2.4.0 / Miuix 0.9.2 / compileSdk&targetSdk 35 / minSdk 33
- 签名：默认 debug 签名即可；正式发布需自建 keystore（不入库）
- App 默认服务器地址 `http://127.0.0.1:3210`，登录页与「我的」页均可改（局域网/公网地址）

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

## 4. API 一览（JWT Bearer 认证，除注册/登录外）

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/auth/register` | 注册（username/password/email 可选）→ {token} |
| POST | `/api/auth/login` | 登录 → {token} |
| GET | `/api/auth/me` | 当前用户信息 |
| GET/PUT | `/api/zepp` | 查看/绑定 Zepp Life 账号（PUT body: zepp_user/zepp_password） |
| POST | `/api/steps` | 刷步（body: steps）→ {ok, message} |
| GET | `/api/steps/history?page=&page_size=` | 刷步历史（分页，success 字段区分成败） |
| GET/PUT | `/api/cron` | 定时配置（enabled/hour/minute/min_step/max_step） |

响应风格：`{ok, message, ...}`；错误统一 `{"detail": "..."}`（FastAPI 默认）。定时刷步在 `min_step~max_step` 间取随机值，避免步数恒同。

---

## 5. 已踩坑与已知限制（重要，别重走）

1. **StaticFiles 挂载顺序**：FastAPI 里 `/api/health` 等路由**必须写在 `app.mount("/", StaticFiles(...))` 之前**，否则被静态托管抢占比配 → 404。已修复，见 `main.py` 路由顺序。
2. **SDK 下载环境坑**：本机 sdkmanager 受代理劫持影响连不上 Google 仓库；实际采用 **curl 直连 dl.google.com 手动下载 zip 解压**（platform-tools / platforms;android-35=platform-35_r02.zip / build-tools;35.0.0=build-tools_r35_linux.zip）。**build-tools 解压出的目录名是 `android-15`，必须改名为 `35.0.0`** AGP 才找得到。另需手工写入 `/opt/android-sdk/licenses/android-sdk-license`（内容为 hash `24333f8a63b6825ea9c5514f83c2829b004d1fee`），否则 AGP 报 license 未接受。
3. **JVM 证书坑**：本环境 HTTPS 被劫持代理签发证书，JDK 默认 cacerts 不信任 → Gradle 依赖解析秒挂（PKIX path building failed）。必须给 Gradle JVM 指定系统证书库：`GRADLE_OPTS="-Djavax.net.ssl.trustStore=/etc/ssl/certs/java/cacerts -Djavax.net.ssl.trustStorePassword=changeit"`。
4. **Miuix 版本链**：Miuix 0.9.x 全系用较新 Kotlin 编译（0.9.1=Kotlin 2.3.21，0.9.2=Kotlin 2.4.0），且 AAR 声明 minCompileSdk=37（API 37 尚未发布稳定版）。本项目方案：**Kotlin 2.4.0 + 跳过 AAR metadata 检查**（`tasks.withType<CheckAarMetadataTask> { enabled = false }`，Miuix 实际只用到常规 API）。0.9.1 的 preference 签名是 `(checked, onCheckedChange, title)` 与 0.9.2 不同，0.9.1 没有 squircle 模块——**直接用 0.9.2 最省事**。
5. **Miuix 0.9.2 发布物缺失**：AAR 里 `Badge` 组件与 `Home` 图标缺失（源码有、发布物没有）。已规避：状态标签用 Text+颜色实现，导航栏用 `Alarm/Timer/ListView/Settings` 图标。别再用 Badge/Home。
6. **Zepp 平台风控**：刷步接口偶发 401（历史记录里有"登录获取accessToken失败 401"），属平台侧限制，非本服务 bug；失败记录会以 success=false 入库，便于排查。
7. **免费部署形态**：本机 FastAPI + cloudflared 免费隧道（用户点名 CF，token 见 §6）；代码保持 Docker 可迁移，后期可能换海外服务器。
8. **APK 构建状态**：`assembleDebug` 已成功产出 32.7MB APK（包名 com.demu.steps，minSdk 33，versionName 0.1.0，debug 签名）。

---

## 6. 敏感信息获取

本文档与仓库内**没有任何凭据原文**。接手者需要以下凭据时，向作者（酷安@翰德姆 / GitHub wjx2951874）单独索取：

| 凭据 | 用途 | 存放方式建议 |
|---|---|---|
| GitHub PAT | 推送本仓库 / 读 HyperFlow（仅作者授权范围内使用） | 环境变量 `GH_TOKEN`，不落文件 |
| Cloudflare token | cloudflared 免费隧道部署 | 环境变量 `CF_API_TOKEN`，不落文件 |
| `DEMU_JWT_SECRET` / `DEMU_ZEPP_ENC_KEY` | 后端 JWT 签名 / Zepp 凭据加密 | `.env`（gitignore），部署前必须从 dev 默认值改掉 |
| 真实 Zepp 测试账号 | 端到端验证刷步 | 仅作者掌握，验证时向作者索取 |

**安全红线**：任何凭据一旦被 commit 进 git 历史，必须视为已泄露并立即作废重发。

---

## 7. 目录速览

```
demu-steps/
├── backend/            # FastAPI 服务（app/ 源码 + run.py + requirements.txt）
├── demu-auth/          # 统一 Demu 账户包（demu_auth/）
├── web/                # HyperOS 风格网页端（index.html，静态托管）
├── android/            # Miuix 原生 APK（Kotlin + Compose + Miuix 0.9.2）
├── vendor/mimotion/    # Zepp 官方协议刷步库（GPL-3.0，submodule 形式 vendor）
├── data/               # SQLite 数据（gitignore，含加密 Zepp 凭据）
├── docs/PROGRESS.md    # 进度文档
└── .env.example        # 环境变量模板（真实密钥不入库）
```
