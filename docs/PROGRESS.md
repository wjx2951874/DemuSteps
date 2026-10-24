# DemuSteps 进度文档

> 更新时间：2026-10-24。状态：✅ 已完成 / 🔄 进行中 / ⏳ 待办
> 交接时以本文件为准；涉及凭据一律不写原文（见 `HANDOFF.md` §6）。

---

## ✅ 已完成

### 阶段一：后端 API（FastAPI + mimotion + 多用户 + 定时）
- [x] FastAPI 服务，`/api/health` 健康检查，监听 `127.0.0.1:3210`
- [x] Zepp Life 刷步协议复用 `vendor/mimotion`（官方协议，不重写）
- [x] 真实账号端到端验证通过：**POST /api/steps 刷 5000 步成功，用户确认步数已变**
- [x] 修复路由挂载冲突（`/api/*` 路由先于 StaticFiles mount 注册）
- [x] 多用户开放注册 + JWT 登录 + 密码哈希 + 用户信息脱敏

### 阶段二：统一 Demu 账户（demu-auth 包）
- [x] 认证层独立成包 `demu-auth/demu_auth/`（共享 users 表 + JWT）
- [x] 通过 `DEMU_DATABASE_URL` / `DEMU_JWT_SECRET` 支持多项目互信共用
- [x] 重构后全链路再次验证通过

### 阶段三：网页端
- [x] HyperOS 风格单页 `web/index.html`（登录/注册/绑定 Zepp/滑块刷步/定时配置/历史/我的 + 深浅色）
- [x] FastAPI 静态托管，根路径 HTTP 200

### 阶段四：原生 APK（Kotlin + Compose + Miuix）— 开发完成
- [x] Gradle 工程 + 全部 Kotlin 源码（登录/刷步/定时/记录/我的 5 屏）
- [x] Miuix 0.9.2 组件化 UI（不自绘）：Card/Button/TextField/SliderPreference/SwitchPreference/NumberPicker/NavigationBar
- [x] **液态玻璃悬浮导航栏**：`FloatingNavigationBar + textureBlur + rememberLayerBackdrop`（官方示例方案，backdrop 自捕获在 bottomBar 槽内，不嵌内容 Box）
- [x] **外观选择**：跟随系统/浅色/深色三档，动态 `ThemeController(ColorSchemeMode.*)`，持久化到 SharedPreferences
- [x] minSdk 33 / targetSdk 35 / compileSdk 35；applicationId `com.demu.steps`
- [x] Zepp 凭据绑定走后端加密存储；App 内不存 Zepp 密码明文

### 环境搭建
- [x] JDK 17（/opt/jdk17）、Gradle 8.14.3（/opt/gradle）、Android SDK（/opt/android-sdk：platform-tools + platforms;android-35 + build-tools;35.0.0）
- [x] SDK 手动下载绕过 sdkmanager 网络坑；build-tools 目录已改名 `35.0.0`；license 文件已手工写入
- [x] 解决 JVM 证书问题（Gradle 指定系统 trustStore，见 HANDOFF.md §5.3）
- [x] 工具链定型：AGP 8.5.2 / Kotlin 2.4.0 / Miuix 0.9.2（跳过 AAR minCompileSdk 检查）

## ✅ 已完成（APK 构建）

- [x] **`gradle :app:assembleDebug` 构建成功**：产物 `android/app/build/outputs/apk/debug/app-debug.apk`（32.7MB）
- [x] APK 校验：包名 `com.demu.steps`、minSdk 33 / targetSdk 35、versionName 0.1.0、应用名「Demu 刷步」、debug 签名有效
- [x] 液态玻璃悬浮导航栏 + 外观选择（跟随系统/浅色/深色）已编译通过

---

## 🔄 进行中（真机验收）

- [ ] 真机安装验收（用户小米 15 / 红米 Note12 Turbo，HyperOS 4 / Android 17）
- [ ] APK 与公网地址联调（App 内改服务器地址）
- [ ] 正式版签名（keystore 用户自建，不入库）

---

## ⏳ 待办

### 部署上线
- [ ] cloudflared 免费隧道：后端 + 网页暴露公网（用户已提供 CF token）
- [ ] 修改生产密钥：`DEMU_JWT_SECRET`、`DEMU_ZEPP_ENC_KEY`（dev 默认值不可上线）
- [ ] Docker 迁移准备（Dockerfile + compose，保证代码可迁海外服务器）
- [ ] 部署文档（隧道配置、域名、HTTPS、日志）

### 联调与验收
- [ ] 网页端真机/浏览器视觉验收（用户对 UI 风格要求严格）
- [ ] APK 与公网地址联调（App 内改服务器地址）
- [ ] 定时刷步真实触发验证（cron 配置 → APScheduler → Zepp）

---

## 已验证事实（可复核）

| 项目 | 结果 |
|---|---|
| `GET /api/health` | 200 `{"status":"ok","service":"demu-steps"}` |
| 登录/注册/me | JWT 正常签发与校验 |
| Zepp 绑定 | 真实账号绑定成功，返回脱敏 `134****8658` |
| 刷步 5000 步 | 返回 `修改步数（5000）[success]`，**用户确认步数已变** |
| 历史记录 | 分页正常，含成功/失败（401 平台风控）记录 |
| 定时配置 | 每用户独立，`enabled/hour/minute/min_step/max_step` 读写正常 |
| 网页端 | 根路径 HTTP 200 |

## 测试账号（仅本地 dev，公网部署前应清理）

- `testuser1 / test123456`（已绑定真实 Zepp 账号，仅用于验证；部署时删除或改密）
