# demu-account-ui 共享账户套件接入指南

独立 Gradle 模块 `:account-ui`，封装登录 / 注册 / 忘记密码 / 资料 / 头像 / 账户卡片 / 协议弹窗，供各个 Demu 工程复用同一份 UI。

## 1. 模块位置

- 源码：`android/account-ui/src/main/java/com/demu/account/ui/`
- 包名：`com.demu.account.ui`
- app 接入：`android/app/build.gradle.kts` 中 `implementation(project(":account-ui"))`

## 2. 公开 API

### 数据模型
- `DemuSession(token, email, username, nickname)`：登录态，token 由宿主保存。
- `DemuProfile(id, email, username, nickname, avatarUrl, avatarPrevious, createdAt)`：账户资料；`displayName` 取昵称 → 用户名 → 邮箱。

### 适配接口（宿主实现）
`DemuAccountApi`：UI 不碰 OkHttp/Ktor，只调这一层。

- 认证：`login` / `sendCode` / `register` / `forgotCode` / `resetPassword` / `checkUsername`
- 资料：`me` / `updateNickname` / `updateAvatar` / `restoreAvatar`
- 邮箱/密码：`sendChangeEmailCode` / `changeEmail` / `changePassword` / `sendResetCode` / `resetPasswordByCode`

实现时把自家网络层对到这些方法，错误抛 `DemuAccountException(message, status, code)`。

### 异常
`DemuAccountException(message, status = 0, code = null)`：共享库据此区分状态码 / 结构化错误码。
宿主自有异常可继承它（steps 的 `ApiException` 即如此），避免模块间反向依赖。

### UI 组件
- `DemuAccountScreen(...)`：登录/注册全屏流程页（三步注册、用户名检测、密码双输、协议双按钮续接）。
- `DemuAccountPage(...)`：账户信息二级页（资料、头像、邮箱、密码、退出）。
- `DemuAccountCard(profile, onClick, large, loginTitle, loginSubtitle, avatar)`：设置页外面那张账户卡片。
- `DemuAccountAvatar(avatarUrl, name, size, onClick)`：库内兜底头像（有图画图，无人形图标）。

## 3. 接入步骤（新工程）

1. 把 `android/account-ui/` 模块拷进工程，在 `settings.gradle.kts` 里 `include(":account-ui")`。
2. 宿主模块加 `implementation(project(":account-ui"))`。
3. 实现 `DemuAccountApi` 适配层：对到自家后端（登录/注册/发码/资料/头像/邮箱/密码），错误映射成 `DemuAccountException`。
4. 挂页面：
   - 未登录流程用 `DemuAccountScreen`；
   - 已登录资料页用 `DemuAccountPage`；
   - 设置页入口用 `DemuAccountCard`，点击按是否登录分别打开 Screen / Page。
5. 头像走 `avatar` 插槽：宿主传自己的头像控件（含本地缓存 / 相册选择 / 菜单）；不传则用库内兜底头像。

## 4. 模块依赖（account-ui/build.gradle.kts）

- Compose BOM `2025.06.01`：ui / ui-graphics / foundation / activity-compose / core-ktx
- Miuix `0.9.4`：`miuix-ui-android`、`miuix-icons-android`
- 协程 `kotlinx-coroutines-android:1.9.0`
- `androidx.navigationevent:navigationevent` / `-compose:1.1.2`（Miuix 弹窗内部需要，缺了编译不过）

JDK 21 + compileSdk 37 与 app 模块保持一致。

## 5. 边界与约定

- 头像本地缓存、相册选择、平台 toast / 钩子属**宿主实现**，留在宿主侧（steps 见 `AvatarStore` / `AvatarRevision` / `PlatformHooks`），不下沉到共享库。
- 共享库不直接持有 token；token 由宿主存取，适配层每次现取。
- Web/Wasm 端另有 `LegalDocDialogWeb.kt`（独立 KMP 工程），不在本 Android 模块内。
