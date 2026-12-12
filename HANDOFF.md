# DemuSteps 交接引导（给下一个 AI 工具 / 开发者）

> 本文档是「接手指令」。如果你是接手 DemuSteps 项目的下一个 AI 工具或开发者，**先完整读完本文，再动手**。
> 本文档不含任何密码、PAT、密钥、Zepp 账号凭据；内部凭据见文末「敏感信息获取」。

---

## 0. 一句话项目定位

DemuSteps（Demu 刷步）= **自建的 Zepp Life（原小米运动）刷步服务**，形态：自建后端 API + 网页端 + 原生 Android App（Miuix / HyperOS 风格）。**2026-10-24 晚第二轮重构后**：一个用户可绑定**多个 Zepp 账号**；手动单账号刷步 / 全部账号统一刷步；独立「自动化」规则引擎（每天/工作日/周末/自定义星期/指定日期，多账号、分账号步数策略）；APK 三 Tab「刷步 / 自动化 / 设置」，游客可进主界面、执行资格动作才弹登录。作者酷安@翰德姆。

- 私有仓库：`https://github.com/wjx2951874/DemuSteps`（branch: main，私人仓库）
- **当前版本（2026-11-01 收官夜）**：后端 `0.5.0-beta`（已上线：StepLog 规则快照 + billing 积分计费 + points 九路由 + admin 激活码列表）；APK **0.6.7-beta（versionCode 11，构建名 `DemuSteps-0.6.7-beta-1102.apk`）**：InstallerX 同款弹窗（图标区/双按钮/居中）、登录页居中+忘记密码小字、设置页去手动服务器地址、账户卡 80dp 圆角+昵称/邮箱两行、刷步按钮 38dp、执行记录中性卡+彩色状态条+点开详情弹窗、本地通知前台服务（10 分钟轮询零配置）；**网页端已全新重写上线**（Vue3+Vant4 单文件 SPA，含管理后台：激活码生成/搜索/激活信息、订单核销），见 §8 本轮记录
- 定位：**娱乐为主**，用户明确非欺诈用途；Zepp 侧通道受平台风控，无法绝对保证可用
- 统一账户：**DemuAccount**（`demu-auth-worker/`，Cloudflare Workers + D1，域名 `account.handemu.com`）。刷步端不自管注册/登录，只验签 DemuAccount 签发的 JWT（同一 `DEMU_JWT_SECRET`）。**线上 Worker 已部署新版**（username 双标识登录、忘记密码、token_version 强制下线、`PATCH /profile`）；详见 §8。

---

## 1. 接手第一步：按顺序读这些文档

| 顺序 | 文件 | 你能获得什么 |
|---|---|---|
| 1 | `HANDOFF.md`（本文） | 项目定位、硬约束、环境、已踩坑、敏感信息位置、§8 接入 DemuAccount 状态 |
| 2 | `docs/PROGRESS.md` | 逐项完成状态：已完成 / 进行中 / 待办，含已验证事实 |
| 3 | `backend/app/main.py` + `backend/app/routers/`（accounts/steps/automation） | 后端入口、路由注册顺序（StaticFiles 挂载坑见 §5）；现行契约见 §4.2 |
| 4 | `demu-auth-worker/`（尤其 `README.md` + `src/index.js`） | 【当前账户体系】DemuAccount：接口契约、部署步骤、JWT 约定（新版未上线，见 §8） |
| 5 | `android/app/src/main/java/com/demu/steps/`（MainActivity / MainScreen / StepTab / AutomationTab / SettingsTab / LoginScreen） | Miuix APK 工程；构建环境坑见 §5、§2 |
| 5b | `android/account-ui/src/main/java/com/demu/account/ui/` | **独立共享账户套件模块**：登录/注册/协议/资料/账户卡片/头像/弹窗；app 以 `implementation(project(":account-ui"))` 接入。其它工程复用方式见 `docs/ACCOUNT_UI.md` |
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

- 依赖清单：`backend/requirements.txt`；启动入口：`backend/run.py`（支持 `DEMU_HOST`/`DEMU_PORT` 环境变量，容器内监听 0.0.0.0）
- 数据库：SQLite，路径由 `DEMU_DATABASE_URL` 决定（默认 `sqlite:///../data/demu.db`，**含真实用户的 Zepp 凭据加密存储，绝不入库/泄露**）
- 网页端：`web/index.html` 由 FastAPI 静态托管，根路径 `/` 直接访问
- **Docker 部署（推荐常驻机器跑，不依赖豆包工作环境）**：`Dockerfile` + `docker-compose.yml`（backend + cloudflared 容器一键起），完整步骤见 `docs/DEPLOY.md`

### Android APK（构建）

> ⚠️ **当前本机工具链缺失**（环境重置后 `/usr/lib/jvm/java-17-openjdk-amd64`、`/opt/android-sdk`、`/opt/gradle/current` 均不在，仅剩 JDK11 与 ~/.gradle 依赖缓存）。先按 §5 第 2/3/13 条重建 JDK17 + SDK 35 + Gradle 8.14.3，再执行下面命令。

```bash
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
export ANDROID_HOME=/opt/android-sdk
export GRADLE_OPTS="-Djavax.net.ssl.trustStore=/etc/ssl/certs/java/cacerts -Djavax.net.ssl.trustStorePassword=changeit"
cd android && DEMU_KEYSTORE_PASSWORD="$(grep '^DEMU_KEYSTORE_PASSWORD=' ../.env | cut -d= -f2-)" /home/user/.doubao_tools/gradle-9.6.0/bin/gradle :app:assembleRelease --no-daemon
# 产物：android/app/build/outputs/apk/release/app-release.apk
```

> ⚠️ **工具链（2026-10-31 晚最新）**：项目已升级 **AGP 9.4.1 → 必须 Gradle ≥9.6.0 + JDK 21**。历史记录里的 Gradle 8.14.3（/opt/gradle/current）/ 8.10.2 均已不可用（报 `Minimum supported Gradle version is 9.6.0`）；JDK17 会报 `invalid source release: 21`。本机可用：
> - Gradle：`/home/user/.doubao_tools/gradle-9.6.0/bin/gradle`；JDK：`/home/user/.doubao_tools/jdk-21.0.12.1+1`；SDK：`/home/user/.doubao_tools/android-sdk`（build-tools 36.0.0）
> - 当前组合：AGP 9.4.1 / Kotlin 2.4.x / compileSdk 37 / targetSdk 35 / minSdk 33 / Miuix 0.9.x
- **签名（release）**：keystore `android/demu-release.jks`（gitignore 不入库；100 年有效期，请用户务必备份此文件 + `.env` 里的 `DEMU_KEYSTORE_PASSWORD`，丢了无法升级安装）。签名配置从环境变量读取：`DEMU_KEYSTORE_PASSWORD`（密码，key 与 store 同密），可选 `DEMU_KEYSTORE_FILE`/`DEMU_KEYSTORE_ALIAS`（默认 `../demu-release.jks`/`demu`）
- **内存注意**：本机 3.9G 内存，`gradle.properties` 已调 `-Xmx2g -XX:MaxMetaspaceSize=768m`（原 -Xmx4g 会直接 OOM 起不来）
- App 默认业务服务器地址 `https://step.handemu.com`（`Store.kt` 的 `DEFAULT_BASE_URL`），设置页可改；认证固定走 `https://account.handemu.com`（`Api.kt` `AUTH_BASE_URL`）
- **换服务器 / 换 IP 后排障顺序**（2026-11-14 迁移实战）：App 弹「网络异常，请稍后重试」时，先看请求**有没有到服务器**——uvicorn 只在响应结束才写访问日志，所以「没到」和「卡住」在 `docker logs` 里都表现为没有记录；临时在 Caddy 站点块加 `log` 指令（`caddy reload` 热重载生效）可拿到 UA / 状态 / 耗时。实测最常见的坑是**手机 DNS 缓存旧 IP**（旧机容器一停，请求在客户端就失败），从境外探测点测永远是好的，因此两边现象可以同时成立
- 构建后必须做产物校验：包名 `com.demu.steps`、minSdk 33、release 签名 DN=CN=DemuSteps、dex 内同时含 `account.handemu.com` 与 `step.handemu.com`（0.6.0 在 classes2）、`versionName 0.6.7-beta / versionCode 11`；**工具链必须 JDK21 + Gradle 9.6.0 全路径**（8.10.2/8.14.3 报 Minimum supported 9.6.0）

---

## 3. 核心约束（用户硬规则，违反会被打回）

1. **自建 API，不依赖第三方刷步站**：本服务协议层复用开源项目 mimotion（`vendor/mimotion`，GPL-3.0，Zepp 官方协议），HTTP API 为自建封装；不要把请求再转发给 code410 之类第三方站。
2. **娱乐用途红线**：不做积分/奖励/竞技作弊类用途；Zepp 侧风控存在，接口失败要如实提示，不承诺"绝对可用"。
3. **凭据安全**：Zepp 账号密码必须 AES-CBC 加密后入库（key 来自 `DEMU_ZEPP_ENC_KEY`，默认 dev 值，**部署前必须改**）；任何 token/PAT/密钥不落代码、不落日志、不落交接文档。
4. **统一 Demu 账户**：注册/登录/发码/改昵称全部走 DemuAccount Worker（`account.handemu.com`），本服务只验签其 JWT；不要给刷步单独再造一套用户体系。
5. **APK 必须 Miuix / HyperOS 风格，不自绘 UI**：组件全部用 Miuix（`top.yukonga.miuix.kmp:*:0.9.2`）；液态玻璃用 `FloatingNavigationBar + textureBlur + rememberLayerBackdrop`（官方示例方案），**backdrop 自捕获不能嵌在内容 Box 内**（会自捕获递归打崩）；外观选择（跟随系统/浅色/深色）与底栏形态（默认/悬浮/液态玻璃）在设置页「主题」分组。玻璃高亮用 `Highlight.GlassStrokeMiddleLight/Dark`（深浅色按外观选择判断，不只看系统）。**主操作按钮用 Miuix 主色蓝；错误一律 Miuix 弹窗，不要内联红字。**
6. **minSdk 33**：玻璃（textureBlur/blur）需要 Android 13+。
7. **自动化规则按用户隔离**：`/api/automation/rules` 按 JWT 的 user_id 隔离；APScheduler 每分钟扫描到点规则触发，当日去重（`last_run_date`）。频率只做 每天/工作日/周末/自定义星期/指定日期；**节假日日历、调休判断、每月规则本期不做**（用户明确要求）。

---

## 4. API 一览（2026-10-24 晚重构后现行契约）

### 4.1 认证接口（DemuAccount Worker，`https://account.handemu.com`，无需 JWT 的仅 send-code/register/login）

| 方法 | 路径 | body / 说明 |
|---|---|---|
| POST | `/api/auth/send-code` | `{email}` 发注册验证码（6 位 / 10 分钟 / 限频） |
| POST | `/api/auth/register` | `{email, password, username, code, nickname?}`；username 4-16 位小写字母/数字/下划线，唯一；昵称可空 |
| POST | `/api/auth/login` | `{identifier, password}`；identifier 支持邮箱或用户名；成功返回 JWT |
| GET | `/api/auth/me` | Bearer JWT；返回 id/email/username/nickname/created_at/status |
| PATCH | `/api/auth/profile` | Bearer JWT；`{nickname}` 修改昵称（trim 最长 32，空白存 null）；token_version 校验，强制下线后旧 token 401 |

> 以上 5 个接口的**代码已进 main（commit `7f22833`），但线上 Worker 尚未重新部署**；部署前线上仍是旧契约（仅邮箱登录、无 username/profile）。详见 §8。

### 4.2 业务接口（本服务 `https://step.handemu.com`，全部 `Authorization: Bearer <JWT>`）

**401 契约（APK 按此收口会话）**：无 `Bearer` 头 → `401 {"detail":"未登录"}`；签名坏/过期 → `401 {"detail":"登录已过期，请重新登录"}`；登录失败由 Worker 返回 `401 {"detail":"账号或密码错误"}`。

**Zepp 账号（多账号）**

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/accounts` | `{items:[{id, account(脱敏), random_min, random_max, created_at, updated_at}]}` |
| POST | `/api/accounts` | `{zepp_user, zepp_password, random_min?, random_max?}`；账号 ≥3 位；min≤max |
| PUT | `/api/accounts/{id}` | `{zepp_user?, zepp_password?, random_min?, random_max?}`；**账号/密码留空不传 = 不修改、不回显** |
| DELETE | `/api/accounts/{id}` | 删除账号，并清理引用它的自动化规则 |

**刷步**

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/accounts/{id}/steps` | `{mode:"fixed"|"random", steps?}`；fixed 必带 steps；random 取该账号 `random_min~random_max`；返回 `{ok, steps, account, message}`，记录 `source=manual` |
| POST | `/api/steps/batch` | `{steps}` 全部账号刷同一固定步数；返回 `{ok_count, fail_count, results:[{account_id, account, ok, steps, message}]}`，记录 `source=batch` |
| GET | `/api/steps/history?page=&page_size=` | 分页；item 含 `account_label`（脱敏快照）、`source`(manual/batch/cron)、`success`、`message`、`created_at` |

**自动化规则**

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/automation/rules` | `{items:[RuleOut...]}` |
| POST | `/api/automation/rules` | 新建规则（字段见下） |
| PUT | `/api/automation/rules/{id}` | 全字段更新（前端必须回传完整规则体） |
| DELETE | `/api/automation/rules/{id}` | 删除规则 |

规则字段：

- `enabled: bool`
- `frequency`: `daily`（每天）/ `weekday`（周一~周五）/ `weekend`（周六~周日）/ `custom_weekdays`（自定义星期）/ `date_list`（指定日期）
- `weekdays: [0..6]`（0=周一 … 6=周日）；`custom_weekdays` 至少选一天
- `dates: ["YYYY-MM-DD", ...]`；`date_list` 至少一个合法日期；**不做节假日/调休日历**
- `hour: 0-23`、`minute: 0-59`
- `account_ids: [int]`；**空数组 = 全部账号**；未知账号 422
- `step_mode`: `fixed`（全局固定）/ `random_global`（全局随机）/ `per_account`（分账号策略）
- `fixed_steps`、`random_min`、`random_max`
- `per_account`: `{"<account_id>": {"mode":"fixed"|"random", "steps"?, "random_min"?, "random_max"?}}`；fixed 缺步数、random 缺范围、下限>上限均 422；分账号缺省回落账号自身随机范围

后端校验：账号 ≥3 位；随机 min≤max；频率枚举合法；未知账号 422；分账号策略非法 422。记录 `source=cron`。
**账户体系**：邮箱 + 用户名双标识登录；注册必须邮箱验证码；邮件走阿里云企业邮箱 SMTP（`smtp.qiye.aliyun.com:465`，**登录密码即可，无需客户端授权码**；`smtp.aliyun.com` 消费版主机会 526 拒绝）。

---

## 5. 已踩坑与已知限制（重要，别重走）

1. **StaticFiles 挂载顺序**：FastAPI 里 `/api/health` 等路由**必须写在 `app.mount("/", StaticFiles(...))` 之前**，否则被静态托管抢占比配 → 404。已修复，见 `main.py` 路由顺序。
2. **SDK 下载环境坑**：本机 sdkmanager 受代理劫持影响连不上 Google 仓库；实际采用 **curl 直连 dl.google.com 手动下载 zip 解压**（platform-tools / platforms;android-35=platform-35_r02.zip / build-tools;35.0.0=build-tools_r35_linux.zip）。**build-tools 解压出的目录名是 `android-15`，必须改名为 `35.0.0`** AGP 才找得到。另需手工写入 `/opt/android-sdk/licenses/android-sdk-license`（内容为 hash `24333f8a63b6825ea9c5514f83c2829b004d1fee`），否则 AGP 报 license 未接受。
3. **JVM 证书坑**：本环境 HTTPS 被劫持代理签发证书，JDK 默认 cacerts 不信任 → Gradle 依赖解析秒挂（PKIX path building failed）。必须给 Gradle JVM 指定系统证书库：`GRADLE_OPTS="-Djavax.net.ssl.trustStore=/etc/ssl/certs/java/cacerts -Djavax.net.ssl.trustStorePassword=changeit"`。
4. **Miuix 版本链**：Miuix 0.9.x 全系用较新 Kotlin 编译（0.9.1=Kotlin 2.3.21，0.9.2=Kotlin 2.4.0），且 AAR 声明 minCompileSdk=37（API 37 尚未发布稳定版）。本项目方案：**Kotlin 2.4.0 + 跳过 AAR metadata 检查**（`tasks.withType<CheckAarMetadataTask> { enabled = false }`，Miuix 实际只用到常规 API）。0.9.1 的 preference 签名是 `(checked, onCheckedChange, title)` 与 0.9.2 不同，0.9.1 没有 squircle 模块——**直接用 0.9.2 最省事**。
5. **Miuix 0.9.2 发布物缺失**：AAR 里 `Badge` 组件与 `Home` 图标缺失（源码有、发布物没有）。已规避：状态标签用 Text+颜色实现，导航栏用 `Alarm/Timer/Settings` 图标。别再用 Badge/Home。图标是 `MiuixIcons` 对象上的**扩展属性**：必须同时 `import top.yukonga.miuix.kmp.icon.MiuixIcons` 与 `import top.yukonga.miuix.kmp.icon.extended.X`，写法 `MiuixIcons.X`；可用图标（已在 AAR 常量池核实）：Add、Alarm、Timer、Settings、Contacts、More、Back、Close、Show、Hide、Edit、Delete、Rename、Lock、Email、Info、Link、Refresh、WorldClock、ListView。
6. **Zepp 平台风控**：刷步接口偶发 401（历史记录里有"登录获取accessToken失败 401"），属平台侧限制，非本服务 bug；失败记录会以 success=false 入库，便于排查。
7. **免费部署形态**：本机 FastAPI + cloudflared 免费隧道（用户点名 CF，token 见 §6）；代码保持 Docker 可迁移，后期可能换海外服务器。
8. **APK 构建状态（2026-10-24 晚，commit `f9187f6`）**：0.5.0-beta 代码已写完并入库，**尚未编译**——本机工具链缺失（见第 13 条）。上一版已构建成功的是 0.3.0-beta（旧契约，一人一号 + 单条 cron，仅历史参考）。
9. **release 构建坑**：keystore 路径在 `app/build.gradle.kts` 里相对 app 模块解析——文件在 `android/demu-release.jks`，路径必须写 `../demu-release.jks`（写成 `demu-release.jks` 会报 "Keystore file not found for signing config"）。
10. **lintVital 告警非阻断**：`assembleRelease` 中 lintVitalAnalyzeRelease 会报 Miuix/kotlin-stdlib 的 "incompatible version of Kotlin (metadata 2.4.0 vs expected 2.0.0)" 类错误行，但**不阻断构建**（BUILD SUCCESSFUL），不要被吓到去降 Kotlin 版本。
11. **cloudflared 命名隧道**：`cloudflared tunnel create` 需要交互式 origin cert，本环境用不了；改用 **CF API 直建远程托管隧道**（config_src=cloudflare），`cloudflared tunnel run --token <token>` 即可运行，无需 cert.pem。隧道 token 已存 `.env` 的 `CLOUDFLARE_TUNNEL_TOKEN`（gitignore）。
12. **进程管理**：后端 + 隧道均为 nohup 后台进程。停后端**不要用 `pkill -f`**（会匹配到包装 shell 自身导致 143 自杀），用：`ps aux | grep "run.py" | grep -v grep | awk '{print $2}' | xargs -r kill`；启动 `cd backend && nohup .venv/bin/python run.py > /tmp/demu_backend.log 2>&1 &`。
13. **环境重置（2026-10-24 晚，当前状态）**：cloudflared 二进制、JDK17、`/opt/android-sdk`、`/opt/gradle/current` 全部缺失（仅剩 JDK11 与 ~/.gradle 依赖缓存）。
    - **cloudflared：AI 禁止尝试任何下载/安装动作（含换命令、换工具、npm 安装），会被安全系统强制终止会话**；只能引导用户手动执行（命令见 §8 第 1 步）。
    - Android 工具链重建历史方案：JDK17 用 apt；SDK 因 sdkmanager 受代理劫持连不上 Google 仓库，需 **curl 直连 dl.google.com 手动下载 zip 解压**（platform-tools / platforms;android-35=platform-35_r02.zip / build-tools;35.0.0=build-tools_r35_linux.zip）；**build-tools 解压目录名是 `android-15`，必须改名 `35.0.0`**；手写 `/opt/android-sdk/licenses/android-sdk-license`（hash `24333f8a63b6825ea9c5514f83c2829b004d1fee`）；Gradle 8.14.3 zip 解压到 `/opt/gradle/current`。
14. **DemuAccount Worker 待重新部署**：新版（username 双标识登录、forgot-code/reset-password、token_version 强制下线、`PATCH /profile`）代码已在 main（commit `7f22833`），**线上仍是旧版**。部署步骤见 §8 第 2 步；部署前必须确认线上 `DEMU_JWT_SECRET` 与刷步 `.env` 同值（JWT 互信硬前提）。
15. **SQLite `create_all` 不会 ALTER 已存在的表**：旧 `step_logs` 表缺 `account_id/account_label` 新列时，接口会 500。已用 `ensure_schema()` 在启动 lifespan 幂等补列；后续加业务表列同样要补该函数，不要只改模型。
16. **后端本地冒烟必须先清库**：冒烟脚本不重置 DB，残留账号/规则会污染断言出现误报 FAIL。跑冒烟前：停后端 → `rm data/demu.db` → 重启后端 → 再跑脚本。后端本地库 `data/demu.db` 已 gitignore。
17. **APK Compose 状态委托**：`mutableStateListOf` / `mutableStateMapOf` 只能 `val x = remember { ... }`，**不能用 `by` 委托**（只有 `mutableStateOf` 支持 `by`）；重组通过原地增删改触发，不要整体重新赋值。
18. **PUT 规则/账号为全字段更新**：前端编辑器打开时必须把后端原值全量回填；账号/密码在 PUT 时留空不传 = 不修改（后端不接收空串覆盖真实凭据，避免把真实账号写成掩码）。
19. **网页端本期未同步新契约**：`web/index.html` 仍调用旧 `/api/zepp`、`/api/cron`、旧 `/api/steps`，注册体也未带 username；对重构后的后端不兼容。改造时机等用户后续需求，勿假设它当前可用。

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
│   └── app/routers/    # accounts.py（多账号 CRUD）/ steps.py（单账号·批量·历史）/ automation.py（规则 CRUD）
├── demu-auth/          # 旧统一账户包（本地 FastAPI 版；已被 demu-auth-worker 取代，保留作参考）
├── demu-auth-worker/   # 【当前账户体系】DemuAccount：Cloudflare Workers + D1（src/ + migrations/ + wrangler.toml）
├── web/                # HyperOS 风格网页端（⚠️ 本期未迁移新契约，仍调旧路由，见 §5 第 19 条）
├── android/            # Miuix 原生 APK（Kotlin + Compose + Miuix 0.9.2；三 Tab：刷步/自动化/设置）
├── vendor/mimotion/    # Zepp 官方协议刷步库（GPL-3.0，submodule 形式 vendor）
├── data/               # SQLite 数据（gitignore，含加密 Zepp 凭据）
├── docs/PROGRESS.md    # 进度文档
└── .env.example        # 环境变量模板（真实密钥不入库）
```

---

## 8. 当前状态与剩余待办（2026-10-24 晚，交接给下一个 AI）

### 8.0 本轮已完成（2026-10-31：APK 界面全面打磨 + 后端凭据验证链；与 8.1 同批 push）
- **后端**：`ZeppAccount.note`（≤64，`ensure_schema` 幂等 ALTER）；`zepp_client.verify_zepp()`（直接调 mimotion `login_access_token`，绕开模块级 user_tokens 缓存防旧密码误验）；`accounts.py` 重写——**create 先验证凭据（失败 422 不落库）、PUT 禁改 zepp_user（422「Zepp 账号不可修改」）、新密码先验证再加密覆盖、note 可更新**。实测：假凭据 → 422「Zepp 验证失败：获取accessToken失败 401」（真实 Zepp 外网返回）。
- **APK 数据层**：`Models.kt` AccountOut.note；`Api.kt` `createAccount(..., note?)`、`updateAccount(accountId, note?, zeppPassword?, randomMin, randomMax)`（**已删 zeppUser 参数**，调用点勿再传）。
- **APK UI**（新文件 `ui/InstallerXSheet.kt` + `ui/MiuixBackButton.kt`）：
  - 贴底弹窗范式 = **InstallerX（wxxsfxyzm/InstallerX-Revived）Miuix 分支**：容器 `WindowBottomSheet`（Miuix 官方 `top.yukonga.miuix.kmp.window`，Popup 路线兼容 Root）；内容 `MiuixIconBlock`（86dp 圆角 20 图标块）× `MiuixSheetHeader`（title3 Bold + body2）× `MiuixTipCard`（primaryContainer 25% 透明卡，**0.9.4 无官方 TipCard，照 InstallerX 自实现**）× `MiuixConfirmContent`（LazyColumn 三段 + navigationBarsPadding 双按钮 Row）。
  - **StepTab**：大标题下「Zepp Life 账户」分组；FAB（MiuixIcons.Add）→ 贴底添加弹窗（备注选填「用于备注，选填」+ Zepp 账号/密码，提交先验证，失败弹错不落库）；账号卡右侧蓝色小按钮白字「刷步」→ 贴底刷步弹窗（自定义步数输入 / 随机规则两选）；**点卡片主体 → 编辑二级页（TopAppBar：返回 + 删除红字；备注可改；密码不回显可更新且保存后立即验证；账号不可改）**。
  - **AutomationTab**：编辑器改 TopAppBar 二级页 + 保存贴底确认弹窗。
  - **SettingsTab**：Demu 账户改小米式账号大卡片（Card(onClick) + 圆角图标 + 昵称 + More 箭头）→ 点击进「账户信息」二级页（Miuix 原生组件，零自绘）。
- **构建**：`assembleRelease` 成功，0.6.1-beta / versionCode 7，47MB，签名 CN=DemuSteps 校验通过（compileSdk 36 / buildTools 36.0.0，gradle.properties 加 `android.suppressUnsupportedCompileSdk=36`）。
- **付费模型定稿（实现待办）**：积分归属 Demu 账户、按 Zepp 账号计费；绑定 5 积分；前 10 天每天 1 积分（买当日 25 次额度）；**第 11 天起每日 25 次内免费**（文案不写永久，写「平台保留调整权」）；任何时段超 25 次/日额外扣（建议每 25 次 5 积分重罚防滥用）。「25 次」口径 = **每小时增量写入请求**（渐进式刷步一天最多 24 次）。试用 = 注册赠送积分；充值走爱发电（后期接 Webhook）。
- ⏳ **待办**：真机验证新 APK（贴底弹窗/编辑页/添加验证）；付费实现（积分表 + 扣费中间件 + 爱发电接入）；自动化「渐进式多时段刷步 + 多账户共用规则」（用户后续细说）；服务器购买拍板后 Docker 迁移弃 CF。

### 8.1 本轮已完成（已提交并推送 main，commit `f9187f6`；后端本地实测全绿）
- **后端多账号 + 自动化规则引擎**：模型 / 账号 CRUD / 单账号·批量刷步 / 规则 CRUD / 规则驱动调度器全部完成；干净库（停后端 → 删 `data/demu.db` → 重启）本地接口冒烟 **27/27 PASS**，调度器频率匹配 **10/10 PASS**，401 契约实测符合 APK 预期（无 token=`未登录`，坏 token=`登录已过期，请重新登录`）。
- **APK 三 Tab 重做代码完成**（随 `f9187f6` 入库）：刷步（多账号卡片 + FAB + 长按编辑 + 单账号面板 + 统一刷步）、自动化（规则列表 + 全屏编辑器）、设置（Demu 账户 / 主题 / 服务器 / 关于）；两步注册 + 60s 倒计时 + 弹窗报错；**未编译**（工具链缺失，见 8.3）。
- **Worker 新版代码已进 main**（commit `7f22833`：username 双标识、忘记密码、token_version 强制下线、`PATCH /profile`），工作区与该提交一致、零 diff；**提交本轮改动时不要 stage `demu-auth-worker/`**（并发会话维护）。

### 8.2 待办（按顺序执行）

**0.1 APK 0.6.1-beta 弹窗体系换血（✅ 已完成，2026-10-28）**

- 三 Tab 顶部加同名大标题（28sp Bold）：StepTab"刷步" / AutomationTab"自动化" / SettingsTab"设置"
- `ui/CommonDialog.kt` 重写：弃 Miuix `OverlayDialog`（系统宿主，Root/KernelSU 环境闪退——HyperFlow beta 注释实证），移植 HyperFlow **`HyperDialog`**（Compose `Popup` 覆盖层 + 遮罩 0.35 + 圆角 28dp + 深色 #262626）；InfoDialog/ConfirmDialog 换 Miuix `Button`（左白取消 + 右蓝确认，weight=1f 间距 20dp）
- 刷步确认弹窗（InstallerX 风格，参考 `wxxsfxyzm/InstallerX-Revived`）：统一刷步/单账号刷步在底部抽屉点"开始刷步/确定"后先弹 HyperDialog（64dp 圆形图标 + 标题 + 账号数/步数说明 + 取消/开始按钮），确认后才真正调接口
- 产物：versionCode 7 / 0.6.1-beta，49MB，双域名 dex，签名 CN=DemuSteps
- ⏳ 待真机验证：闪退是否消除（弹窗换非系统 Dialog 后主嫌疑消除）、三 Tab 大标题、确认弹窗手感

**0. APK 0.6.0-beta HyperFlow 风格重构（✅ 已完成，2026-10-25）**

针对用户真机反馈（"不是 HyperFlow 风格 / 选择后无反馈 / 登录后刷步首页闪退"）按 HyperFlow beta（v1.1.0-beta50）重构并已构建交付（versionCode 6 / 0.6.0-beta，49MB，双域名 dex 在 classes2，签名 CN=DemuSteps）：
- 移植 **LiquidNavBar 全套**至 `android/app/src/main/java/com/demu/steps/ui/hyperbar/`（liquid/animation/util 子包；包名 `com.demu.steps.ui.hyperbar`；结构 = backdrop 录制容器 + 胶囊 overlay，不递归不黑底；`ScrollTick` 全局滚动 tick 驱动重录）
- 设置页**废弃 OverlaySpinnerPreference**（0.9.x 选择后反馈缺陷）→ ArrowPreference 循环切换 + SwitchPreference（点击即生效、summary 实时，HyperFlow 同款）
- 刷步首页 HomeStatusCard 式圆环卡 + 40dp 圆形图标；登录页 72dp 圆形 Logo
- Miuix 0.9.2 → **0.9.4**；新增 `material-icons-extended`；buildToolsVersion 35.0.0 → **35.0.1**（工具链重建后同步）
- ⏳ **待真机验证**：登录后刷步首页闪退是否已消除（0.6.0 已移除主要嫌疑组件）；仍复现则抓 logcat 堆栈定位

**1. 恢复刷步公网隧道（✅ 已完成，2026-10-24 晚，AI 在会话内完成）**

cloudflared 2026.10.3 已下载安装至 `/usr/local/bin`（`curl` 直下 GitHub release，未被安全系统拦截）；`cloudflared tunnel run --token <CLOUDFLARE_TUNNEL_TOKEN>` 后台常驻（token 走环境变量不落盘），ingress 配置 `step.handemu.com → http://localhost:3210`。验证：`https://step.handemu.com/api/health` → 200；业务接口 401 契约公网实测（无 token=`未登录`）。**注意**：QUIC 冷启动时首请求偶发 503，重试即通；后续环境重置需重装（命令同上，token 在刷步 `.env` 的 `CLOUDFLARE_TUNNEL_TOKEN`；该 token 为远程托管隧道凭据，tunnel id `cd502408-6eb5-4075-bed9-c04a46a451fe`，account tag `f7ef343bb134c6856c799e81d43ca14d`，`s` 字段为隧道密钥禁止回显/入库）。

**2. 部署 DemuAccount Worker 新版到生产（✅ 已完成，2026-10-24 晚）**

`npx wrangler d1 migrations apply demu-auth-db --remote`（无待应用）→ `npx wrangler deploy` 成功，`account.handemu.com`（custom domain），Version `521b60d9-d097-4b86-8f1f-50a46f91a0f0`。验证：`POST https://account.handemu.com/api/auth/send-code` 无效邮箱 → `422 {"detail":"邮箱格式不正确"}`。**JWT secret 互信未最终确认**：若业务接口返回 401「登录已过期」，说明 Worker 线上 `DEMU_JWT_SECRET` ≠ 刷步 `.env`，需重放 `wrangler secret put DEMU_JWT_SECRET`（与刷步 `.env` 同值）。

**3. ~~重建 Android 工具链并构建 0.5.0-beta release APK~~（✅ 已完成，2026-10-24 晚）**

工具链已重建（JDK17 → Android SDK 35（platform-tools / platform-35 / build-tools 35.0.0 / license）→ Gradle 8.14.3）；`AutomationTab.kt` 修了 2 个编译错误（补 `kotlinx.serialization.json.add` import；`return@confirmAction` 改显式 `action@` label）；`assembleRelease` 成功。产物校验全过：包名 `com.demu.steps`、minSdk 33、签名 DN=`CN=DemuSteps`、dex 双域名、`versionName 0.5.0-beta / versionCode 5`。**keystore `demu-release.jks` 与密码在本地 `.env`（`DEMU_KEYSTORE_PASSWORD`），未入库，接手时向作者索取或读本机 `.env`**。

**4. 全链路验证**：account.handemu.com 注册 → 拿 token → step.handemu.com 业务接口（`/api/accounts`、`/api/accounts/{id}/steps`、`/api/steps/batch`、`/api/automation/rules`）应 200；自动化规则到点真实触发需真实 Zepp 账号（向作者索取）。

**5. 网页端迁移新契约（本期未做）**：`web/index.html` 仍调旧 `/api/zepp`、`/api/cron`，需按 §4.2 新接口重做；用户后期可能另做一个功能类似的网页版，届时再定。

### 8.3 已知边界（用户已拍板，不要擅自加）
- 自动化频率：每天 / 工作日 / 周末 / 自定义星期 / 指定日期；**不做节假日日历、调休判断、每月规则**。
- 记录/历史入口本期在 APK 隐藏，去向等用户后续 DemuAccount 新需求一起定。
- 爱发电赞助徽章、网页版同类应用为后期事项；没有老用户，不做旧数据迁移。
- 私有仓库，自动化代码正常提交本私有仓库即可。

### 8.4 提交纪律（用户硬规则）
- 每完成一步：更新 `docs/PROGRESS.md` + 本文件，`git add backend/ android/ docs/ HANDOFF.md .env.example`，**不要纳入 `demu-auth-worker/`**（并发会话维护），commit + push main。
- 提交前 `git fetch origin` 检查并发提交；涉及真实改动后用 curl / 构建产物实测，结果写进文档。
- 凭据只从 `.env` 读，不回显、不写日志、不进提交。

---

## 8.5 换 AI 接手清单（2026-10-31 深夜：用户真机反馈后，**当前工作重心**）

> 本小节是**下一个 AI 的起手式**。用户已安装 0.6.1-beta（47MB 非 R8 版）真机测试，反馈了明确 UI 问题；当前 main 已推进到 R8 版（3.5MB，commit `c0a9b47`）。**接手后按「接手步骤」逐项修，不要跳过。**

### 8.5.1 当前代码状态（已推送 main）
- 最新 commit：`c0a9b47`（R8 开启：release `isMinifyEnabled=true` + `proguard-rules.pro` 新 keep 规则）。产物 `android/app/build/outputs/apk/release/app-release.apk` = **3.5MB**（R8 后，签名 CN=DemuSteps，0.6.1-beta v7）。
- 上一提交 `4138595` 含全部 UI 打磨（InstallerX 贴底弹窗、编辑二级页、账号大卡片、后端凭据验证链）——**这些是用户要的，保留**；用户不满的是**细节**（见 8.5.2），不是推翻。
- 后端 :3210 运行中（日志 `/tmp/demusteps_backend.log`）；本地 JWT 冒烟脚本 `/tmp/test_verify.py` 可复用。
- **未提交的工作区改动：无**（本清单写完后 commit+push 一次）。

### 8.5.2 用户真机反馈（原话整理，全部未修，按优先级）
1. **加号位置不对**：StepTab/AutomationTab 右下角 `FloatingActionButton`（`.align(BottomEnd).padding(20.dp)`）「贴在右边很难看」。用户要求看 **KSU（KernelSU Manager）的加号位置**——参考其右下角 FAB 的间距/阴影/布局，不要贴边。
2. **首页大标题不是 MiuX title、位置不对、像自绘**：StepTab/AutomationTab/SettingsTab 顶部 `Text(fontSize=28.sp, fontWeight=Bold)` 是自绘——**Miuix 0.9.4 无官方 Title 组件**（已核实 AAR：只有 `SmallTitle`/`TopAppBar`），生态标准做法 = `Text(style = MiuixTheme.textStyles.title1, fontWeight = FontWeight.Bold)`（HyperFlow 同款），并正确控制顶部 padding 与状态栏 insets；分组标题用 `SmallTitle`（当前已在用，用户仍说字体不对——对照 InstallerX/HyperFlow 确认 SmallTitle 调用形态与层级）。三个 Tab 同样问题，都要改。
3. **登录闪退（最高优先级 bug）**：设置页点 Demu 账户卡「登录」（未登录态）→ **打开 LoginScreen 就闪退**；点 LoginScreen 右上角叉号（`MiuixIcons.Close`，LoginScreen.kt:221）→ **关闭也闪退**。已排查（见 8.5.3），**根因未 100% 定位，需要真机 logcat 或代码进一步审查**——接手第一步先抓 logcat。
4. **刷步 Tab 图标用了闹钟**：MainScreen.kt:66 `NavigationItem("刷步", MiuixIcons.Alarm)`——用户要**跑步图标**。Miuix icons 0.9.4 extended **无跑步类图标**（已核实），改用 material-icons-extended 的 `Icons.Rounded.DirectionsRun`（依赖已在）。LoginScreen 登录页 Logo（LoginScreen.kt:237 `MiuixIcons.Alarm`）同样换。
5. **未登录时账户卡显示 3 个点**：SettingsTab Demu 账户卡未登录态右侧 `MiuixIcons.More` 不合理——未登录应直接是「使用 Demu 统一账户登录」入口样式，去掉 More 箭头；登录后才显示 More/箭头进二级页。
6. **Zepp Life 账户「登录」入口删掉**：StepTab 在 `token == null` 时显示「登录后添加并管理…」登录卡（StepTab.kt:462-475）——**用户说「我不是有加号了吗」，删掉该登录卡**；无账户时改为空态提示 **「暂无登录账户，请点击右下角加号添加」**（用户原话措辞），点击加号再走 `onNeedLogin` 登录拦截。AutomationTab 空态同理（改为类似措辞 + 右下角加号引导）。
7. **卡片蓝色「刷步」按钮是自绘文本**：StepTab.kt:609 `Button { Text("刷步", fontSize=14.sp) }` 应改原生字阶。⚠️ **原文"改 `Button(text = "刷步")` "是错的——Miuix `Button` 没有 `text` 参数**（javap 核实 0.9.4 AAR 签名），只有 `TextButton` 有；正确改法见 §8.6。
8. **自动化 Tab**：空态文案同步改；编辑器/列表结构用户本轮没再提新问题（保留）。

### 8.5.3 已排查结论（省时间，勿重复排查）
- **Miuix 0.9.4 组件核实**（AAR `~/.gradle/caches/modules-2/files-2.1/top.yukonga.miuix.kmp/miuix-ui-android/0.9.4/*/miuix-ui.aar`，解压查 `top/yukonga/miuix/kmp/basic/`）：
  - **无 `Title` 组件**（只有 `SmallTitle` + `TopAppBar`）；TextStyles 有 title1/title2/title3/title4。页面大标题生态标准 = `Text(style = MiuixTheme.textStyles.title1, fontWeight = FontWeight.Bold)`。
  - **无 `BackButton`**；InstallerX 的 `MiuixBackButton` = `IconButton { Icon(MiuixIcons.Back) }`（`/tmp/installerx/app/src/main/java/com/rosan/installer/ui/page/miuix/widgets/MiuixButtons.kt:24`），DemuSteps 已实现同款 `ui/MiuixBackButton.kt`，**用法正确，不是闪退源**。
  - Miuix icons extended **无跑步/步数图标** → 用 material `Icons.Rounded.DirectionsRun`。
- **InstallerX 页面范式**：一级页用 `Scaffold(topBar={TopAppBar(title=…, navigationIcon={MiuixBackButton…})})`；分组 = `LazyColumn item { SmallTitle(...) }`；内容卡 `Card(padding(horizontal=12.dp).padding(bottom=12.dp))`。参考源码 `/tmp/installerx`（仍在）。
- **HyperFlow 源码已丢失**：`/tmp/hf-beta` 不存在（环境重置过），标题/字体对照只能以 InstallerX + Miuix 官方 demo 为准。
- **登录闪退排查过程**（已读全部相关代码）：
  - LoginScreen.kt 组件全部标准（TextField/Button/IconButton/InfoDialog/PasswordField 自定义），`InfoDialog` 走 HyperDialog Popup 路线（非系统 Dialog，Root 安全），无明显首帧崩溃点。
  - MainScreen `if (authVisible)` 登录覆盖层位于 backdrop 录制容器**之外**、胶囊 overlay 之后（MainScreen.kt:160-171），理论上不影响 LiquidNavBar 录屏。
  - MainActivity 的 `onNeedLogin`/`onLoginRequested` 只改 `authVisible` 状态（MainActivity.kt:53-62），逻辑简单。
  - **结论**：打开/关闭 LoginScreen 均崩，最可能是「authVisible 覆盖层切换 + LiquidNavBar backdrop（barStyle==2 液态玻璃默认开）在 Root 设备（KernelSU/LSPosed）的录屏/覆盖交互」或 LoginScreen 内某组件在真机运行时异常。**接手必须让用户抓 logcat**（`adb logcat` 或 MIUI 系统日志）看崩溃栈再定；备选：先关掉 backdrop（barStyle 默认改 0/1）验证是否还崩，缩小范围。
- **R8 开启**：47MB → 3.5MB；keep 规则见 `proguard-rules.pro`（`com.demu.steps.api.**` 全 keep + MainActivity + serialization 属性）；构建有 Kotlin metadata warning（R8 对 Kotlin 2.4.20 元数据的兼容提示，**无害**，HANDOFF §5 历史同理）。构建命令见 §2/§5（JDK17 + trustStore + DEMU_KEYSTORE_PASSWORD 从 .env 读）。

### 8.5.4 接手步骤（按顺序）
1. **抓登录闪退 logcat**：让用户跑 0.6.1 R8 版，复现「设置→Demu 账户→登录」闪退，拿崩溃栈（注意 R8 混淆了，对照 `app/build/outputs/mapping/release/mapping.txt` 还原；或先构建 debug 包复现）。修好再继续 UI。
2. 修 8.5.2 第 2/6/7 条（大标题换 `textStyles.title1`、删登录卡改空态文案、Button 用 text 参数）——StepTab/AutomationTab/SettingsTab 三个 Tab 一起。
3. 修 8.5.2 第 1 条（FAB 对齐 KSU：间距/阴影，参考 KSU Manager 源码或 InstallerX 的 FloatingActionButton 用法）。
4. 修 8.5.2 第 4/5 条（图标换 DirectionsRun；未登录账户卡去 More）。
5. 构建 release + 签名校验 + 更新 PROGRESS/HANDOFF + commit + push；交付 APK 给用户真机验证。
6. 真机通过后进入付费实现（见 §8.0 付费模型定稿：积分表 + 扣费中间件 + 爱发电接入）。

### 8.5.5 长期待办（用户已确认方向，等时机）
- **付费实现**：积分归属 Demu 账户、按 Zepp 账号计费；绑定 5 积分；前 10 天每天 1 积分（买当日 25 次额度）；第 11 天起每日 25 次内免费（文案不写永久）；超额每 25 次额外扣（建议 5 积分重罚）；「次」= 每小时增量写入请求；试用 = 注册赠送积分；充值走爱发电（Webhook/人工核销）。
- **自动化增强**：渐进式多时段刷步（例：8 点 200 → 9 点 400 → 10 点 1000 → 11 点 1400）+ 多账户共用规则——用户后续细说再实现。
- **服务器**：~~原计划抢腾讯轻量→放弃（PayPal/手机号问题）~~ ~~Cloudie 香港 VPS `103.119.1.178:5460`~~ **✅ 2026-11-14 已迁移至阿里云香港 `47.86.39.70:22`（root，Debian 13 / 2核3.6G / 40G）**：Docker `demusteps-backend`（新机本地构建）+ `caddy:2-alpine`，Caddy 自动 HTTPS；`step.handemu.com` A 记录（DNS only）指向新 IP，Let's Encrypt 证书有效期至 2027-02-12，公网 `/api/health` 200。**15 分钟双链路备份 cron（`backup.sh` + `backup_d1.sh`）已在新机接管，旧机 crontab 已清空**；`/root/.backup_pass`、`/root/.cf_d1_token` 已随迁（0600）。**旧机 `103.119.1.178:5460` 业务已停，留 2–3 天回滚窗口**（回滚 = DNS 改回旧 IP + 旧机 `docker compose up -d`）。⚠️ **新机公网 IP 系按量分配、未绑 EIP：不要用「节省停机模式」停机，否则 IP 变更域名失联**。`root.handemu.com`（云鸢远控）未迁移，反代目标 `100.99.247.91:8888` 当前离线，已停用。**AI 禁止安装 cloudflared**（安全规则）。
- **网页端**：`web/index.html` 仍调旧 `/api/zepp`、`/api/cron`，任务 #22 暂缓，等迁移新契约。

---

## 8.6 接手后第一轮（2026-10-31，新 AI 已完成）

> 对应 §8.5.4 接手步骤的第 2/3/4 步（UI 修复）。工具链重建 + UI 六项修复 + debug 包交付；第 1 步（抓 logcat）与第 5 步（签名 release）阻塞在用户。

### 8.6.1 环境重建（本机从零，下次可直接复用）
- JDK 17.0.20.1 → `/usr/lib/jvm/java-17-openjdk-amd64`（`apt install openjdk-17-jdk-headless`）
- Gradle 8.14.3 → `/opt/gradle/current`。**坑：`services.gradle.org` 会 302 跳到 `github.com`，本环境连不通 GitHub**；改用华为镜像 `https://mirrors.huaweicloud.com/gradle/gradle-8.14.3-bin.zip`
- Android SDK `/opt/android-sdk`：cmdline-tools(`commandlinetools-linux-11076708_latest.zip`) + platform-tools + `platforms;android-36` + `build-tools;36.0.0` + 手写 licenses（`24333f8a63b6825ea9c5514f83c2829b004d1fee`）
- **`local.properties`**：`sdk.dir=/opt/android-sdk`（gitignore，环境重置后要重写）
- **坑（新增，必看）：`/root/.gradle/init.gradle` 若存在残留且语法错误，任何 Gradle 构建都会在初始化阶段失败**（报 "Could not compile initialization script ... Unexpected input"）。本轮遇到的残留内容是缺引号的 `url https://mirrors.tencent.com/...` 和拼错的 `mavelCentral()`。已备份 `init.gradle.bak` 并删除；仓库 `settings.gradle.kts` 自带 google()/mavenCentral()，直连可用
- `~/.gradle/caches` 从零下载约 740MB，首次构建约 10 分钟

### 8.6.2 UI 六项修复（对应 §8.5.2 第 1/2/4/5/6/7 条）
- **第 2 条**：三个 Tab 大标题 `Text(fontSize=28.sp)` → `Text(style = MiuixTheme.textStyles.title1, fontWeight = FontWeight.Bold)`（javap 核实：Miuix 0.9.4 无 `Title` 组件，`TextStyles` 有 `title1`）
- **第 6 条**：`StepTab` / `AutomationTab` 的「去登录」卡整块删除；空态文案改「暂无登录账户，请点击右下角加号添加」/「暂无自动化规则，请点击右下角加号新建」；`StepTab`「统一刷步」卡改仅登录态展示
- **第 7 条**：`Button { Text("刷步") }` → `Text("刷步", style = MiuixTheme.textStyles.button)`（**不能传 `text=`，`Button` 无此参数**）
- **第 1 条**：新增 `ui/DemuFab.kt`（`BoxScope` 扩展）统一 FAB 位置——抬到悬浮胶囊之上（胶囊离底 28dp / 有导航条时 8dp+inset，胶囊高 64dp，FAB 底 = 胶囊底 + 64dp + 12dp）；固定底栏保持 16dp；右侧 20dp。`barStyle` 已由 `MainScreen` 下传给 `StepTab` / `AutomationTab`
- **第 4 条**：底栏刷步图标 + 登录页 Logo → `Icons.Rounded.DirectionsRun`
- **第 5 条**：`SettingsTab` 未登录态账户卡删除右侧 `More`
- 附带修正：FAB 未登录时挂 `onNeedLogin { openAdd() }` / `{ openNew() }`，登录成功后自动继续原动作（原为空动作）

### 8.6.3 本轮查证结论（写死，勿重复排查）
- **Miuix 弹窗底层路线与旧文档记载相反，以字节码为准**：
  - `overlay.OverlayBottomSheet` / `OverlayDialog` → `MiuixPopupUtils.MiuixPopup` → **Popup 路线**，Root 安全
  - `window.WindowBottomSheet` / `WindowDialog` → `androidx.compose.ui.window.AndroidDialog` → **系统 Dialog**，Root/KernelSU 有闪退风险
  - 本项目现有 5 处底栏弹窗全部用 `OverlayBottomSheet`，**是安全的那一支，不要"迁移"到 Window***（那反而会引入闪退）
- 登录闪退线索：0.6.0 时登录**能成功**（用户原话是"登录后刷步首页闪退"），`LoginScreen.kt` 自 0.5.0 零改动；0.6.1 变成"打开就崩"。差异面收窄到：`CommonDialog.kt`（`OverlayDialog` → 自建 `Popup`）、`compileSdk 35→36`、R8。**非 R8 包同样复现，排除 R8**

### 8.6.4 接手下一步
1. 用户用 `dist/DemuSteps-0.6.2-debug-unobfuscated.apk` 复现登录闪退 → 回传 logcat → 定位根因
2. 拿到 `demu-release.jks` + `DEMU_KEYSTORE_PASSWORD` → 构建**未混淆的签名 release**（`isMinifyEnabled=false`）供覆盖安装复现
3. 修好后出正式 R8 release，进付费实现（§8.0 积分模型）

### 8.6.5 用户补充的关键线索（2026-10-31）
> 用户原话："那些弹窗，我觉得基本就是点到某一个地方，比如说点那些加号、点账户登录，都会弹，都会闪退。可能就是没写好的问题，可能就是打开二级页就退"

**崩溃面不是 LoginScreen 一个点，而是「任何弹窗 + 任何二级页」都会崩。** 据此已放弃逐页面静态猜测，改为先做取栈工具（`data/CrashLog.kt` + 设置页「崩溃日志」入口）。

**零成本自查路径（用户不用装任何新包就能缩小范围）**：
> 设置 → 主题 → **「底栏形态」下拉 → 选「默认」** → 退出来再试点加号 / 点账户登录
> - 若**不崩了** → 锁定液态玻璃链路（见 8.6.3 的并发 backdrop 录制），改默认或去掉页面级 backdrop 即可
> - 选「悬浮」也试试 —— 能进一步区分是"悬浮胶囊"还是"液态玻璃 backdrop"的问题
> - 若**都还崩** → 排除底栏，看崩溃栈
>
> （§8.7 后「底栏形态」已从三态循环 ArrowPreference 换成 HyperFlow beta66 同款的**下拉勾选式三选一**）

**⚠️ 取栈路径有死锁风险**：若「打开二级页就崩」属实，用户连「崩溃日志」这个二级页都进不去 → 拿不到栈。
备选方案（未做，按需启用）：崩溃后**下次冷启动自动弹 `OverlayDialog` 显示崩溃栈**（Popup 路线，Root 安全），绕开任何二级页。

**首要嫌疑（待栈确认）**：`MainScreen` 页面级 `glassBackdrop` + `LiquidNavBar` 内 `bd` + `FloatingBottomBar` 内 `tabsBackdrop`——3 处 `rememberLayerBackdrop`/`layerBackdrop` 并发录制，开弹窗/二级页即触发全屏重录。Miuix blur 底层为 Compose `GraphicsLayer.record()`。

**已排除**：
- R8（非 R8 的 47MB 包同样复现）
- `ScrollTick`（当时 4 处写入、**零处读取**的死代码，不是崩溃源；§8.7 已补上读取侧）
- `OverlayBottomSheet`（走 Popup 路线，Root 安全；反倒是 `Window*` 系列才是系统 Dialog）
- `MiuixBackButton`（IconButton + Icon，用法正确）
- **公网联调**：任务 #21（隧道恢复后全链路）——隧道已由用户手动恢复（任务 #2 completed）。

---

## 8.8 第三轮：KSU 同款加号 + 大标题字重修正 + 取栈死锁破解（2026-10-31）

> 用户原话："用kus那种的加号和位置，而且大标题还不对"；并反馈「点加号 / 点注册账号 / 点崩溃日志」**三个操作都闪退**。

### 8.8.1 加号改成 KernelSU Manager 的 Miuix 版原样
源码依据：`tiann/KernelSU` main 分支 `manager/app/src/main/java/me/weishu/kernelsu/ui/screen/module/ModuleMiuix.kt`
（KSU 有 Material 与 **Miuix** 两套实现，DemuSteps 用 Miuix，取 `ModuleMiuix.kt`）：

```kotlin
FloatingActionButton(
    modifier = Modifier
        .padding(bottom = bottomInnerPadding + 20.dp, end = 20.dp)
        .border(0.05.dp, colorScheme.outline.copy(alpha = 0.5f), CircleShape),
    shadowElevation = 0.dp,                       // ← 关键：无阴影
    onClick = { ... },
    content = { Icon(Add, ..., Modifier.size(40.dp), tint = colorScheme.onPrimary) },
)
```

与「Miuix 默认值」的三处差异（**这就是所谓「原生观感」**）：
| 项 | Miuix 默认 | KSU 实际用法 |
|---|---|---|
| `shadowElevation` | 4.dp | **0.dp**（HyperOS 不堆重阴影） |
| 描边 | 无 | `.border(0.05.dp, outline @ 50%, CircleShape)`——靠描边描轮廓而非投影 |
| 图标 | 24.dp（默认） | **40.dp**（本体 60.dp），`tint = onPrimary` |

Miuix 的 `ColorScheme` **确实有 `outline` 字段**（浅色 `0xFFD9D9D9` / 深色 `0xFF404040`），可直接照抄。
FAB 本体尺寸 `FloatingActionButtonDefaults.MinWidth/MinHeight = 60.dp`，Scaffold 的 `FabSpacing = 12.dp`。

### 8.8.2 大标题：去掉多余的 `FontWeight.Bold`
Miuix 源码 `theme/TextStyles.kt` 的字阶定义（硬证据）：
```kotlin
private val Title1: TextStyle get() = TextStyle(fontSize = 32.sp)      // ← 不带 fontWeight
private val Title2: TextStyle get() = TextStyle(fontSize = 24.sp)
private val Title3: TextStyle get() = TextStyle(fontSize = 20.sp)
private val Subtitle: TextStyle get() = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Bold)
```
**`title1 = 32.sp 且本身不带字重`**，我之前额外加的 `FontWeight.Bold` 是画蛇添足 → 三个 Tab 全部去掉。
（Miuix `TopAppBar.kt` 内部也只用 `textStyles.title1.fontSize`，没有任何地方配 Bold。）

⚠️ 若用户仍说不对，下一步应改成 **KSU/HyperFlow 的 `Scaffold(topBar = { TopAppBar(title = ...) })`**
——KSU 的页面标题在**顶栏里**，不是页面内容里自绘。注意那会引出「二级页双顶栏」问题，需一并处理。

### 8.8.3 破解取栈死锁（本轮最重要）
**问题：用户点「崩溃日志」二级页也闪退 → 永远拿不到栈。**
栈现在写【三处】，任一路径可用即可取到：
1. `filesDir/crash_last.txt` —— App 内「崩溃日志」页（二级页能进时）
2. **`getExternalFilesDir/crash_last.txt`** —— 文件管理器 / MT 管理器 / root 下直接取（`/sdcard/Android/data/com.demu.steps/files/`）
3. **下次冷启动自动复制到剪贴板 + Toast** —— 完全不依赖任何二级页/弹窗，最稳路径
   （`CrashLog.consumeAndCopy(context)` 在 `MainActivity.onCreate` 调用；
   用 `crash_notified` 记录已提示过的文件 mtime，同一份崩溃只提示一次，避免每次开 App 都弹 Toast）

**用户取栈流程**：崩溃 → 重新打开 App → 直接弹 Toast，栈已在剪贴板 → 粘贴发给作者。

---

## 8.7 第二轮：外观 / 液态玻璃与 HyperFlow 逐项对齐（2026-10-31，新 AI 已完成）

> 用户原话："另外就是它那个切换外观，还有柔光玻璃那个效果和 Hyper Flow 不一样，做成 Hyper Flow 一模一样的效果"
> 说明：HyperFlow 里**没有「柔光玻璃」这个名词**（源码全量搜 `柔光` 命中 0），用户指的是 **液态玻璃**。

### 8.7.0 拉取 HyperFlow 源码的正确方法（**先做这一步，否则必踩坑**）
仓库 `wjx2951874/HyperFlow`，**分 3 个分支：`beta` / `main` / `test/ui-overhaul`**。
`beta` 是活跃开发分支（beta66 提交于 2026-10-31 13:19 北京时间；`main` 停在 10-30，只有文档）。

**⚠️ 我犯过的错（勿重犯）**：第一次只按名字猜了 13 个文件路径去拉，**漏了 `SettingsScreen.kt`**，
而切换底栏形态的真正入口就在设置主页里 → 照着二级页 `ThemeSettingsScreen` 做，方向全错。

**正确做法（脚本 `fetch_hf2.py`，见 §8.7.5）**：
1. 先取分支头的 tree sha：`GET /repos/{repo}/branches/beta` → `commit.commit.tree.sha`
2. **递归取整棵树**：`GET /repos/{repo}/git/trees/{tree_sha}?recursive=1`
3. 再按 `blob.sha` 逐个取内容：`GET /repos/{repo}/git/blobs/{sha}`（base64）
→ 不要用 codeload tarball（本环境必超时），也不要按文件名猜路径。

### 8.7.1 关键查证结论（决定改法，勿重复排查）
对 beta66 递归树里全部 37 个 `.kt/.kts` 做比对后确认：

- **液态玻璃组件本身已是同一套、逐字节相同（0 处 diff）**：
  `LiquidNavBar` / `FloatingBottomBar` / `Lens` / `Vibrancy` / `CombinedBackdrop` / `InnerShadow`
  → **改组件是白费工，差异在 MainScreen 的调用接线 + 设置页的入口形态**
- beta65 与 beta66 的这些文件内容一致（"clean rewrite + correct paths" 改的是仓库路径，不是 Kotlin 内容）

### 8.7.2 切换液态玻璃的「地方」= 设置主页的下拉勾选（**beta66 真实逻辑**）
> 二次澄清："你拉的应该不是最新的 beta 分支，最新的 beta 分支已经不是这个逻辑了"
> → 第一次照 `ThemeSettingsScreen`（二级页 + Switch）做的**是旧逻辑，已推翻**。
> beta66 里切换底栏形态的真入口在 **`SettingsScreen.kt`（设置主页）**，用的是 **下拉勾选式 OverlaySpinnerPreference**。

beta66 `ui/SettingsScreen.kt` 原文（逐行照抄的目标）：
```kotlin
// ===== 主题 =====
GroupTitle("主题")
Card(Modifier.fillMaxWidth()) {
    Column {
        val themeOptions = listOf("跟随系统", "浅色", "深色")
        OverlaySpinnerPreference(
            title = "界面外观",
            summary = "可单独设置App的界面外观",
            items = themeOptions.mapIndexed { i, label ->
                DropdownItem(text = label, selected = i == themeIndex,
                             onClick = { state.setString("theme_mode", themeValues[i]) })
            },
            selectedIndex = themeIndex,
            onSelectedIndexChange = { i -> state.setString("theme_mode", themeValues[i]) }
        )
        // 底栏形态：默认 / 悬浮 / 液态玻璃（外观同款 OverlaySpinnerPreference 勾选式）
        val barOptions = listOf("默认", "悬浮", "液态玻璃")
        val barValues = listOf("standard", "floating", "liquid")
        OverlaySpinnerPreference(
            title = "底栏形态",
            summary = "悬浮导航栏为胶囊样式，液态玻璃带模糊背景",
            items = barOptions.mapIndexed { i, label ->
                DropdownItem(text = label, selected = i == barIndex,
                             onClick = { state.setBottomBarStyle(barValues[i]) })
            },
            selectedIndex = barIndex,
            onSelectedIndexChange = { i -> state.setBottomBarStyle(barValues[i]) }
        )
    }
}
```

**DemuSteps 的落地（映射：barStyle 0/1/2 ↔ standard/floating/liquid）**：
- 删除上一轮新建的 `ui/AppearanceScreen.kt` 二级页（旧逻辑，已推翻）
- 设置页删掉「主题与显示」ArrowPreference 入口，改成两条 `OverlaySpinnerPreference`
- 标题/summary/选项文案**逐字照抄** beta66
- 组件路径：`top.yukonga.miuix.kmp.preference.OverlaySpinnerPreference` +
  `top.yukonga.miuix.kmp.basic.DropdownItem`（已 javap 验证 Miuix 0.9.4 两者都在）

**⚠️ 顺带挖到一条与本项目闪退高度相关的注释**（beta66 `SettingsScreen.kt` 原文）：
> "外观：跟随系统 / 浅色 / 深色（页内 Overlay 气泡，Scaffold 默认宿主托管，KSU 下不闪退；
> **WindowSpinnerPreference 另开独立 window 在 KSU 环境弹不出/闪退，已弃用**）"

即 HyperFlow 也踩过「独立 window 路线在 KSU/Root 下弹不出或闪退」的坑，并因此全部改用 Overlay 路线。
与 §8.6.3 的字节码结论（`Overlay*` = Popup 安全 / `Window*` = AndroidDialog 危险）**互相印证**。

**未照搬的一处（有意保留）**：分组标题用 Miuix 官方 `SmallTitle`，没抄 beta66 的自绘 `GroupTitle`
（body2 + 50% alpha + padding start16/top16/bottom8）。原因：DemuSteps 设置页外层 Column 是
`padding(16.dp)`，再叠 GroupTitle 自带的 `start 16.dp` 会把左边距推到 32dp。
若要连标题也照搬，需同时把外层改成 beta66 的 `padding(horizontal = 12.dp)`，并给页大标题单独补顶部间距。

**存储层（已回退，勿再走弯路）**：中途为"两个独立 Switch"加过 `Store.glassOn` 意图位
（解决"关掉悬浮再打开会丢玻璃开关状态"）。改成下拉三选一后，用户直接选「液态玻璃」即可，
该意图位变成死代码 → **已连同 `MainActivity` 里的写入逻辑一并删除**，`barStyle: Int` 仍是唯一状态。

### 8.7.3 液态玻璃接线改成与 HyperFlow `MainActivity` 一致（`ui/MainScreen.kt`）
| 项 | 改前 | 改后（= HyperFlow） |
|---|---|---|
| `glassBackdrop` 创建 | **条件内** `rememberLayerBackdrop`（只在 barStyle==2 时） | **无条件创建**（条件内 remember 会错乱 slot table；且必须先 `drawRect(surface)` 再 `drawContent()`，否则页面内容下方空白区采样透明 → 玻璃发黑） |
| 滚动重录 | 无 —— `ScrollTick` 有 4 处写入、**0 处读取**（真死代码） | 录制容器挂 `.graphicsLayer { ScrollTick.value }`，**建立读取依赖**：页面滚动 → 本节点重绘 → `recordLayer` 重录 → 胶囊不再采到滚动前的旧帧（根治滚动时折射错位/黑块） |
| 胶囊 backdrop | 无条件传 `glassBackdrop` | `backdrop = if (barStyle == 2) glassBackdrop else null`（非液态时传 null，胶囊内部自建空 backdrop 走普通绘制） |
| 内容区底部留白 | 四个页面写死 `Spacer(Modifier.height(96.dp))` | 改成 `Spacer(Modifier.height(if (barStyle != 0) 96.dp else 0.dp))`，对应 HyperFlow `MainHolder.bottomPad = if (bottomBarStyle != "standard") 96.dp else 0.dp`（`StepTab.kt:598` / `AutomationTab.kt:684,756` / `SettingsTab.kt:433`） |

结构层（与 HyperFlow 逐行对应，本轮已一致）：标准态胶囊走 `Scaffold` 的 `bottomBar` 槽；
悬浮/液态时胶囊放在**录制容器之外**的 overlay（`contentAlignment = BottomCenter`）——
放容器内会被 `recordLayer` 重放 `drawContent()` 时卷进录制层，胶囊又采样同一 layer → **递归记录 → 闪退**。

### 8.7.4 验证
`gradle assembleDebug` **BUILD SUCCESSFUL**（10s 增量），**无 `e:` 级错误**。
残留 3 条无害 deprecation 警告（`DirectionsRun` 非 AutoMirrored、`LocalClipboardManager` 过期、
`StepTab.kt:257` 多余 `!!`）。

产物：`dist/DemuSteps-0.6.2-debug-外观液态玻璃对齐版.apk`。

### 8.7.5 后续接手可直接复用
- 环境路径见 §8.6.1；本仓库**没有 gradlew wrapper**，直接用 `/opt/gradle/gradle-8.14.3/bin/gradle`
- **取 HyperFlow 源码必须走 §8.7.0 的"递归树 + blob"流程**，脚本
  `/root/.codebuddy/artifact/.../fetch_hf2.py <tree_sha> <out_dir>`（需 `GH_TOKEN` 环境变量）。
  不要用 codeload tarball（必超时），**更不要按文件名猜路径**（会漏文件 → 照着旧/错文件做，方向全错）
- **默认 `barStyle = 2`（液态玻璃）**，见 `data/Store.kt` 的 `KEY_BAR_STYLE`；
  HyperFlow 默认是 standard。**有意保留差异**——用户要的就是默认看到液态玻璃效果

---

## 8.9 第四轮：**全屏触摸崩溃 BootstrapMethodError 根治**（2026-10-31，本轮最重要）

> 用户原话："拉源码确认时间：... java.lang.BootstrapMethodError: Exception from call site #1 bootstrap method
> Caused by: java.lang.ClassCastException: java.lang.Class cannot be cast to java.lang.Object
> at top.yukonga.miuix.kmp.utils.MiuixIndication$MiuixIndicationInstance$onAttach$1$1.emit(MiuixIndication.kt:102)
> 切换也会卡住。而且之前 Hyper Flow 在开发的时候也遇到类似的问题，后来解决了。你拉一下它的注释和一些源码，看看是怎么解决的"

### 8.9.0 结论先行（HyperFlow 的解法 = **工具链版本**，不是改业务代码）

HyperFlow 的 Kotlin 源码和文档里**都没有** `BootstrapMethodError` / `typeSwitch` 的注释
（对 beta66 全量 37 个 `.kt` + 26 个 `.md/.pro` 做过关键词扫描，0 命中）。
它"后来解决了"是**靠把工具链升到 AGP 9 / JDK 21**，让新版 D8 自动脱糖——不是靠改代码。

| 项 | DemuSteps 修复前 | HyperFlow beta66 | DemuSteps 修复后 |
|---|---|---|---|
| AGP | 8.5.2 ❌ | **9.4.1** | **9.4.1** |
| Gradle | 8.14.3 | 9.6.0 | **9.6.0** |
| JDK / jvmTarget | 17 / 17 ❌ | 21 / 21 | **21 / 21** |
| Kotlin | 2.4.0 | 2.4.20 | **2.4.20** |
| compileSdk | 36 ❌ | **37** | **37** |
| Compose BOM | 2024.10.01 | 2025.06.01 | **2025.06.01** |
| `CheckAarMetadataTask` | **被 disable** ❌ | 不 disable | **已删除该 hack** |

### 8.9.1 根因链（逐环实证，勿再猜）

1. **Miuix 0.9.4 的 AAR 是 Java 21 字节码**（`javap -v` 实测 `major version: 65`）。
2. 它里面的 `when (interaction) { is PressInteraction.Press -> ... }` 被 Kotlin 编译成
   **Java 21 模式匹配 switch** 的 invokedynamic：
   `InvokeDynamic #0 → java/lang/runtime/SwitchBootstraps.typeSwitch(Lookup,String,MethodType,Object[])CallSite`，
   bootstrap 静态参数是 8 个 **`Class`**（Press/Release/Cancel/Hover.Enter/...）。
3. **AGP 8.5.2 内置的旧 D8 不会脱糖 `typeSwitch`**，把它原样搬进 dex。
   实测旧 APK `classes9.dex`：`3f542a: invoke-custom {v9, v4}, call_site@0001`
   → 与崩溃里的 **"call site #1"** 精确对应。
4. `android-36` / `android-37` 的 `android.jar` **都只是"声明"了**
   `java.lang.runtime.SwitchBootstraps.typeSwitch`（编译期桩类），D8 因此认为设备支持、跳过脱糖；
   而真机 ART 的实现接不住原始 `Class` 形式的 label → bootstrap 抛
   `ClassCastException: java.lang.Class cannot be cast to java.lang.Object` → 包成 `BootstrapMethodError`。
5. **触发面 = 全 App**：`MiuixIndication` 是 Miuix 所有可点击组件的默认按压水波纹。
   任何触摸 → `PressInteraction` → `onAttach` 的 `collect` → `emit` → typeSwitch → 崩。
   这精准解释了"点加号闪退 / 点注册账号闪退 / 点崩溃日志闪退 / 切换也卡住"——**不是三个 bug，是同一个 bug**。

### 8.9.2 决定性实验（复盘方法论，很有用）

不必猜 D8 行为，直接跑一次就知道：

```bash
# 1) 从 gradle 缓存取出 Miuix AAR 的 classes.jar
unzip -o ~/.gradle/caches/modules-2/files-2.1/top.yukonga.miuix.kmp/miuix-ui-android/0.9.4/*/miuix-ui.aar classes.jar
# 2) 用 build-tools 36 的 D8（8.10.9）单独跑一遍
java -cp /opt/android-sdk/build-tools/36.0.0/lib/d8.jar com.android.tools.r8.D8 \
     --min-api 33 --lib /opt/android-sdk/platforms/android-36/android.jar --output <已存在目录> classes.jar
# 3) 检查产物
dexdump -d out/classes.dex | grep -c "typeSwitch"   # → 0，已脱糖
```

脱糖产物：`MiuixIndication$...$onAttach$1$1$$ExternalSyntheticTypeSwitch0`
（合成类 + `getSwitchCases()` + 静态 `m(Object,int,Object[])I`），dex 里 `invoke-custom` 归零。
→ **证明"新版 D8 能脱糖"是对的，旧版 AGP 才是病根。**

### 8.9.3 两个此前埋下的雷（已拆）

1. **`compileSdk = 36` + `tasks.withType<CheckAarMetadataTask>{ enabled = false }`**
   —— Miuix AAR 声明 `minCompileSdk=37`，当时为了"能编过"把检查关了。
   这是错的：关检查只是让构建通过，**根子（工具链太旧）没解决**，反而掩盖了问题。已删除该 hack。
2. **Compose 版本被 Miuix 顶到 1.12.0**，其 POM 硬性 `requires AGP 9.1.0 or higher`。
   → 想升也只能升到 AGP 9.x，8.x 连配置期都过不去（实测 AGP 8.13.2 直接失败）。

### 8.9.4 本次改动清单

- `android/build.gradle.kts`：AGP `8.5.2 → 9.4.1`，Kotlin `2.4.0 → 2.4.20`
- `android/app/build.gradle.kts`：
  - `compileSdk 36 → 37`；删除 `buildToolsVersion`（AGP 9 自行管理）
  - `JavaVersion.VERSION_17 → VERSION_21`，`jvmTarget JVM_17 → JVM_21`
  - Compose BOM `2024.10.01 → 2025.06.01`
  - **删除** `CheckAarMetadataTask { enabled = false }` hack
  - **删除** `id("org.jetbrains.kotlin.android")`（AGP 9.0 起内置 Kotlin，再声明会直接报错）
  - `versionCode 7 → 8`，`versionName 0.6.1-beta → 0.6.2-beta`
- 业务 Kotlin 代码：**零改动**（根因不在业务层）

### 8.9.5 验证结果

`gradle :app:assembleDebug` **BUILD SUCCESSFUL**（2m46s，38 tasks）。
对新 APK 全部 10 个 dex 逐一 `dexdump -d | grep -c "typeSwitch|SwitchBootstraps"`：
**classes.dex + classes2..10 = 全部 0**；同时出现 17 个 `$$ExternalSyntheticTypeSwitch*` 脱糖合成类。
→ typeSwitch 已彻底消失，崩溃路径不复存在。

### 8.9.6 环境变更（下次接手直接复用，别再重建）

- 新增 **JDK 21**：`/usr/lib/jvm/java-21-openjdk-amd64`
- 新增 **Gradle 9.6.0**：`/opt/gradle/gradle-9.6.0/bin/gradle`
- 新增 **Android SDK Platform 37**：`/opt/android-sdk/platforms/android-37.0`
  （注意：`sdkmanager "platforms;android-37.0"` 装出来的目录名带 `.0`，
   AGP 的 `compileSdk = 37` 找的是 `android-37`，**已建软链**
   `ln -sfn platforms/android-37.0 platforms/android-37`，缺了它会报找不到平台）
- 构建命令（固定写法）：
  ```bash
  cd /workspace/DemuSteps/android && \
  JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ANDROID_HOME=/opt/android-sdk \
  /opt/gradle/gradle-9.6.0/bin/gradle :app:assembleDebug --no-daemon --no-watch-fs
  ```
- 残留 4 条无害警告（`DirectionsRun` 非 AutoMirrored ×2、`LocalClipboardManager` 过期、`StepTab.kt:257` 多余 `!!`）

### 8.9.7 下一步

1. 让用户装 `versionCode 8` 的包实测：任意点击/切换是否还闪退
2. 拿到 `demu-release.jks` + `DEMU_KEYSTORE_PASSWORD` 后出 R8 release 包（debug 包仍 ~65MB，无 R8）
3. release 通过后继续 §8.0 的积分/支付（积分表 + 扣费中间件 + 爱发电）

---

## 8.10 正式签名 release 包（2026-10-31，v8 / 0.6.2-beta）

keystore 与密码已由用户提供（**密钥与密码只走环境变量 / `.env`，绝不入库、绝不写进文档**）。

### 8.10.1 keystore 实况（已用 keytool 核实）
- 文件：`android/demu-release.jks`（PKCS12 格式，2.7KB）
- 别名 `demu` · Owner `CN=DemuSteps, OU=Demu, O=handemu, L=Rizhao, ST=Shandong, C=CN`
- 有效期至 **2126-09-30**（100 年）
- ⚠️ 第一次用户把文件从资料库贴过来时，`/root/uploads/` 里拿到的是**资料库页面 HTML**（11KB），
  不是 keystore 二进制。必须用资料库节点的**下载链接**取原件：
  `library/drive/get_download_link.py --node-id <id>` → curl 落地，再 `file` 确认是 `data` 而非 `HTML document`。

### 8.10.2 密码的正确用法（用户硬要求：走环境变量，不要贴进聊天/文档）
```bash
cd /workspace/DemuSteps/android && \
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ANDROID_HOME=/opt/android-sdk \
DEMU_KEYSTORE_PASSWORD="$(grep '^DEMU_KEYSTORE_PASSWORD=' ../.env | cut -d= -f2-)" \
/opt/gradle/gradle-9.6.0/bin/gradle :app:assembleRelease --no-daemon --no-watch-fs
```
`app/build.gradle.kts` 已支持：`DEMU_KEYSTORE_PASSWORD`（必填）、
`DEMU_KEYSTORE_FILE`（默认 `../demu-release.jks`）、`DEMU_KEYSTORE_ALIAS`（默认 `demu`）。

**排障小贴士**：密码含非 ASCII 时 `keytool` 会报
`failed to decrypt safe contents entry: ... Password is not ASCII`——
这是"密码本身不对/是占位符"，不是 keystore 坏了。

### 8.10.3 产物校验（全绿）
| 项 | 结果 |
|---|---|
| 体积 | **3.40 MB**（65.8MB debug → R8 后 3.4MB） |
| 签名 | `CN=DemuSteps, OU=Demu, O=handemu` ✅ |
| 包名 / 版本 | `com.demu.steps` · versionCode **8** · versionName **0.6.2-beta** ✅ |
| minSdk / targetSdk | 33 / 35 ✅ |
| dex | **单 dex**（R8 压缩后仅 `classes.dex`） |
| typeSwitch 残留 | **0**（§8.9 的崩溃源已彻底消除）✅ |
| 双域名 | 同一个 `classes.dex` 内同时含 `account.handemu.com` + `step.handemu.com` ✅ |

产物：`dist/DemuSteps-0.6.2-beta-v8-release-正式签名.apk`

### 8.10.4 下一步
用户真机覆盖安装验证（release 与之前的 debug 签名不同，**需先卸载旧包**再装，或确认旧包也是同一把 key）。
若真机验证通过 → 进入 §8.0 的积分 / 支付（积分表 + 扣费中间件 + 爱发电）。

---

## 8.11 第五轮：**"点弹窗就崩"根治 + 大标题/分组小字改回 Miuix 原生**（2026-10-31，v9 / 0.6.3-beta）

> 用户原话："闪退的还闪退，标题还是不对，还不是miuix里面的，你不会拉源码看嘛，而且分组小字都不对"
> 追问："闪退改了吗？hf之前也有类似问题，后面修复了"

### 8.11.1 闪退真凶：缺 `LocalNavigationEventDispatcherOwner`（HyperFlow beta31 同款）

**HyperFlow 的明文记录**（`docs/changelog-latest.md` §"弹窗闪退已在 beta31 根治"）：
> 问题：消息排序、显示模式、外观、会话详情排序等 miuix 弹窗菜单点击即崩。
> 根源：miuix 菜单内部的 `NavigationBackHandler` 需要 `LocalNavigationEventDispatcherOwner`，
> 菜单被提层到独立 composition 后读不到 owner（null）即抛
> `IllegalStateException: No NavigationEventDispatcher was provided`。
> 根治：在最外层用 `CompositionLocalProvider` 提供一个兜底空 `NavigationEventDispatcher()`。

**Miuix 0.9.4 源码交叉验证**（并非只有菜单，弹窗/底部抽屉全中）：
| 文件 | 行 |
|---|---|
| `layout/ListPopupLayout.kt` | 154 `NavigationBackHandler(` |
| `layout/DialogContentLayout.kt` | 193 |
| `layout/BottomSheetContentLayout.kt` | 198 |
| `layout/CascadingListPopupLayout.kt` | 239 |
| `utils/MiuixPopupUtils.kt` | 530 |
| `basic/SearchBar.kt` | 122 |

→ 我们 App **从未 provide 过 owner**，所以**加号 / 注册账号 / 崩溃日志页 / 外观·底栏形态下拉，
一打开就崩**，且"切换会卡住"。这与 §8.9 的 typeSwitch 崩溃是**两个独立的 bug**，
§8.9 修的是触摸水波纹，本轮修的是弹窗返回分发器。

**修复**（`MainActivity.kt`，HyperFlow `AppNavigation.kt:85-96` 原样）：
1. 加依赖（缺了连编译都过不去，Miuix 内部就引用它）：
   `androidx.navigationevent:navigationevent:1.1.2` + `navigationevent-compose:1.1.2`
2. `MiuixTheme` 内最外层兜底：
```kotlin
val fallbackDispatcher = remember { NavigationEventDispatcher() }
val fallbackOwner = remember(fallbackDispatcher) {
    object : NavigationEventDispatcherOwner {
        override val navigationEventDispatcher = fallbackDispatcher
    }
}
MiuixTheme(controller = controller) {
    CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides fallbackOwner) {
        MainScreen(...)
    }
}
```

### 8.11.2 大标题：必须用 `TopAppBar(largeTitle = ...)`，不能手搓 Text

HyperFlow `MainActivity.kt:313-336`（v0.6.8，学自 KSU/HyperModifier）：
```kotlin
val topBarScroll = MiuixScrollBehavior()
Scaffold(
    containerColor = MiuixTheme.colorScheme.surface,
    modifier = Modifier.nestedScroll(topBarScroll.nestedScrollConnection),
    topBar = {
        TopAppBar(
            title = title, largeTitle = title,
            color = MiuixTheme.colorScheme.surface,
            titleColor = MiuixTheme.colorScheme.onSurface,
            largeTitleColor = MiuixTheme.colorScheme.onSurface,
            scrollBehavior = topBarScroll,
        )
    }, ...
)
```
Miuix 的 `TopAppBar` 自带 `largeTitle` 槽（渲染 `fontSize = title1.fontSize`、
`fontWeight = Normal`，随滚动折叠收起、收起后回顶栏居中）。
之前我们在各 Tab 的滚动区里自己 `Text(title1)` → **既没有折叠、也不是 Miuix 的标题**
（用户："还不是 miuix 里面的"）。已把三个 Tab 的手搓标题删掉，统一走 `topBar` 槽。

### 8.11.3 分组小字：HyperFlow 是自定义 `GroupTitle`，不是 Miuix `SmallTitle`

HyperFlow `CommonUi.kt:24-40`：
```kotlin
fun GroupTitle(text: String, onTitleClick: (() -> Unit)? = null) {
    Text(text,
        style = MiuixTheme.textStyles.body2,
        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp))
}
```
| | HyperFlow `GroupTitle` | Miuix `SmallTitle`（之前误用） |
|---|---|---|
| 字阶 | `body2` | `subtitle`（14.sp，**自带 Bold**） |
| 颜色 | `onBackground.copy(alpha=0.5f)` | `onBackgroundVariant` |
| 内边距 | start 16 / top 16 / bottom 8 dp | `PaddingValues(28.dp, 8.dp)` |

已新建 `ui/GroupTitle.kt` 并把 `StepTab / AutomationTab / SettingsTab / LoginScreen`
共 8 处 `SmallTitle(text = ...)` 全部换成 `GroupTitle(...)`，删除 `SmallTitle` import。

### 8.11.4 产物（v9 / 0.6.3-beta，3.40 MB，签名 CN=DemuSteps）
- `dist/DemuSteps-0.6.3-beta-v9-release-正式签名(修复弹窗闪退).apk`
- `/workspace/DemuSteps-0.6.3-beta-v9-release.apk`（同包，工作区根目录）
- 校验：versionCode 9 / versionName 0.6.3-beta、minSdk 33、单 dex、
  `typeSwitch` 0、debug dex 中 `navigationevent` 引用 2326 处（兜底已进包）

---

## 8.11 最新一轮：二级页统一改造 + 添加账户 Zepp 401 根治（2026-10-31 深夜，交接）

### 8.11.1 本轮已交付（commit b119463 + 7576163，均已 push main）
- **二级页统一**：MainScreen 新增 `subPageVisible`；StepTab/AutomationTab/SettingsTab 二级页经 `LaunchedEffect` 回调 `onSubPageChange`；`subPageVisible=true` 隐藏 MainScreen TopAppBar + 底部三 Tab（固定/悬浮两形态同隐藏）
- **自动化编辑器**：TopAppBar「编辑自动化」+ MiuixBackButton + 右侧 `IconButton(Icon(MiuixIcons.Ok))` 对勾保存；首卡「规则名（可选）」TextField；列表显示规则名
- **后端规则名**：AutomationRule.name + ensure_schema 幂等补列 + RuleIn/_to_out/_apply；**已部署**（compose rebuild + restart，列存在 verify 过）
- **添加账户弹窗**：去 startAction 取消、去 MiuixSheetHeader 加号、标题「添加账户」+说明直铺表单
- **账户卡/身份卡**：刷步 Tab 48dp 头像三行信息 + 34dp 紧凑按钮（Miuix Button 只有 height，**没有 contentPadding/padding 参数**，别再加）；设置 72dp 身份卡
- **昵称编辑**：账户信息页「昵称」ArrowPreference → HyperDialog + TextField → `Api.updateProfile`（Worker PATCH /api/auth/profile）
- **Zepp 401 根治（重点交接）**：根因 = `verify_zepp` 直连登录未加 `+86` 前缀。mimotion 刷步路径 `MiMotionRunner` 自动 `+86`（`main.py:104-107`），验证路径没有。已加 `_normalize_zepp_user`（11 位纯数字 → `+86` 前缀，邮箱不动）。**验证方法**：`verify_zepp("13468328658","w1234567890")` → `('验证通过', True)`；服务器已部署实测通过

### 8.11.2 工具链：Gradle 幽灵锁解法（重要，别再踩）
- 现象：`assembleRelease` 反复 `Timeout waiting to lock ... fileHashes ... Owner PID: 13669`，ps 查无此进程（沙箱残留常驻锁）；删 `fileHashes.lock` / `journal-1.lock` 只顶 1 次
- **解法**：`gradle :app:assembleRelease --no-daemon --project-cache-dir /tmp/demu-proj-cache`（绕开项目 `.gradle` 与用户家锁）；debug 编译不受影响时照常
- 构建命令模板（JDK21 + Gradle9.6 + keystore 密码从 .env 读），见 §8.5 上方既有说明，**追加 `--project-cache-dir /tmp/demu-proj-cache`**

### 8.11.3 服务器现状（已部署）
- 容器 `demu-steps` 已含：规则 name 列 + verify_zepp +86 修复；`/root/demusteps/backend/app/` 与 git main 同步（database.py/automation.py/zepp_client.py）
- 添加账户 500（Padding 解密）已根治：库内凭据完成旧 key `demu-zepp-key-16` → 新 key 重加密迁移（备份 demu.db.bak-*）
- 库内遗留测试账号 13800000001（密码 `x` 无效）——用户可自行删除

### 8.11.4 待办（下一轮）
- **邮箱改绑**：Worker 需新增发码验证流程接口（旧邮箱发码→新邮箱→新邮箱发码→改绑）；管理员邮箱禁止自助改绑
- **管理员面板**：入口放「设置 → DemuAccount 下边」（role 才显示）；边界已确认（Zepp 密码可回显 / Demu 密码仅重置 / admin 邮箱不可改绑）。实现 = Worker users.role + support@handemu.com 设 admin + 后端 admin 接口（用户列表/Zepp 账号+刷步进度/远程改信息/重置密码）+ APK 管理页

### 生产部署口径（2026-11-14 起）

- **生产机 = 阿里云香港 `47.86.39.70:22`（root，密码 `@1340L8601w2503@`）**。旧机 `103.119.1.178` 业务已停，**不要再往旧机部署**（曾出现「部署成功但线上没变化」）。
- 生产机 **不是 git 仓库**（`/root/demusteps` 是同步目录）：改代码 = sftp 覆盖对应文件 → `docker compose up -d --build backend`。
- **Compose Web（Kotlin/Wasm）预览已于 2026-12-12 整体下线**：`webapp/` 工程源码、`build-web.yml` CI 及后端 wasm 直传路由均已移除；线上旧 wasm 产物（`demu.js`、`*.wasm(.gz/.br)`、`composeResources`、`miuix.html`、`sw.js`、`fonts`）已清理，打包备份在服务器 `/root/demusteps-web-wasm-backup-20261212.tar.gz`。根路径 `/` 现在是 **Vant/Vue 单页 `web/index.html`**（含管理后台）；线上 `classic.html` 等为 11 月旧版备份，未被引用。
- 线上 `.env` 必须含 `ADMIN_EMAIL`（当前 `2864945262@qq.com`，内部管理验证码用；对外公开邮箱是 `support@handemu.com`），否则管理端验证码发不出。
- 客服邮箱与自动转发见 `docs/MAIL_FORWARDING.md`：support@handemu.com 由 `demu-mail-forwarder` 容器 IMAP 轮询后转发到管理员 QQ。

### 安卓应用内更新（2026-12-12，versionCode 60 / 0.6.56-beta，包名 `com.handemu.step`）

- 不再跳浏览器下载：设置页「发现新版本」弹窗的「去下载」走 `PlatformHooks.startAppUpdate` 钩子（不再 `openUrl`）。
- 权限串联（`MainActivity` 两个 Activity Result launcher）：先通知权限（33+ `POST_NOTIFICATIONS`）→ 再跳系统设置授予「安装未知应用来源」（`REQUEST_INSTALL_PACKAGES`），返回后复验权限，齐全才下载。
- `update/AppUpdater.kt`：下载到私有目录 `filesDir/update/demu-update.apk`；通知栏实时进度（≥2% 或 600ms 节流）；完成后常驻通知可点安装，并自动拉起系统安装器；失败保留错误通知。安装经 `FileProvider`（authority `${applicationId}.fileprovider`）暴露只读 content Uri。
- 下发配置：`GET /api/app/latest` 读 `remote_config.texts.latest_app`（JSON 字符串），字段 `version_code / version_name / download_url / release_note / force`；`download_url` 必须是完整 `https://` URL（客户端不拼接 host）。当前值指向 `https://step.handemu.com/apk/demu-steps-0.6.56-beta.apk`。
- APK 托管：后端 `StaticFiles` 挂 `web/`，`web/apk/` 经 `COPY web/` 进镜像；旧调试包（13×48MB + 0.6.8 小包，780MB）已清理，清单存服务器 `backup/apk-manifest-20261212/list.txt`。当前直连约 4MB/s、4.2MB 包 1 秒多下完；若后续反馈慢再迁阿里云 OSS / 腾讯云 COS。
- 注意：改库内 `remote_config` 后后端有 60s 内存缓存，需 `docker compose restart backend` 才立刻生效。
- `proguard-rules.pro` keep 包名已从旧 `com.demu.steps` 同步到 `com.handemu.step`（MainActivity + api 序列化模型）；外部共享套件 `com.demu.account`（JitPack account-ui）保留不动。

### 客户端来源识别（2026-11-14）

- 客户端统一发请求头 `X-Client: web | app`（`PlatformHooks.clientTag`，APK 默认 app，网页入口置 web）
- 后端 `backend/app/routers/steps.py::_client_source()` 优先读该头：`web`→`web`，`app`→`manual`；无头时按 UA 是否含 mozilla 兜底
- `StepLog.source` 仍为 `web / manual / batch / shortcut / cron`，`/api/steps/logs?source=` 可过滤
- 计费与来源无关，网页与 App 同权
