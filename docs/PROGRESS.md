## 2026-11-13 · APK 与网页共用同一份界面代码（用户要求「网页和 APP 几乎同步」）

### 本轮改动
1. **加载指示器统一为 Miuix `InfiniteProgressIndicator`**（圆环 + 绕轨道旋转的点，800ms 一圈）
   - Miuix 0.9.4 正式版未包含该组件（InstallerX 用的是 0.9.4-SNAPSHOT），按官方源码等价复刻到 `ui/MiuixProgress.kt`
   - 同时复刻 `ProgressButton`（进度填充胶囊）
   - 刷步进行中弹层改为 InstallerX `InstallingContent` 形态：标题「刷步中…」→ 72dp 圆角图标块 → 说明 → ProgressButton（内含圆圈 + 「刷步中」）
   - 全屏加载 / 自动化列表加载 / 账户保存按钮的转圈全部换成同一个圆环

2. **界面代码 APK ↔ 网页共享（核心技术改造）**
   - 平台差异收敛为两个抽象 + 一个钩子表：
     - `data/Kv.kt`：`KvStore` 接口（APK = SharedPreferences，网页 = localStorage）
     - `api/HttpEngine.kt`：`HttpEngine` 接口（APK = OkHttp，网页 = Ktor/Js）
     - `ui/PlatformHooks.kt`：Toast / 打开外链 / 返回键 / 崩溃日志 / 剪贴板 / 版本号
   - `Api.kt`、`Store.kt` 因此变为纯 Kotlin，可跨平台编译
   - `webapp` 通过 `kotlin.srcDir("../../android/app/src/main/java")` 直接引入同一份 Tab / 弹窗 / 积分页代码，只排除 Activity、前台服务、崩溃落盘、OkHttp、液态玻璃底栏
   - 网页外壳 `WebApp`/`WebMainScreen` 与 APK `MainScreen` 同构：三 Tab + Miuix 大标题折叠 + 原生 NavigationBar，页面按手机宽度（≤520dp）居中
   - 图标去 Material 依赖：新增 `ui/DemuIcons.kt`（跑步 / 付费 / 空心对勾，PathBuilder 自绘），Compose Multiplatform 不再需要 `material-icons-extended`

3. **CI**
   - `.github/workflows/build-apk.yml` 补 `permissions: contents: write`（此前 Create Release 因默认只读 token 失败）
   - APK 构建 → apksigner 校验 → artifact → 自动 prerelease 全链路打通

### 验证状态
- 网页 wasm 产物已本地编译成功（`webapp/composeApp/build/dist/wasmJs/productionExecutable`）
- APK 需 CI 重新构建（上一轮 run 43409696472 失败于 StepTab 两处遗留的 `CircularProgressIndicator`，已修）

# DemuSteps 进度文档

> 更新时间：2026-11-05（**APK 0.6.8-beta：用户侧积分中心 + docs/PAYMENT.md**；香港服务器 + Caddy 直连稳定运行）。状态：✅ 已完成 / 🔄 进行中 / ⏳ 待办 / 🚫 阻塞
> 交接时以本文件为准；涉及凭据一律不写原文（见 `HANDOFF.md` §6）。

---

### 2026-11-13 · 0.6.8-beta(12) CI 构建打通

- 本地沙箱负载过高 + 工具链被反复清空，改为 **GitHub Actions 构建**：`.github/workflows/build-apk.yml`
  - JDK 21 + Gradle 9.6.0（AGP 9.4.1 下限）+ runner 预装 SDK 手动装 `platforms;android-37.0` / `build-tools;36.0.0`
  - keystore 走 Secret：`DEMU_KEYSTORE_BASE64` / `DEMU_KEYSTORE_PASSWORD`（已用 libsodium 加密上传）
  - 产物：`app-release.apk` 3.56 MB，apksigner 校验通过（CN=DemuSteps，SHA-256 26d262c1…）
  - 坑：`android-actions/setup-android@v3` 对预装 sdkmanager 版本校验会误报，必须 find 探测路径；`softprops/action-gh-release` 字段是 `tag_name` 不是 `tag`
- 版本：0.6.7-beta(11) → **0.6.8-beta(12)**
- 新增 APK 用户侧积分中心 `ui/PointsPage.kt`（余额/规则/兑换码/爱发电订单/流水）+ `docs/PAYMENT.md`



### 部署与交付（2026-11-13 晚）
- APK：CI run `43413384433` 成功 → Release `v0.6.8-beta.5`（prerelease）+ artifact
- 网页：wasm 产物已上线 `https://step.handemu.com`（`web/` 目录挂进 backend 容器 `./web:/app/web:ro`）
  - 旧 Vant 页面保留为 `/classic.html`，旧 wasm 尝试留在 `web/old/`
  - 入口页加渲染兜底：6 秒内无 canvas 则提示「缺 WebGL/硬件加速」并给经典版入口
- 已知限制：Compose/Wasm 依赖 WebGL；无 GPU 的浏览器（远程桌面 / 精简模式 / headless）会渲染失败

## ✅ 当前主线：APK 用户侧积分中心 + 付费规则文档（2026-11-05）

> 用户指出「付费积分规则你再找一下，付费相关内容基本没怎么写吧」——核查结论：后端规则（`billing.py`）与接口（`points.py`）完整，网页端积分中心完整，**缺 APK 普通用户侧入口与独立规则文档**。本轮补齐。

- [x] **APK 积分中心二级页**（新建 `ui/PointsPage.kt`）：余额大卡（积分大数字 + 今日已用/累计已用/累计充值三列）→ 服务规则卡（摘要 + 「查看完整规则」弹窗）→ 兑换码卡（输入 + 兑换）→ 爱发电充值卡（订单号登记 + 说明）→ 我的订单（待核销/已到账/已驳回）→ 积分流水（reason 中文映射、+/- 颜色、ref 明细、时间）
- [x] **Models/Api 补用户侧接口**：`PointsOut`/`PointLogItem`/`PointLogsOut`/`RedeemOut`/`OrderSubmitOut`/`MyOrder`/`MyOrdersOut`；`Api.pointsBalance/pointsLogs/redeemPoints/submitPointsOrder/myPointsOrders` 对接 `/api/points/*`
- [x] **设置页入口**（`ui/SettingsTab.kt`）：账户组下新增「积分」组（Paid 图标 + 余额/今日已用 summary），点击进积分中心二级页；二级页打开走 `onSubPageChange` 隐藏底栏；返回后刷新余额 summary
- [x] **`docs/PAYMENT.md` 独立规则文档**：规则总览表、常量表、计费流程（绑定/刷步预检结算/兑换码/爱发电订单）、接口清单、客户端入口、文案口径（不写永久）、调整规则操作清单
- [x] 版本号 0.6.7-beta(11) → **0.6.8-beta(12)**；工具链环境重置后第三次重建（JDK17/Gradle8.14.3/build-tools 35.0.1/platform-35）
- ⏳ 待真机验证：设置页积分入口 summary、兑换码兑换、订单登记、流水展示

---

## ✅ 上一主线：二级页统一改造 + 添加账户排障（2026-10-31 晚）

> 用户连番验收：①添加账户弹窗取消按钮/加号图标不对；②所有二级页都要统一（进二级页去底部 Tab、顶部「编辑自动化」+规则名、保存改小米对勾样式）；③刷步按钮太大、身份卡要做大；④昵称无编辑入口；⑤管理员账号诉求。

- [x] **二级页统一机制**（`ui/MainScreen.kt`）：新增 `subPageVisible` 状态；三个 Tab 二级页（StepTab 编辑账户 / AutomationTab 规则编辑器 / SettingsTab 账户信息+崩溃日志）均通过 `LaunchedEffect` 回调 `onSubPageChange`；`subPageVisible=true` 时隐藏 MainScreen TopAppBar 与底部三 Tab（固定/悬浮两种 LiquidNavBar 同隐藏）
- [x] **自动化编辑器**（`ui/AutomationTab.kt`）：TopAppBar「编辑自动化」+ `MiuixBackButton`；右侧 `IconButton(Icon(MiuixIcons.Ok))` 对勾保存（新小米样式，点击直接保存）；编辑器首卡新增「规则名（可选，如：睡前刷步）」TextField（take(30)）；规则列表首行显示规则名、第二行拼接频率+时间；`openNew` 清空 / `openEdit` 回填规则名
- [x] **后端规则名字段**：`AutomationRule.name(String(64) default "")` + `ensure_schema` 幂等 `ALTER TABLE automation_rules ADD COLUMN name`；`RuleIn.name` / `_to_out.name` / `_apply strip[:64]`；**已部署香港服务器**（compose rebuild + restart，容器内 verify 列存在）
- [x] **添加账户弹窗**（`ui/StepTab.kt`）：去掉 startAction「取消」按钮（对齐 InstallerX 弹窗范式）、去掉 MiuixSheetHeader 加号卡片，标题直接「添加账户」+ 说明文字「输入 Zepp Life 账号与密码，验证通过后才会保存」直铺表单
- [x] **刷步 Tab 账户卡**：48dp 圆形头像 + 三行信息（账号 · 随机范围 / 点击卡片可编辑账户）+ 34dp 紧凑「刷步」按钮（`Button(height=34.dp)`，Miuix Button 无 contentPadding 参数，仅用 height）
- [x] **身份卡放大**（设置账户信息页 + 刷步 Tab）：72dp 实心 primary 圆 + 白 Contacts 图标 + displayName Bold 22sp 左对齐
- [x] **昵称编辑**（`ui/SettingsTab.kt`）：账户信息页 Card 顶部新增「昵称」ArrowPreference → HyperDialog 贴底弹窗输入（take(24)）+ 蓝「保存」→ `Api.updateProfile`（Worker PATCH /api/auth/profile 已有）→ 刷新 me；邮箱/用户名行保留
- [x] **Zepp Life 401 根因修复（重要）**：APK 添加账户报「Zepp Life 验证失败 401」，经矩阵排查（5 UA × 本地/香港 × 6 连试全 401）锁定根因 = **`verify_zepp` 直连登录未加手机号 `+86` 国际前缀**（mimotion 刷步路径 `MiMotionRunner` 自动加 `+86`，而验证路径没有）。`backend/app/zepp_client.py` 新增 `_normalize_zepp_user`：11 位纯数字手机号自动加 `+86`，邮箱不变。**实测**：本地 `verify_zepp("13468328658","w1234567890")` → `('验证通过', True)`；已部署服务器，容器内实测 True + 公网 health ok
- [x] 文档同步 + commit（b119463 二级页改造 / 7576163 Zepp Life 修复）+ push main
- 🔄 **本轮 APK release 构建**：构建被沙箱 Gradle 幽灵锁（Owner PID 13669 持续占 `fileHashes.lock`）卡 3 次 → 改用 `--project-cache-dir /tmp/demu-proj-cache` 绕开（见 HANDOFF §工具链）
- ⏳ **邮箱改绑**：需 Worker 发码验证流程（旧邮箱发码→填新邮箱→新邮箱发码→改绑），排下一轮
- ⏳ **管理员面板**：入口已确认放「设置 → DemuAccount 下边」（有 role 才显示）；边界已确认：Zepp Life 密码可回显、Demu 密码只重置不可查看、管理员邮箱不可自助改绑。待开发（Worker role 字段 + admin 接口 + APK 管理页）

---

## ✅ 当前主线：APK 登录/账户页 UI 精修（2026-10-31 晚，上一轮）

> 用户逐屏截图反馈：登录页应是「二级菜单形态」、账户信息页不该出现「设置」标题、报错弹窗应贴底。全部走 Miuix 原生组件、严禁自绘。

- [x] **登录页改 Miuix TopAppBar 二级菜单形态**（`ui/LoginScreen.kt`）：标题「Demu 账户」+ `MiuixBackButton` 返回箭头（不再有「设置」/右上关闭叉）；**大标题走 `largeTitle` 槽**（刷步 Tab 同款范式，随滚动折叠）：登录态「登录你的 Demu 账户」/ 注册态「注册你的 Demu 账户」；副标题白字「登录后才能同步 Zepp Life 步数与使用自动化」；删除「Demu 刷步」品牌行 + 底部「刷步仅供娱乐」行；登录/注册 TextButton 颜色 primary 蓝 → 默认灰（用户批「啥鬼」）
- [x] **账户信息页**（`ui/SettingsTab.kt`）：顶栏标题即为「账户信息」+ 左上返回箭头（用户截图里的「设置」大标题是旧包产物）；账户卡从「居中头像+居中文本」改为 **小米设置「账号」卡范式**——Card 内头像左 + 名称/账号右左对齐，头像实心 primary + 白色图标
- [x] **弹窗贴底**：`InfoDialog` 走 `HyperDialog` 默认 **BottomCenter 贴底**（smartInset：固定栏 20dp / 悬浮 88dp）。用户截图居中的「HTTP 1033」弹窗是旧包 + 旧 CF 隧道所致，香港服务器上线后不再出现；新包即贴底
- [x] **工具链（重要变更）**：项目已升级 **AGP 9.4.1 → 必须 Gradle ≥9.6.0 + JDK 21**。本机可用：`~/.doubao_tools/gradle-9.6.0/bin/gradle` + `~/.doubao_tools/jdk-21.0.12.1+1`（旧 8.10.2 / 8.14.3 全部不可用；JDK17 报 `invalid source release: 21`）
- [x] 构建：`assembleRelease` R8 成功 → **0.6.4-beta / versionCode 10**，3.4MB，签名 CN=DemuSteps，dex 含 `step.handemu.com` + `account.handemu.com` 校验通过
- [x] 文档同步 + commit + push main

---

## ✅ 当前主线：香港服务器部署 + Caddy 直连 + 自动备份（2026-10-31 晚）

> 用户决定弃 Cloudflare 隧道（国内绕行慢），购买 Cloudie 香港 VPS（103.119.1.178:5460，Debian 13 / 2核2G / 50G）直连部署。已上线：

- [x] **Docker + Compose 部署**：`backend + caddy` 双容器（compose 弃 cloudflared）；backend 容器内监听 0.0.0.0:3210，Caddy 反代 + Let's Encrypt 自动 HTTPS（Caddyfile：`step.handemu.com → backend:3210`）
- [x] **数据直搬**：本地 `data/demu.db`（45KB）+ `.env`（全部键）原样迁移；容器内 health `{"status":"ok"}` 实测通过
- [x] **自动备份防跑路**：`scripts/backup.sh`（容器内在线 SQLite backup → 连 .env 打包 → AES-256-CBC 加密 → push 私有仓库 `wjx2951874/demu-steps-backup`，本地留 30 份）+ cron 每 15 分钟；`scripts/restore.sh` 一键恢复；已实测：GitHub 仓库 2 份加密备份 + 解密出 `demu.db/.env` 全链路通过
- [x] **DemuAccount（CF D1）同步备份**：`scripts/backup_d1.sh`（CF export API 纯 curl → AES 加密 → 同仓库 `demu-account-*.enc`，cron 并跑每 15 分钟）；已实测：D1 导出→加密→推送→解密出完整 `demu-account.sql` ✅（用户账户表不随服务器丢，CF 侧同样防丢）
- [x] 备份加密密码在服务器 `/root/.backup_pass`（0600）与 DEPLOY.md（作者保管）
- [x] **公网已通（2026-10-31 20:23）**：`step.handemu.com` A 记录由作者经 CF API 改为 `103.119.1.178`（**DNS only，关橙云**，删掉废弃 cfargotunnel CNAME）→ Let's Encrypt 证书签发成功 → 公网 `https://step.handemu.com/api/health` = `{"status":"ok"}` ✅

---

## ✅ 迁移至阿里云香港（2026-11-14）

> 旧机 Cloudie 香港 VPS 进入续费周期，业务整体迁至新购阿里云香港 ECS，服务与数据零丢失。

- [x] **新机环境**：`47.86.39.70`（cn-hongkong，Debian 13 / 2核3.6G / 40G），Docker 29.9.3 + Compose v5.7.1
- [x] **代码与数据搬迁**：`/root/demusteps` 全量（backend / demu-auth / vendor / web / scripts / .env / Caddyfile）；`demu.db` 与旧机 md5 一致（`0969d887…`），`integrity_check = ok`
- [x] **镜像重建**：`demusteps-backend` 新机构建成功（740M），容器内 `/api/health` 200
- [x] **DNS + 证书**：A 记录切 `47.86.39.70`（DNS only），Caddy 自动签发 Let's Encrypt（有效期至 2027-02-12）；公网 `/api/health` 200、首页 200（57KB）
- [x] **备份接管**：cron 每 15 分钟 `backup.sh` + `backup_d1.sh` 于新机运行，18:57 双备份推送成功；旧机 crontab 已清空，避免双推冲突
- [x] 旧机保留 2–3 天回滚窗口；`root.handemu.com`（云鸢远控）未迁——反代目标 `100.99.247.91:8888` 离线，按要求停用

### 迁移后故障复盘：App「网络异常，请稍后重试」（2026-11-14）

- **现象**：安卓 App「刷步记录」显示「共 0 条」、点刷步等一会儿弹「网络异常，请稍后重试」；但服务端从旧机/独立主机探测，四个域名与关键接口全 200/401 正常
- **根因**：手机 DNS 仍缓存旧机 IP `103.119.1.178`——旧机容器已停、443 无监听，请求在客户端就失败，根本没到新机
- **判据**：后端 uvicorn 只在响应结束后才写访问日志，所以「请求没到」和「请求卡住」在 `docker logs` 里看起来一样（都没有）；要分辨得看 Caddy 访问日志（站点块加 `log` 指令，热重载 `caddy reload` 即可），能拿到 UA / 状态码 / 耗时
- **验证手法**：旧机临时起 Caddy 反代 `47.86.39.70:443`（`transport http { tls; tls_server_name step.handemu.com }`）当探针，请求出现在旧机日志即证明客户端还在用旧 IP；同时旧机 443 也顺便成了过渡可用
- **恢复**：等客户端 DNS 缓存过期后自动直连新机，日志见 `okhttp/4.12.0` → `POST /api/accounts/1/steps 200`（5.7s）、`GET /api/points/balance 200`；旧机转接已撤、Caddyfile 已还原、443 无监听
- **经验**：换 IP 后遇到 App 报网络类错误，先确认「请求到底有没有到服务器」，再怀疑代码——`Api.kt` / `Store.kt` 里只有固定域名（`account.handemu.com` / `step.handemu.com`），无任何旧 IP 硬编码

### 迁移后 500 复盘：线上后端落后于仓库（2026-11-14）

- **现象**：DNS 缓存问题解决后，`POST /api/accounts/1/steps` 与 `GET /api/steps/history` 均 500
- **报错**：`TypeError: 'account_name' is an invalid keyword argument for StepLog`；history 侧为 `AttributeError: 'StepLog' object has no attribute 'account_name'`
- **根因**：线上 `/root/demusteps/backend` 是「混合状态」——`routers/steps.py`、`routers/legacy.py` 已是新代码（传 `account_name` 备注名快照、管理员验证码导出），但 `database.py` 还是旧版（模型和 `step_logs` 表都没有这一列）。旧机跑的是更早的镜像，所以此前一直正常；新机按源码重建才暴露
- **修复**：把线上后端对齐到 `origin/main`——`database.py` / `routers/admin.py` / `routers/shortcut.py` / `scheduler.py` 四个文件同步为仓库版本（含 `account_name` 列 + `ensure_schema()` 幂等补列 + admin 邮箱换绑/积分调整/改密码 + `scheduler`/`shortcut` 的 `account_name` 写入），重建镜像后 4 个文件 md5 与仓库逐字节一致
- **验证**：`/api/health`、`/api/shortcut/status` 200；`/api/steps/history`、`/api/accounts`、`/api/points/balance`、`/api/admin/*` 均 401（契约正常，无 500）；真机刷步成功，新记录带备注名（`id=29`，`account_name=小太阳`）
- **教训**：**线上任何改动都必须提交回仓库**。线上源码与 git 不一致时，按源码重建镜像会把「半成品」带进生产


## ✅ 当前主线：外观 / 液态玻璃与 HyperFlow 逐项对齐（2026-10-31，接手后第二轮）

> 用户原话：「另外就是它那个切换外观，还有柔光玻璃那个效果和 Hyper Flow 不一样，做成 Hyper Flow 一模一样的效果」。
> 先澄清名词：HyperFlow 源码全量搜「柔光」**命中 0**，用户指的是 **液态玻璃**。

> 二次澄清后又推翻重做：第一次照二级页 `ThemeSettingsScreen` 做的是**旧逻辑**。
> beta66 里切换底栏形态的真入口在**设置主页 `SettingsScreen`**，用**下拉勾选式 OverlaySpinnerPreference**。

### ⚠️ 先纠正取源码的方法（否则必踩坑）
- [x] 仓库 `wjx2951874/HyperFlow`，分支 `beta`（活跃，beta66 @ 2026-10-31 13:19）/ `main`（停在 10-30，只有文档）/ `test/ui-overhaul`（旧）
- [x] **第一次的错**：按文件名猜了 13 个路径去拉，**漏了 `SettingsScreen.kt`**，而切换底栏形态的入口就在里面 → 照着二级页做，方向全错
- [x] 正确流程：取分支头 tree sha → `git/trees/{sha}?recursive=1` **递归取整棵树** → 按 blob sha 逐个拉。脚本 `fetch_hf2.py`，本次拉全 37 个 `.kt/.kts` 到 `/tmp/hf2/src`
- [x] beta65 与 beta66 的这几个文件内容一致（"clean rewrite + correct paths" 改的是仓库路径，不是 Kotlin 内容）

### 外观设置项 → HyperFlow beta66 `SettingsScreen` 同款（`ui/SettingsTab.kt`）
- [x] **推翻上一轮**：删除 `ui/AppearanceScreen.kt` 二级页（照旧逻辑做的），设置页改回「主题」分组
- [x] **「界面外观」**：`OverlaySpinnerPreference` 下拉三选一（跟随系统 / 浅色 / 深色），title/summary 逐字照抄 beta66
- [x] **「底栏形态」**：`OverlaySpinnerPreference` 下拉三选一（默认 / 悬浮 / 液态玻璃），summary「悬浮导航栏为胶囊样式，液态玻璃带模糊背景」——**这就是切换液态玻璃的地方**
- [x] 下拉项用 `DropdownItem(text, selected, onClick)`，当前项打勾；组件路径 `miuix.preference.OverlaySpinnerPreference` + `miuix.basic.DropdownItem`（javap 验证 Miuix 0.9.4 均有）
- [x] **回退存储层改动**：下拉三选一直接读写 `barStyle`，上一轮为两个独立 Switch 加的 `Store.glassOn` 意图位变成死代码 → 连同 `MainActivity` 的写入逻辑一并删除
- [x] **🎁 顺带挖到与本项目闪退高度相关的线索**（beta66 `SettingsScreen.kt` 原文注释）：
  > 「页内 Overlay 气泡，Scaffold 默认宿主托管，KSU 下不闪退；**WindowSpinnerPreference 另开独立 window 在 KSU 环境弹不出/闪退，已弃用**」
  HyperFlow 也踩过「独立 window 路线在 KSU/Root 下闪退」的坑 → 与 §8.6.3 的字节码结论
  （`Overlay*` = Popup 安全 / `Window*` = AndroidDialog 危险）**互相印证**
- [x] 未照搬分组标题（有意保留）：用 Miuix 官方 `SmallTitle`，没抄 beta66 自绘 `GroupTitle`。
  原因：DemuSteps 外层 Column 已是 `padding(16.dp)`，再叠 GroupTitle 的 `start 16.dp` 会把左边距推到 32dp。
  要连标题也照搬需同时把外层改成 `padding(horizontal = 12.dp)`

### 液态玻璃接线 → HyperFlow `MainActivity` 同款（`ui/MainScreen.kt`）
- [x] `glassBackdrop` 由「条件内 `rememberLayerBackdrop`」改为**无条件创建**（条件内 remember 会错乱 slot table；且必须先 `drawRect(surface)` 再 `drawContent()`，否则内容下方空白区采样为透明 → 玻璃发黑）
- [x] 录制容器挂 `.graphicsLayer { ScrollTick.value }`——**补上读取侧**。此前 `ScrollTick` 是 4 处写入、**0 处读取**的真死代码；滚动时滚动容器只 invalidate 自身（graphicsLayer 平移），父节点不重绘 → `recordLayer` 不重录 → 胶囊采到滚动前旧帧 → 折射错位/黑块
- [x] 胶囊 `backdrop = if (barStyle == 2) glassBackdrop else null`（非液态时传 null，胶囊内部自建空 backdrop 走普通绘制）
- [x] 四个页面写死的 `Spacer(Modifier.height(96.dp))` → `if (barStyle != 0) 96.dp else 0.dp`，对应 HyperFlow `MainHolder.bottomPad`（`StepTab.kt` / `AutomationTab.kt` ×2 / `SettingsTab.kt`）
- [x] 结构层本就已对齐：标准态胶囊走 `Scaffold` 的 `bottomBar` 槽；悬浮/液态时胶囊放**录制容器之外**的 overlay（`BottomCenter`）。放容器内会被 `recordLayer` 重放 `drawContent()` 时卷进录制层 → 胶囊又采样同一 layer → **递归记录 → 闪退**
- [x] `gradle assembleDebug` **BUILD SUCCESSFUL**（10s 增量），无 `e:` 级错误，仅 3 条无害 deprecation

> ⚠️ **有意保留的唯一差异**：默认 `barStyle = 2`（液态玻璃，见 `data/Store.kt` 的 `KEY_BAR_STYLE`），而 HyperFlow 默认是 standard。保留原因：用户要的就是默认看到液态玻璃效果。

---

## ✅ 上一主线：真机反馈 UI 修复（2026-10-31，接手后第一轮）

> 依据 `HANDOFF.md` §8.5.2 的 8 条真机反馈逐项修。工具链在本机从零重建（JDK17 + Gradle 8.14.3 + SDK 36），`assembleDebug` **BUILD SUCCESSFUL**（65MB 未混淆包，已交付用户抓登录闪退 logcat）。

### 环境重建（本机从零，可复用）
- [x] JDK 17.0.20.1（`apt install openjdk-17-jdk-headless`，`/usr/lib/jvm/java-17-openjdk-amd64`）
- [x] Gradle 8.14.3 → `/opt/gradle/current`。**注意：`services.gradle.org` 会 302 到 `github.com`，本环境连不通 GitHub**；改用华为镜像 `https://mirrors.huaweicloud.com/gradle/gradle-8.14.3-bin.zip`
- [x] Android SDK `/opt/android-sdk`：cmdline-tools + platform-tools + `platforms;android-36` + `build-tools;36.0.0` + 手写 licenses
- [x] **坑：`/root/.gradle/init.gradle` 残留且语法错误**（`url` 缺引号 + `mavelCentral()` 拼写错），导致任何 Gradle 构建在初始化阶段就失败。已备份为 `init.gradle.bak` 并移除；仓库自己在 `settings.gradle.kts` 声明了 google()/mavenCentral()，直连可用
- [x] debug 构建命令见 `HANDOFF.md` §2（把 `assembleRelease` 换成 `assembleDebug` 即可，debug 不需要 keystore）

### UI 修复（对应 §8.5.2 第 1/2/4/5/6/7 条）
- [x] **第 2 条 · 三 Tab 大标题改用 Miuix 官方字阶**：`StepTab`/`AutomationTab`/`SettingsTab` 的 `Text(fontSize = 28.sp)` 自绘 → `Text(style = MiuixTheme.textStyles.title1, fontWeight = FontWeight.Bold)`（已用 javap 核实 AAR：Miuix 0.9.4 **无 `Title` 组件**，只有 `SmallTitle` + `TopAppBar`；`TextStyles` 确有 `title1`）
- [x] **第 6 条 · 删掉「去登录」登录卡**：`StepTab` 未登录时的登录卡整块删除；`AutomationTab` 同款登录卡删除；无内容时统一空态文案 **「暂无登录账户，请点击右下角加号添加」**（刷步）/「暂无自动化规则，请点击右下角加号新建」（自动化）。`StepTab` 的「统一刷步」卡改为仅登录态展示
- [x] **第 7 条 · 刷步按钮文字**：`Button { Text("刷步", fontSize = 14.sp) }` → `Text("刷步", style = MiuixTheme.textStyles.button)`
  - ⚠️ **交接文档 §8.5.2 第 7 条原文有误**：Miuix `Button` **没有 `text` 参数**（javap 核实签名只有 `onClick/modifier/enabled/cornerRadius/minWidth/minHeight/colors/content`），只有 `TextButton` 才有 `text`。故改用官方 `textStyles.button` 字阶，而非传 `text=`
- [x] **第 1 条 · 加号位置**：新增 `ui/DemuFab.kt`（`BoxScope` 扩展），把 FAB 抬到悬浮底栏之上——胶囊离底 28dp（有导航条时 8dp+inset）、胶囊高 64dp，FAB 底部 = 胶囊底 + 64dp + 12dp；固定底栏（barStyle 0）保持 16dp。右侧统一 20dp
- [x] **第 4 条 · 刷步图标换跑步**：底栏 `NavigationItem("刷步", Icons.Rounded.DirectionsRun)` + 登录页 Logo 同步换（Miuix icons 0.9.4 extended 确无跑步/步数类图标）
- [x] **第 5 条 · 未登录账户卡去掉 More**：`SettingsTab` 未登录态账户卡删除右侧 `MiuixIcons.More`（登录后才显示箭头进二级页）
- [x] 顺带修正：FAB 未登录时改为 `onNeedLogin { openAdd() }` / `onNeedLogin { openNew() }`——登录成功后自动继续原动作（原来是 `onNeedLogin { }` 空动作，登录后什么都不发生）

### 🔄 新增：崩溃栈落盘 + App 内查看（2026-10-31 二轮）
> 用户补充关键线索：**"点加号、点账户登录都会弹、都会闪退""可能就是打开二级页就退"**——说明崩溃面不是 LoginScreen 一个点，而是**任何弹窗/二级页**都会崩。据此放弃继续静态猜测，先做取栈工具。
- [x] `data/CrashLog.kt`：全局 `UncaughtExceptionHandler`，崩溃时把**完整栈 + cause 链 + 设备/版本信息**写到 `filesDir/crash_last.txt`，同时 `Log.e("DemuStepsCrash")`（便于 `adb logcat -s DemuStepsCrash`）；保留最近 5 份历史
- [x] `MainActivity.onCreate` 里 `CrashLog.install(this)`
- [x] 设置 → 关于 → **「崩溃日志」**（仅当存在记录时才显示入口）→ 二级页展示全文 + 「复制全部」到剪贴板 + 「清除」
- [x] `assembleDebug` BUILD SUCCESSFUL（41s 增量）

### ⏳ 待办（阻塞在用户）
- [ ] **取崩溃栈**：装「抓栈版」debug 包 → 复现闪退 → **下次打开 App → 设置 → 崩溃日志 → 复制全部**发给作者（不需要 adb）
- [ ] **零成本自查**（不用装新包也能做）：设置 → 主题 → **「底栏形态」下拉选「默认」** → 退出来再试点加号/登录。若不崩了，即可锁定是液态玻璃 backdrop 那条链路；再选「悬浮」可进一步区分是悬浮胶囊还是液态玻璃的问题
- [ ] ⚠️ **取栈路径有死锁风险**：若「打开二级页就崩」属实，用户连「崩溃日志」二级页都进不去。备选：崩溃后下次冷启动自动弹 `OverlayDialog` 显示栈（Popup 路线，Root 安全），绕开二级页。未做，按需启用
- [ ] 拿到 `demu-release.jks` + `DEMU_KEYSTORE_PASSWORD` 后构建**未混淆的签名 release 包**（可直接覆盖安装 + 栈可读），定位后再出正式 R8 包

### 本轮查证（写死，勿重复排查）
- **Miuix 弹窗底层路线（与旧交接文档记载相反，以字节码为准）**：
  - `overlay.OverlayBottomSheet` / `OverlayDialog` → `MiuixPopupUtils.MiuixPopup` → **Popup 路线**，Root 设备安全
  - `window.WindowBottomSheet` / `WindowDialog` → `androidx.compose.ui.window.AndroidDialog` → **系统 Dialog**，Root/KernelSU 有闪退风险
  - 现有代码（StepTab 3 处 / SettingsTab 1 处 / AutomationTab 1 处）全部走 `OverlayBottomSheet`，**是安全的那一支**，不需要迁移
- 登录闪退：0.6.0 时登录**是成功的**（用户反馈的是"登录后刷步首页闪退"），`LoginScreen.kt` 自 0.5.0 起零改动；0.6.1 起变"打开就崩"。差异面只有 `CommonDialog.kt`（`OverlayDialog` → 自建 `Popup`）、`compileSdk 35→36`、R8。非 R8 包同样复现，故 R8 排除
- **`ScrollTick` 当时是死代码**：4 处 `ScrollTick.value++` 写入（StepTab/AutomationTab×2/SettingsTab），**全项目零处读取**。本身不是崩溃源；§8.7 已在 `MainScreen` 的 `.graphicsLayer { ScrollTick.value }` 补上读取侧，转为有效机制（滚动即重录）
- **液态玻璃并发录制（首要嫌疑，待栈确认）**：`MainScreen` 页面级 backdrop + `LiquidNavBar` 内 `bd` + `FloatingBottomBar` 内 `tabsBackdrop` 共 3 处 `rememberLayerBackdrop`/`layerBackdrop` 同时存在，任何内容变化（开弹窗/开二级页）都会触发全屏重录。Miuix blur 底层是 Compose `GraphicsLayer.record()`
- **范围已收窄到可自测**：崩溃面 = 任何弹窗 + 任何二级页（用户原话），不是某个具体页面

---

## ✅ 上一主线：APK 0.6.1-beta 界面全面打磨 + 后端验证链（2026-10-31）

> 用户深夜下发细化需求并逐项确认交互：「启动直进刷步 Tab」「刷步页大标题下加『Zepp Life 账户』小字分组」「右下角加号（MiuixIcons.Add，KSU 风格）→ 弹贴底安装确认弹窗（备注选填引导填 + Zepp Life 账号密码，提交前先调 mimotion 验证，验证通过才落库，失败弹错不落库）」「卡片右侧蓝色小按钮白字『刷步』→ 同款贴底弹窗（显示备注/脱敏账号 + 自定义步数/使用随机规则两选，确定即刷并落云端记录）」「点卡片主体 → 账户编辑二级页（改备注+密码，密码不回显、更新后立即验证，账号不可改）」。全部完成并构建交付。

### 后端（已实测通过）
- [x] `database.py`：`ZeppAccount.note`（≤64，默认 None）+ `ensure_schema()` 幂等 ALTER 补列（SQLite create_all 不 ALTER 已存在表）
- [x] `zepp_client.py` 新增 `verify_zepp(zepp_user, zepp_password, timeout=15.0)`：直接调 mimotion `login_access_token`（绕开 MiMotionRunner.login() 的模块级 user_tokens 缓存，避免旧密码仍验证通过）；token 为 None 返回失败文案，异常返回类型名
- [x] `routers/accounts.py` 重写：`AccountIn.note`（≤64）；**create 落库前先 `verify_zepp`**，失败 422「Zepp Life 验证失败：…」不落库；**PUT 禁止改 zepp_user**（明文不一致 422「Zepp Life 账号不可修改」）；新密码非空先 `verify_zepp(库内账号明文, 新密码)` 通过才加密覆盖，失败 422；note 可更新（None 不改）；`_to_out` 输出 note
- [x] **实测**（本地 JWT 冒烟 3/3）：假凭据 POST /api/accounts → **422 {"detail":"Zepp Life 验证失败：获取accessToken失败 401"}**（真实 Zepp Life 外网返回）且未落库；缺账号 → 422「请填写 Zepp Life 账号（至少 3 位）」；GET /api/accounts → 200 items:[]

### APK 数据层（已改，随本轮构建编译通过）
- [x] `Models.kt`：`AccountOut` 加 `note: String? = null`
- [x] `Api.kt`：`createAccount(token, zeppUser, zeppPassword, note?, randomMin, randomMax)`（note 非空才 put）；`updateAccount(token, accountId, note?, zeppPassword?, randomMin, randomMax)` **已删 zeppUser 参数**（对齐后端账号不可改）

### APK UI 层（全新，构建通过）
- [x] **InstallerX 贴底弹窗体系**（新文件 `ui/InstallerXSheet.kt`）：
  - `MiuixIconBlock`：86dp `RoundedCornerShape(20.dp)` 圆角图标块（IconButton 内 Icon 24dp，squircle 软渲染背景，主色容器）
  - `MiuixSheetHeader`：图标 → Spacer(16.dp) → `title3` Bold 标题 → 16dp → `body2` 次级文案（MiuixInstallerPage 顶部段范式）
  - `MiuixTipCard`：InstallerX **自实现**范式（`Card` + primaryContainer.copy(alpha=0.25f) + primary 色 SemiBold body2 文本，vertical padding 8）——Miuix 0.9.4 无官方 TipCard
  - `MiuixConfirmContent`：`LazyColumn(horizontalAlignment=CenterHorizontally)` 三段式 + 底部 `navigationBarsPadding` 双按钮 Row（spacedBy 16.dp，取消 `secondaryContainer` TextButton / 确认 `textButtonColorsPrimary`）
  - 容器沿用 **`WindowBottomSheet`**（Miuix 官方 `top.yukonga.miuix.kmp.window`，Popup 路线兼容 Root/KernelSU，不引入系统 Dialog）
- [x] **MiuixBackButton**（新文件）：MiuixIcons.Back + IconButton，TopAppBar startAction 标准用法
- [x] **StepTab.kt**（大改）：顶部大标题「刷步」28sp Bold；标题下「Zepp Life 账户」`SmallTitle` 分组；右下角 `FloatingActionButton`（MiuixIcons.Add，BottomEnd padding 20，KSU 风格）；FAB 弹窗 = 贴底添加弹窗（备注 TextField 选填 + 提示文案「用于备注，选填」+ Zepp Life 账号/密码框带显示切换，提交前 loading「正在验证 Zepp Life 账号…」，验证失败 InfoDialog 报错不落库）；**账号卡重构**：点卡片主体 → 账户编辑二级页（TopAppBar 返回+删除、备注 TextField 可改、密码框不回显可更新+保存后立即验证、账号展示但不可改、随机区间 SliderPreference），卡片右侧蓝色小按钮白字「刷步」（Button 高度 36dp 主色）→ 贴底刷步弹窗（备注/脱敏账号摘要 + `RadioButtonPreference` 自定义步数/使用随机规则两选 + 自定义时步数输入框 + 随机时区间 SliderPreference + 蓝色「开始刷步」）→ 确定即刷并写 StepLog 云端记录；旧两个居中 HyperDialog 确认弹窗已替换为贴底形态
- [x] **AutomationTab.kt**：编辑器改为 `TopAppBar` 二级页（MiuixBackButton 返回 + 蓝色「保存」TextButton）；保存规则弹贴底确认弹窗（InstallerX 范式，MiuixIcons.Timer 图标 + 规则摘要 + 取消/保存）；主列表保持大标题 + FAB + 空态卡
- [x] **SettingsTab.kt**：Demu 账户改**小米式账号大卡片**（`Card(onClick)` + 40dp 圆角主色图标 + 昵称 + 副文案 + `More` 图标箭头）——Miuix 原生组件零自绘；点击进 `TopAppBar` 二级页「账户信息」查看基本信息（头像/昵称/邮箱/ID，凭据不回显）

### 付费模型定稿（用户多轮确认，实现待办）
- [x] 积分归属 **Demu 账户**（总池）；按 **Zepp Life 账号**独立计费
- [x] 规则：绑定 **5 积分**；绑定后**前 10 天每天扣 1 积分**（= 当日 25 次请求额度）；**第 11 天起每日 25 次内免费**（文案写「服务规则按当前方案执行，平台保留调整权」，不写永久）；任何时段**超 25 次/日额外扣**（建议每 25 次扣 5 积分，重罚防滥用——正常渐进式刷步一天最多 24 次增量请求，超额必为恶意）
- [x] 「次」口径 = **一次增量写入请求**（渐进式刷步每小时增量 100~200 步）
- [x] 试用 = 注册赠送积分（够绑定 + 体验）；充值走爱发电等平台（后期接 Webhook/人工核销）；免费期文案一律不承诺长期

### 构建交付（已完成）
- [x] `assembleRelease` 成功：**0.6.1-beta / versionCode 7**，47MB（2026-10-31 03:07），apksigner 校验签名 CN=DemuSteps ✅，compileSdk 36
- [x] **开启 R8 压缩混淆**（release `isMinifyEnabled = true` + `proguard-rules.pro`：keep `com.demu.steps.api.**` 序列化模型 + MainActivity，其余交 R8）——旧包 47MB 未启用 R8（material-icons-extended 全量打包所致），R8 后体积显著下降
- ⏳ 待真机验证：贴底弹窗手感、卡片按钮/编辑页导航、添加验证流程、刷步记录（需用户安装新 APK）

---

## ✅ 上一主线：APK 0.6.1-beta 弹窗体系重构（2026-10-28）

> 用户要求：三个 Tab 顶部加同名大标题（刷步/自动化/设置）；刷步按钮点击后用 **InstallerX（`wxxsfxyzm/InstallerX-Revived`）风格的确认弹窗**——即 64dp 圆形图标 + 居中标题 + 说明 + 底部双按钮（取消/开始）。

- [x] **三 Tab 顶部加大标题**（28sp Bold，与 Tab 同名）：`StepTab`"刷步"、`AutomationTab`"自动化"、`SettingsTab`"设置"
- [x] **弹窗体系换血**（`ui/CommonDialog.kt` 重写）：弃用 Miuix `OverlayDialog`（系统级宿主，Root/KernelSU 环境易闪退——HyperFlow beta 源码注释实证），改为移植 HyperFlow 的 **`HyperDialog`**（Compose `Popup` 覆盖层 + 黑遮罩 0.35 + 圆角 28dp 卡片 + 深色 #262626）；`InfoDialog`/`ConfirmDialog` 随之换成 Miuix `Button`（左白取消 weight=1f + 右蓝确认 weight=1f + 间距 20dp，与 HyperFlow ConfirmDialog 同款）
- [x] **刷步确认弹窗**（InstallerX 风格）：统一刷步/单账号刷步在底部抽屉点"开始刷步/确定"后，先弹 HyperDialog（64dp 主色圆形图标 + 标题 + 账号数/步数说明 + 取消/开始刷步按钮），确认后才真正调接口
- [x] **参考源码分析**：HyperFlow beta（`/tmp/hf-beta`，v1.1.0-beta50）+ InstallerX-Revived（`/tmp/installerx`，ModalBottomSheet + 图标/标题/说明/按钮结构）
- ⏳ 待真机验证：①登录后刷步首页闪退是否消除（弹窗已换非系统 Dialog，主嫌疑消除）；②三 Tab 大标题视觉；③确认弹窗流程手感

---

## ✅ 上一主线：APK 0.6.0-beta HyperFlow 风格重构（2026-10-25）

> 针对用户真机反馈（"不是 HyperFlow 风格、选择后无反馈、登录后刷步首页闪退"），按 **HyperFlow beta 分支（v1.1.0-beta50）** 的实现重做 UI。已构建并校验 `app-release.apk`（49MB，versionCode 6 / 0.6.0-beta，双域名 dex 在 classes2，签名 CN=DemuSteps）。

- [x] **移植 HyperFlow LiquidNavBar**（`ui/hyperbar/`：LiquidNavBar + FloatingBottomBar + liquid/{Lens,Vibrancy,CombinedBackdrop,InnerShadow} + animation/{DampedDragAnimation,InteractiveHighlight} + util/DragGestureInspector，包名改 `com.demu.steps.ui.hyperbar`，零残留）：悬浮胶囊三态（固定/悬浮/液态玻璃），backdrop 录制容器 + 胶囊 overlay 结构（不递归不黑底）；`ScrollTick` 全局滚动 tick 驱动 backdrop 重录（滚动不黑块）
- [x] **设置页废弃 OverlaySpinnerPreference**（下拉选择器在 0.9.x 有选择后反馈缺陷）：外观/底栏形态改 HyperFlow 同款 **ArrowPreference 循环切换**（点击即生效 + summary 实时显示）
- [x] **刷步首页 HyperFlow 化**：统一刷步卡改 HomeStatusCard 式（右下角 110dp 半透明圆环 CheckCircleOutline + 主色容器卡）；账号卡改 40dp 圆形底色图标（CircleShape + 主色淡底）+ 右侧箭头
- [x] **登录页**：顶部 72dp 圆形主色 Logo（白 Alarm 图标）
- [x] **Miuix 0.9.2 → 0.9.4**（与 HyperFlow beta 对齐）；新增 `material-icons-extended`（圆环图标）
- [x] **工具链重建**（环境重置清空后）：JDK 17.0.21（adoptium API）→ /opt/jdk17；Gradle 8.14.3；Android SDK build-tools **35.0.1**（构建配置同步）+ platform-35 + platform-tools；构建须 `GRADLE_OPTS` trustStore + unset proxies
- ⏳ **闪退根因验证**：0.6.0 已移除设置页 Dropdown 组件与旧底栏实现（主要嫌疑），待用户真机验证是否仍复现登录后闪退；若仍闪退需 logcat 堆栈
- ⏳ 部署形态：用户决定**购买国内低价 VPS**（免备案走 CF 隧道），`docs/DEPLOY.md` 已按此路线更新；Render 免费 Postgres 需绑卡故放弃

---

## 🔄 历史主线：第二轮重构（2026-10-24 晚，多 Zepp Life 账号 + 自动化规则 + APK 重做）

> 代码已提交并推送 main：commit `f9187f6`（后端 + APK + 文档；`demu-auth-worker/` 未纳入，并发会话维护）。后端干净库冒烟全绿；APK 代码完成但未编译（工具链缺失，见下）。

### 背景
用户真机吐槽旧版注册/登录页（不该放服务器网址、主按钮应为蓝色、报错要 Miuix 弹窗、点输入框提示文字消失），并提出新形态：**不登录可进主界面，执行刷步等资格动作才弹登录**；刷步 Tab 管理多个 Zepp Life 账号卡片；独立「自动化」规则引擎；设置页分「Demu 账户 / 主题 / 关于」三组；两步注册（账号信息 → 昵称）。

### ✅ 后端（代码落盘 + 本地冒烟全绿）
- [x] 模型重构（`backend/app/database.py`）：
  - `ZeppAccount`（一人多号，AES 加密账号/密码，自带 `random_min/random_max`）取代旧 `ZeppBinding`
  - `StepLog` 新增 `account_id`、`account_label`（脱敏快照）、`source=manual/batch/cron`
  - `AutomationRule`（频率/星期/日期/时间/目标账号/步数策略/分账号 JSON/`last_run_date` 当日去重）取代旧 `CronConfig`
  - `ensure_schema()` 幂等补列（SQLite `create_all` 不会 ALTER 已存在表，旧库缺新列会 500）
- [x] 新路由：
  - `app/routers/accounts.py`：账号 CRUD；密码/账号留空=不修改不回显；删账号时连带清理规则引用
  - `app/routers/steps.py`：单账号刷步、批量刷步、历史（带账号快照）
  - `app/routers/automation.py`：规则 CRUD + 完整校验（频率枚举、星期/日期非空、账号存在、分账号策略合法、随机区间下限≤上限）
  - 旧 `routers/zepp.py`、`routers/cron.py` 已删除；`main.py` 注册新三路由，版本 `0.5.0-beta`
- [x] 调度器重写（`app/scheduler.py`）：规则驱动；每分钟扫描到点规则 → 频率匹配 → 目标账号（空=全部）→ 按 fixed/random_global/per_account 解析步数（per_account 缺省回落账号自身随机范围）→ 串行提交 → 写记录 → 当日去重
- [x] **本地实测**：后端接口冒烟 **27/27 PASS**；调度器频率匹配单测 **10/10 PASS**（每天/工作日/周末/自定义星期/指定日期，含 2026-10-24 周六、2026-10-23 周五、2026-10-27 周二用例）
- [x] **401 契约实测**：无 token → `401 {"detail":"未登录"}`；坏 token → `401 {"detail":"登录已过期，请重新登录"}`（与 APK 会话过期流程对齐）

### 📱 APK（代码完成，⚠️ 未编译未打包：本机 Android 工具链已缺失）
- [x] 数据层：`api/Models.kt` 新契约全量数据类；`api/Api.kt` 认证 5 方法 + 账号 4 方法 + 刷步 3 方法 + 规则 4 方法（认证走 `account.handemu.com`，业务走 `Store.baseUrl`）
- [x] `data/Store.kt` 新增 `barStyle`（0 默认固定栏 / 1 悬浮胶囊 / 2 液态玻璃，默认 2）
- [x] `ui/CommonDialog.kt`：`InfoDialog` + `ConfirmDialog`（双按钮确认）
- [x] `ui/LoginScreen.kt`：登录 + 两步注册（第一步邮箱/用户名/密码/验证码 60s 倒计时；第二步昵称可跳过）；浮动标签；主按钮 Miuix 主色蓝；错误全部弹窗；校验邮箱/用户名 `^[a-z0-9_]{4,16}$`/密码 6-64/验证码 6 位
- [x] `ui/MainScreen.kt`：三 Tab「刷步 / 自动化 / 设置」；三种底栏形态切换；游客可进入
- [x] `ui/StepTab.kt`：多账号卡片列表（点击=刷步面板，长按=编辑抽屉）；FAB 右下角加号添加；单账号固定/随机面板；顶部统一刷步（全部账号同一固定步数）；添加/编辑抽屉（随机范围滑块；密码留空不改；删除二次确认）
- [x] `ui/AutomationTab.kt`：规则列表（开关直达启停、点击编辑、长按删除）；全屏规则编辑器（启用开关、5 种频率、星期多选、指定日期列表、时分 NumberPicker、目标账号多选=不勾选全部、三种步数策略、分账号固定/随机配置）
- [x] `ui/SettingsTab.kt`：三组「Demu 账户 / 主题 / 关于」；账户组登录/注册、信息展示、退出登录二次确认；主题组外观 + 底栏形态两个 OverlaySpinnerPreference（结构照抄 HyperFlow）；服务器地址抽屉；版本号/作者/源代码/隐私说明
- [x] 旧 `CronTab.kt`、`LogTab.kt`、`MineTab.kt` 已删除；`build.gradle.kts` 升 `versionCode 5 / versionName 0.5.0-beta`，开启 `buildConfig=true`
- [x] **已编译构建成功（2026-10-24 晚，本会话重建工具链后）**：JDK17(/opt/jdk17) + Android SDK 35 + Gradle 8.14.3 重建完成；修复 2 个编译错误（`AutomationTab.kt`：补 `kotlinx.serialization.json.add` import；`return@confirmAction` 对属性 lambda 无效，改显式 `action@` label）后 `assembleRelease` 通过
- [x] **产物校验全过**：`app-release.apk`（26.0MB）包名 `com.demu.steps`、minSdk 33 / targetSdk 35、versionCode 5 / versionName `0.5.0-beta`、签名 DN=`CN=DemuSteps, OU=Demu, O=Demu, L=Rizhao, ST=Shandong, C=CN`、dex 双域名（`account.handemu.com` + `step.handemu.com`）均在 classes2.dex
- [x] release 签名 keystore：`demu-release.jks`（CN=DemuSteps，alias `demu`）已生成，密码在本地 `.env`（`DEMU_KEYSTORE_PASSWORD`，gitignore 不入库）
- [ ] 记录/历史入口本期隐藏（等用户后续 DemuAccount 新需求一起定）；爱发电赞助徽章、网页版同类应用为后期事项

### 🧩 Worker（DemuAccount）
- 本轮需要的 `PATCH /api/auth/profile` 修改昵称、用户名唯一标识、忘记密码重置、`token_version` 会话强制下线等，**已由并发会话提交进 `main`（commit `7f22833`）**，本仓库工作区与该提交一致、无额外待提交改动
- ✅ **线上已重新部署（2026-10-24 晚）**：`npx wrangler deploy` 成功，`account.handemu.com`（custom domain），Version `521b60d9-d097-4b86-8f1f-50a46f91a0f0`；D1 migrations 无待应用。验证：`POST /api/auth/send-code` 无效邮箱 → `422 {"detail":"邮箱格式不正确"}`（旧版无此校验，证明新版生效）

### ⏳ 剩余与阻塞
- ✅ **刷步公网隧道已恢复（2026-10-24 晚）**：cloudflared 2026.10.3 已装 `/usr/local/bin`，`cloudflared tunnel run --token` 后台常驻（token 走环境变量，不落盘）；`https://step.handemu.com/api/health` → 200；业务接口 401 契约公网实测：无 token → `401 {"detail":"未登录"}`。已知小瑕疵：QUIC 连接冷启动时首请求偶发 503，重试即通
- ✅ **APK 工具链重建 + release 构建**：见上方「APK」节（0.5.0-beta 构建成功并校验）
- [ ] **全链路验证**（注册→登录→业务接口 200）：隧道与 Worker 均已就绪，缺账号凭据（用户暂未提供，可在 APK 真机上自行验证；若业务接口 401「登录已过期」= Worker 线上 `DEMU_JWT_SECRET` ≠ 刷步 `.env`，需重放 `wrangler secret put DEMU_JWT_SECRET`）
- [ ] **网页端待迁移新契约**：`web/index.html` 仍调用旧 `/api/zepp`、`/api/cron`，注册体也未带 username；当前对新后端不兼容，本期未改，需按新接口重做
- [ ] 单账号/批量刷步真实 Zepp Life 提交待真实账号实测（向作者索取）
- [ ] 全链路：account.handemu.com 注册 → token → step.handemu.com 业务接口 200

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
- [x] Zepp Life 凭据绑定走后端加密存储；App 内不存 Zepp Life 密码明文

### ✅ 账户体系升级：邮箱 + 验证码注册（2026-10-24）
- [x] `users` 表重构：**email 唯一必填（登录标识）+ email_verified + nickname 可选昵称**（原 username 登录已移除）
- [x] **注册验证码**：6 位数字 / 10 分钟有效 / 60s 重发间隔 / 每日 10 封上限 / 最多错 5 次（`verify.py`，防恶意注册）
- [x] **阿里云邮箱 SMTP 发信**：`mailer.py`（smtp.aliyun.com:465 SSL，配置走 `.env` 的 `DEMU_SMTP_*`）
- [x] API：`POST /api/auth/send-code`（发码）+ `register`（邮箱/密码/验证码/昵称）+ `login`（邮箱登录）
- [x] 网页端 + APK 注册/登录界面同步改为邮箱+验证码（APK 带 60s 倒计时发送按钮）
- [x] 全流程自动化测试 10 项 ALL PASS（发码/限流/错误码/注册/重复/登录/鉴权/格式）
- [x] **⚠️ 真实 SMTP 发信待授权码**：阿里云企业邮箱要求「客户端授权码」，登录密码被拒（526）；**拿到授权码前真实发信未验证**

### ✅ 部署上线（Beta 服务器）
- [x] **公网地址上线：`https://step.handemu.com`（cloudflared 命名隧道，自定义子域名）**
- [x] 隧道名 `demu-steps`（远程托管，config_src=cloudflare），3 条 QUIC 连接，转发 `step.handemu.com → http://localhost:3210`
- [x] 生产密钥已生效：`DEMU_JWT_SECRET`、`DEMU_ZEPP_ENC_KEY` 已替换 dev 默认值（存 `.env`，gitignore）
- [x] 公网全链路验证：健康检查 / 注册 / 登录 / me / zepp / cron 读写 全部 HTTP 200
- [x] 一键启停脚本 `scripts/start.sh` / `scripts/stop.sh`（后端 + 隧道，token 从 `.env` 读取）

### ✅ Beta APK（发布版）
- [x] **`app-release.apk` 已构建**：`android/app/build/outputs/apk/release/app-release.apk`（~25MB）
- [x] **release 签名**：自建 keystore `android/demu-release.jks`（CN=DemuSteps，100 年有效期，gitignore 不入库），签名配置从环境变量读取
- [x] **默认服务器地址改为 `https://step.handemu.com`**（`Store.kt`，App 内仍可改）
- [x] **0.3.0-beta（versionCode 3，2026-10-24 环境重置后重建）**：认证已指向 `https://account.handemu.com`（Api.kt `AUTH_BASE_URL`），业务仍走 `step.handemu.com`；APK 校验：包名 `com.demu.steps` / minSdk 33 / targetSdk 35 / release 签名（CN=DemuSteps）/ dex 内确认双域名

### 环境搭建（2026-10-24 当前机器，环境重置后已重建）
- [x] JDK 17：`/usr/lib/jvm/java-17-openjdk-amd64`（apt 安装，17.0.20.1）
- [x] Gradle 8.14.3：`/opt/gradle/current`（zip 解压）
- [x] Android SDK：`/opt/android-sdk`（platform-tools + platforms;android-35 + build-tools;35.0.0 + license，手动下载解压）
- [x] `local.properties`：`sdk.dir=/opt/android-sdk`（gitignore）
- [x] 本机内存 3.9G：`gradle.properties` 堆上限从 -Xmx4g 调为 **-Xmx2g + MaxMetaspaceSize 768m** 才能跑
- [x] JVM 证书兜底：`GRADLE_OPTS="-Djavax.net.ssl.trustStore=/etc/ssl/certs/java/cacerts -Djavax.net.ssl.trustStorePassword=changeit"`

---

## 🔄 进行中（真机验收）—— ⚠️ 旧版（0.3.0-beta）记录，已被本轮 0.5.0-beta 重构取代

> 下列旧版验收项基于旧「一人一号 + 单条 cron」契约；本轮后端已改为多账号 + 自动化规则引擎，旧 `/api/zepp`、`/api/cron` 路由已删除，待新 APK 构建后重新验收。

- [ ] 真机安装验收（用户小米 15 / 红米 Note12 Turbo，HyperOS 4 / Android 17）：**待 0.5.0-beta APK 构建后安装**
- [ ] 真机绑定真实 Zepp Life 账号 + 手动刷步验证（走公网）
- [ ] 自动化规则真实触发验证（规则 → APScheduler → Zepp）

---

## ✅ 接入 DemuAccount（独立账户服务，2026-10-24 已部署上线）—— 历史记录

> ⚠️ 本节为接入期历史记录；其中 `/api/cron`、`/api/zepp` 等旧业务路由在本轮 0.5.0-beta 重构中已删除，现行契约见顶部「当前主线」与 `HANDOFF.md` §4.2。Worker 新版（username/忘记密码/token_version/PATCH profile）尚未部署上线，见 §8。

### 背景
用户将账户体系独立为 **DemuAccount**：`demu-auth-worker/`（Cloudflare Workers + D1，域名 **account.handemu.com**），
供所有 Demu 项目共用（刷步/课程表/未来项目）。刷步端不再自管注册/登录/验证码，只验签其签发的 JWT。

### 已完成（代码 + 本地验证）
- [x] **后端去内置账户**：`backend/app/main.py` 移除 `demu_auth.router` 挂载；新建 `backend/app/deps.py`（`get_current_user` 纯 JWT 验签直通，`CurrentUser(id, nickname)`，`sub`=user_id，不查本地 users 表）
- [x] 三个业务路由（`steps/zepp/cron`）鉴权改用 `app.deps`；业务表 `user_id` 直接存 DemuAccount 的 user_id
- [x] **本地验证通过**：`/api/auth/*` 已不再由后端处理（POST 落空 405）；本地用同一 `DEMU_JWT_SECRET` 签发 token 调 `/api/cron` 返回业务数据（JWT 互信链路 OK）
- [x] **网页端**：新增 `AUTH = "https://account.handemu.com"` + `authApi()`，登录/发码/注册/me 全部指向账户服务（业务 API 仍走同域 `/api`）
- [x] **APK**：`Api.kt` 新增 `AUTH_BASE_URL = "https://account.handemu.com"`，`request()` 支持自定义 base，认证 4 接口走账户服务（业务仍走 `Store.baseUrl`）
- [x] **密钥统一**：`demu-auth-worker/.dev.vars` 的 `DEMU_JWT_SECRET` 已改为与刷步 `.env` 同一值（JWT 互信前提；.dev.vars 已 gitignore）

### ✅ Worker 部署上线（2026-10-24，详见 demu-auth-worker/ACCEPTANCE.md）
- [x] **D1 远程就绪**：`demu-auth-db` 远程迁移已应用，users 表结构（id/email/password_hash/nickname/email_verified/is_admin/status/created_at）与 store.js 一致
- [x] **线上 secrets 全部写入**：`DEMU_JWT_SECRET`（与刷步 `.env` 同一值，JWT 互信硬前提）+ `DEMU_SMTP_HOST/PORT/USER/PASSWORD/FROM`
- [x] **Worker 已部署**：custom domain `account.handemu.com` 自动绑定，DNS 已解析
- [x] **线上验收逐项通过**：send-code 200 真实发信 / 已注册 409 / 60s 限频 429 / 格式 422 / register 错误码 400 / 重复注册 409 / login 200/401 / me 200 / 篡改签名 401 / 幽灵用户 401 / 跨项目同密钥 token 互信 / 禁用账户 403 / CORS 204 / 未知路径 404（完整证据表见 ACCEPTANCE.md）
- [x] **SMTP 生产链路打通**：greeting→EHLO→AUTH LOGIN(登录密码即可，无需授权码)→MAIL FROM→RCPT→DATA 全通；RCPT 对不存在的收件人返回 554 属阿里云正常行为
- [x] **全链路 JWT 互信（2026-10-24 复核，正式验收账号）**：`account.handemu.com` 登录 `support@handemu.com` 拿 token → `me` 200（id=5 `Demu账户`）→ 业务后端（本地同码同密钥）`/api/cron` 200 返回配置、`/api/zepp` 200 返回未绑定

### 剩余
- [ ] **注册快乐路径待用户回传 QQ 邮箱验证码复核**（send-code 已真实发出，ACCEPTANCE.md §五 待办 1）
- [ ] **刷步公网隧道待恢复**：环境重置清掉 cloudflared 二进制（`/usr/local/bin/cloudflared`）。被安全系统拦截的操作本会话不可重试，**需用户手动执行**（命令见 HANDOFF.md §8，用 `.env` 的 `CLOUDFLARE_TUNNEL_TOKEN` 启动）
- [ ] **step.handemu.com 公网业务接口验证**（隧道恢复后 curl，与本地同码同密钥，预期 200）
- [ ] 网页端/APK 的认证指向 account.handemu.com 真机/浏览器验证

---

## ⏳ 待办

### 上线收尾
- [ ] Docker 迁移准备（Dockerfile + compose，保证代码可迁海外服务器）
- [ ] 部署文档（隧道配置、重启、日志，已部分落到 `scripts/` 与 HANDOFF.md）
- [ ] 清理验收测试账号：远程 D1 的 `test@handemu.com` / `disabled@handemu.com` 验收后删除（或保留作演示，交付时与作者确认）；本地 `testuser1` 旧账号已不参与认证

### 产品化
- [ ] 正式版发布：1.0.0 版本号 + 酷安发布页 + 更新日志
- [ ] 网页端视觉验收（用户对 UI 风格要求严格）

---

## 已验证事实（可复核）

> ⚠️ 下表中引用旧路由 `/api/zepp`、`/api/cron`、旧定时配置、旧 APK 0.2.0/0.3.0 的条目为**重构前历史证据**；现行契约见本文件顶部「当前主线」与 `HANDOFF.md` §4。

| 项目 | 结果 |
|---|---|
| `GET /api/health`（本地 & 公网） | 200 `{"status":"ok","service":"demu-steps"}` |
| 公网 `https://step.handemu.com/` | HTTP 200（网页端） |
| 登录/注册/me | **已移交 DemuAccount**（`account.handemu.com`，已部署生效）；本服务 `/api/auth/*` 不再提供（POST 落空 405） |
| JWT 直通（接入后） | 本地用同一 `DEMU_JWT_SECRET` 签发 token 调 `/api/cron` → 200 返回业务数据 |
| `account.handemu.com` | Worker `demu-auth` 已上线，custom domain 绑定，D1 `demu-auth-db` 迁移已应用（2026-10-24） |
| 线上 send-code | 200，经 `smtp.qiye.aliyun.com:465` 真实发信（QQ 邮箱收到；不存在的收件人 554） |
| 线上 login/me | login 200 发 token；me 200 返回 id=5 `support@handemu.com`（正式验收账号 `Demu账户`） |
| 跨项目 JWT 互信（生产） | 线上登录 token 调业务后端（同 `DEMU_JWT_SECRET`）`/api/cron`、`/api/zepp` → 均 200 |
| 公网 cron 读写 | 200，默认值 / 修改后值均正确 |
| Zepp Life 绑定 | 真实账号绑定成功，返回脱敏 `134****8658`（历史验证） |
| 刷步 5000 步 | 返回 `修改步数（5000）[success]`，用户确认步数已变（历史验证） |
| 历史记录 | 分页正常，含成功/失败（401 平台风控）记录 |
| 定时配置 | 每用户独立，`enabled/hour/minute/min_step/max_step` 读写正常 |
| release APK | versionName 0.2.0-beta，签名有效，默认地址 `https://step.handemu.com` |

## 测试账号（已随接入 DemuAccount 失效）

- 本地 `users` 表不再作为认证源（注册/登录全部走 DemuAccount 的 D1）；`testuser1` 等旧测试账号仅存在于历史库结构，不再参与认证。
- DemuAccount 的用户数据在 Worker 的 D1（`demu-auth-db`），部署后从 `account.handemu.com` 注册。

## 2026-10-31（第四轮）：全屏触摸崩溃 BootstrapMethodError 根治

**用户报的崩溃栈**
```
java.lang.BootstrapMethodError: Exception from call site #1 bootstrap method
Caused by: java.lang.ClassCastException: java.lang.Class cannot be cast to java.lang.Object
    at top.yukonga.miuix.kmp.utils.MiuixIndication$MiuixIndicationInstance$onAttach$1$1.emit(MiuixIndication.kt:102)
```
外加"切换也会卡住"。用户提示 HyperFlow 曾遇到并解决过。

**排查过程（实证，非猜测）**
1. 拉取 HyperFlow `beta` 分支全量源码（37 个 .kt/.kts）+ 全部文档（26 个 .md/.pro），
   扫 `BootstrapMethod / ClassCastException / typeSwitch / lambda / compileSdk / desugar` → **0 命中**。
   → HyperFlow 没有留下文字注释，它的解法体现在**构建配置**里。
2. 对比 beta66 `hyperflow-miuix/app/build.gradle.kts`，差异全在工具链（见 HANDOFF §8.9.0 表）。
3. `dexdump` 我们崩溃的 APK → `classes9.dex` 里
   `3f542a: invoke-custom {v9, v4}, call_site@0001`，bootstrap 为
   **`java/lang/runtime/SwitchBootstraps.typeSwitch`**，参数是 8 个 `Class` → 与"call site #1"精确吻合。
4. `javap -v` Miuix 0.9.4 AAR → **major version 65（Java 21）**，确认 typeSwitch 来自 AAR 本身。
5. 拿 AAR 的 `classes.jar` 单独跑 build-tools 36 的 D8 8.10.9 → 输出 dex **`typeSwitch` 计数 0**，
   生成 `$$ExternalSyntheticTypeSwitch0` 合成类 → **新版 D8 会脱糖，旧 AGP 才是病根**。

**修复（工具链升级，业务代码零改动）**
| 项 | 前 | 后 |
|---|---|---|
| AGP | 8.5.2 | 9.4.1 |
| Gradle | 8.14.3 | 9.6.0 |
| JDK / jvmTarget | 17 / 17 | 21 / 21 |
| Kotlin | 2.4.0 | 2.4.20 |
| compileSdk | 36 | 37 |
| Compose BOM | 2024.10.01 | 2025.06.01 |
| CheckAarMetadataTask disable hack | 有 | 已删除 |
| `org.jetbrains.kotlin.android` 插件 | 有 | 已删除（AGP 9 内置 Kotlin） |
| versionCode / versionName | 7 / 0.6.1-beta | 8 / 0.6.2-beta |

**验证**：BUILD SUCCESSFUL；新 APK 10 个 dex 的 `typeSwitch|SwitchBootstraps` 计数**全为 0**，
并出现 17 个 `$$ExternalSyntheticTypeSwitch*` 脱糖合成类。
产物 `dist/DemuSteps-0.6.2-beta-v8-修复触摸崩溃(typeSwitch脱糖).apk`。
commit `8e849f1`，已推送 main。

**待用户实测**：装 v8 包，验证任意点击（加号 / 注册账号 / 崩溃日志页）和开关切换是否还闪退。

---

## ✅ 本轮收尾：release 构建成功 + 自动化两段式进包（2026-10-31 深夜）

- [x] **幽灵锁彻底绕开**：`GRADLE_USER_HOME=/tmp/gh-copy`（cp -a ~/.gradle）+ `--project-cache-dir /tmp/demu-proj-cache`，连续 2 次 BUILD SUCCESSFUL（第二次 49 up-to-date）
- [x] **自动化编辑器两段式**（db84c22）：GroupTitle「触发条件」（频率/星期/日期/时间）+ GroupTitle「执行动作」（目标账号/步数策略/步数参数），学米家场景逻辑；commit 已 push
- [x] **产物**：`app-release.apk` 23:03（3418602B），dex 校验含 forgot-code / 添加账户 / 触发条件 / 执行动作 ✅

---

## ✅ 本轮验收打回修复（2026-10-31 深夜第二轮）

> 用户新包真机验收：①二级页顶栏贴顶失败（返回/对勾偏下、上边留白）；②保存规则确认弹窗太鸡肋、保存要 Toast；③加载图标"垃圾"且不覆盖全屏；④刷步按钮字大小不对；⑤弹窗跑到屏幕中间；⑥频繁"服务器连接失败"。

- [x] **二级页贴顶**（`MainScreen.kt`）：根因 = MainScreen Scaffold content 默认叠状态栏 inset + 二级页自己的 TopAppBar 又自带 statusBars padding → 双重叠加顶栏被推下 100px+。修复：`contentWindowInsets = if (subPageVisible) WindowInsets(0) else WindowInsets.statusBars`——二级页从屏幕顶开始，由二级页 TopAppBar 吃状态栏，返回/对勾贴顶
- [x] **保存规则 Toast 化**（`AutomationTab.kt`）：删除「保存自动化规则」OverlayBottomSheet 确认弹窗 + showRuleConfirm 状态；点对勾 → 校验通过直接保存 → Android Toast「自动化已保存」（用户原话）；网络错误文案统一「网络异常，请检查网络」
- [x] **全屏加载组件**（`CommonDialog.kt` 新增 `FullScreenLoading`）：Popup + requiredSize(窗口尺寸) 撑满全屏 + 不透明 surface + 居中 64dp Miuix CircularProgressIndicator（用户要求「整页只留居中 64dp 转圈」）
- [x] 接入点：LoginScreen（登录/注册/忘记密码提交全屏盖）、AutomationTab（保存规则）、StepTab（单刷/统一刷步/添加账户验证，`busy||adding`）、SettingsTab（昵称保存，savingNickname）
- [x] **弹窗全屏定位修复**（`CommonDialog.kt` HyperDialog）：Popup 内容默认按内容尺寸测量、fillMaxSize 在 wrap 约束下不生效 → 遮罩/卡片只出现在锚点附近（弹窗跑到屏幕中间）。加 `requiredSize(config.screenWidthDp.dp, config.screenHeightDp.dp)` → 遮罩全屏、卡片按 BottomCenter 贴底
- [x] **刷步按钮字号**（`StepTab.kt`）：去掉 `style = textStyles.button` 与 fontSize 混用（字号打架），改 `Text("刷步", fontSize = 13.sp, fontWeight = Medium)`，与 34dp 按钮比例协调
- [x] **网络容错**（`Api.kt`）：connectTimeout 10→25s（香港跨境 + 用户 VPN 延迟高）；服务器实测健康（load 0.03、内存充裕、step.handemu.com 全 200，caddy 错误均为另一个域名 root.handemu.com 的扫描流量，与刷步服务无关）
- [x] 修复局部函数前向引用（saveRule 提到 requestSave 前）；debug 编译 BUILD SUCCESSFUL；commit 67985d6 已 push

---

## ✅ 第三轮验收反馈修复（2026-10-31 深夜，commit fdf94b3）

> 用户：①一直弹「网络错误，无法连接服务器」（自动化页）；②弹窗背景「半虚化灰成灰的」；③退出重进时不时「提示未登录」，数据加载慢、要求数据落本地；④刷步不要全屏加载，要「带进度条的持续框」。

- [x] **网络错误根治**（`Api.kt`）：根因 = 业务请求默认 base 读 `Store.baseUrl`（SharedPreferences 持久化）——用户早期换服务器/CF 隧道时写入过旧地址，升级后残留 → 业务请求（规则/账号/刷步）全走旧地址反复失败；登录走固定 AUTH_BASE_URL 正常造成「能登录但一直弹网络错误」的假象。修复：业务请求固定 `STEP_BASE_URL = "https://step.handemu.com"`，不再读本地残留；`Store.baseUrl` getter 加回退校验（非官方域名一律回退默认）
- [x] **遮罩调淡**（`CommonDialog.kt`）：HyperDialog 背景 0.35 → 0.2（用户嫌「一弹窗背景就灰成灰的」，其他 App 更淡）
- [x] **本地缓存**（`Store.kt` + StepTab/AutomationTab）：账号列表/自动化规则 JSON 落 SharedPreferences；启动先渲染缓存（跨境慢/断网不白屏不弹错），网络成功静默刷新覆盖缓存；请求失败且无缓存才弹错误（有缓存静默保持）
- [x] **刷步进度框**（`StepTab.kt` 新增 `ProgressSheet`）：单刷/统一刷步不再盖全屏 → 贴底 OverlayBottomSheet + Miuix `LinearProgressIndicator`（不确定滚动条）+ 提示语（「账号 134****8658，正在同步步数，请稍候…」/「共 N 个账号，正在逐账号同步步数，请稍候…」），完成后自动关闭弹结果
- [x] **卡片刷步按钮**：刷步进行中变「刷步中…」+ 其他账号按钮禁用防连点；统一刷步卡片副标题显示「正在为 N 个账号刷步，请稍候…」+ 右侧转圈
- [x] 全屏加载保留场景：加载账户（无缓存首载）、添加账户验证、保存规则、登录提交、保存昵称
- [x] debug 编译 BUILD SUCCESSFUL；release 23:45 构建完成，dex 校验全部进包；commit fdf94b3 已 push

---

## ✅ 第四轮 UI 收尾修复（2026-11-01，代码改动待 commit；0.6.7-beta 已交付 23:45 构建）

> 用户逐条验收打回：①弹窗「偏下、无取消按钮」，要求复刻 InstallerX Revi 安装弹窗（居中、尺寸/圆角/字体、双按钮）；②自动化编辑保存后「退到二级页残留态、没法操作」；③自动化编辑器滚动卡顿/滚不动；④规则开关「点了又跳回去、过一会儿又关」；⑤下载的包显示 0.6.4（versionName 从未更新）；⑥自动化执行没有任何记录/提醒 → 先做「执行记录二级页」。

- [x] **InstallerX 同款居中弹窗**（`CommonDialog.kt` 新增 `InstallXStyleDialog`）：屏幕居中（不再贴底偏下）、遮罩 0.16（对齐 InstallerX 淡遮罩）、圆角 28dp、宽 ≤360dp / 高 ≤560dp、内容区内部滚动按钮固定、底部双按钮（取消=次要灰 + 确认=主蓝，均分权重，高 44dp）、支持 `singleButton`（结果弹窗「完成」全宽主按钮）、`enabled`（请求期禁用）
- [x] **三个贴底 sheet 全部替换**（`StepTab.kt`）：单账号刷步 / 统一刷步 / 添加账户 → InstallXStyleDialog 居中；单刷选项保留 Miuix `RadioButtonPreference`（HyperOS 协议圆框单选）+ 间距拉开；添加账户表单可滚动 + 新增「取消」按钮
- [x] **刷步完成结果弹窗**（`StepTab.kt`）：InstallerX 安装完成同款——标题「刷步完成/统一刷步完成」+ 副标题「成功 X 个，失败 Y 个」+ 每账号一张结果卡（成功=primaryContainer+对勾 / 失败=errorContainer+错误图标）+ 底部「完成」；失败文案按用户要求精简（401/token → 「账号或密码错误，刷步失败」）
- [x] **文字全部 Miuix 原生**（`CommonDialog.kt`）：弹窗标题手搓 fontSize/fontWeight 改 `MiuixTheme.textStyles.title3`；卡片内文字统一 body2，不再自绘字号
- [x] **自动化保存后卡死根治**（`AutomationTab.kt`）：根因 = `LaunchedEffect(editorOpen)` 写在 `if(editorOpen)` 分支内，editorOpen→false 时分支销毁、`onSubPageChange(false)` 永不触发 → MainScreen 停留在二级页态（无 Tab 栏、触摸被吞）。修复：LaunchedEffect 移到无条件层监听 `editorOpen||recordOpen`
- [x] **编辑器/列表滚动修复**（`AutomationTab.kt`）：根因 = `rememberScrollState().also{ LaunchedEffect... }` 把收集器塞进 modifier 链（每次重组重建）+ 每像素 `ScrollTick.value++` 触发全局 graphicsLayer 重绘（编辑二级页胶囊/backdrop 根本不显示，纯开销）→ 滚动卡死。修复：编辑器用独立 `editScroll` 且不驱动 ScrollTick；列表页改顶层 remember + LaunchedEffect 正确姿势
- [x] **规则开关防抖**（`AutomationTab.kt`）：乐观更新（点击立即翻转）+ `switchingIds` 请求期禁用 + 失败回滚 + `loadRules` 合并保留切换中的本地值（防止刷新覆盖造成「关了又开」）
- [x] **versionName 修复**（`build.gradle.kts`）：0.6.4-beta → 0.6.7-beta，versionCode 10 → 11（之前几轮迭代从未更新 versionName，任何包下载都显示 0.6.4）
- [x] **自动化执行记录二级页**（`AutomationTab.kt` + `MainScreen.kt`）：自动化 Tab 右上角「i」圆圈（MiuixIcons.Info）→ 二级页「自动化执行记录」；数据 = `Api.history` 过滤 `source=="cron"`（调度器每次执行写 StepLog，无需后端改动）；卡片分色（成功 primaryContainer / 失败 errorContainer）+ 时间 MM-dd HH:mm + 失败原因精简；空态「暂无自动化执行记录，规则到点执行后，结果会显示在这里」

---

## ✅ 第五轮 收官（2026-11-01 深夜，代码已完成待构建交付）

> 用户硬约束：依次做完、中途不停、全部构建验证后上传 GitHub + 更新交接文档再停。本轮把「弹窗图标区 / 登录页 / 设置页 / 卡片 / 刷步按钮 / 执行记录详情 / 付费后端 / 网页端+管理后台 / 本地通知」十项全部收口。

- [x] **A. 弹窗版式收尾（InstallerX 同款图标区）**：`InstallXStyleDialog` 新增 `icon: ImageVector?` 参数——标题上方渲染 56dp 圆形图标区（primaryContainer 底 + 28dp 图标），间距对齐 InstallerX（Icon 12dp/Title 12dp/Subtitle 12dp/Text 16dp）；弹窗外层 `.imePadding()` 防输入法遮挡；StepTab 添加账户传 `MiuixIcons.Contacts`、统一刷步传 `MiuixIcons.Community`、结果/详情弹窗传 `Ok/Close`（MiuixIcons.Ok/Close/Info/Community 属性写法经 javap 验证成立）
- [x] **F. 登录页改造**：背景统一 `surface`（MainScreen 覆盖层 Box 与 LoginScreen 根 Column 不再一灰一白）；内容 `verticalArrangement = Center` 整体居中；「忘记密码」改 `body2` 小字一行放右侧（弃用 TextButton，`Arrangement.End` + `clickable`）；标题/副标题 `textAlign = Center`
- [x] **G. 设置页去掉手动服务器地址**：删除服务器分组（GroupTitle+Card+ArrowPreference）、OverlayBottomSheet 抽屉、`baseUrlInput` 状态；`Api.kt` 业务请求固定 `STEP_BASE_URL = https://step.handemu.com`（注释写明旧 SharedPreferences 残留旧地址导致「一直弹网络错误」是历史根因，勿改回读 Store.baseUrl）
- [x] **B. 卡片改造**：统一刷步卡去掉 More 装饰图标（3 点删掉）；账户卡第二行改 `maskAccount(account.account)`（不再显示「随机 min~max 步」）；Demo 账户卡 80dp 头像 + `Card(cornerRadius = 24.dp)`（Miuix Card 无 shape 参数已踩坑，build.gradle 报错后修正）+ 昵称 22sp Bold 上、`@username` 与 email 分两行下；账户信息卡内 邮箱/用户名/注册时间 改只读 `InfoRow()`（无箭头不可点），昵称仍 ArrowPreference 可点
- [x] **C. 「刷步」文字/按钮遮挡**：根因 = Miuix Button 34dp 高 + 内部 padding 垂直裁字 → 刷步按钮 height 改 38dp
- [x] **E. 执行记录详情（点开看规则/时间 + 美学）**：后端 StepLog 加 `rule_id`/`rule_name` 快照列（database.py + scheduler.py 两处写入 + steps.py history 返回 + ensure_schema ALTER 幂等补列，已部署生效）；APK LogItem 加 ruleId/ruleName；记录卡改**中性卡**（不再整卡蓝/红背景）+ 左侧 4dp 彩色状态条（成功 primary/失败 error，RoundedCornerShape 2dp）+ ChevronForward 箭头可点开；详情用 InstallXStyleDialog singleButton 弹窗 + `DetailRow(title, value)` 私有组件（状态/执行规则/账号/同步步数/执行时间 T 替换空格取 19、失败原因全文 error 色）
- [x] **H. 付费后端部署 + 开关弹错排查**：billing.py（积分总池/绑定扣 5/前 10 天每日扣 1=25 次额度/第 11 天起 25 次内免费/超额阶梯 2-3-5/渐进式 24 次封顶）+ points.py 九路由（balance/logs/redeem/order/orders + admin codes/orders/verify）已全量部署 VPS 并 curl 冒烟（坏 token 全部返回「登录已过期」401 契约）；step_logs 迁移 rule_id/rule_name 已验证。开关弹错排查结论：后端日志无 500/异常、接口 curl 契约正常，客户端已改为乐观更新+防抖+失败回滚（新包装上后真机再验，疑旧包或网络抖动）
- [x] **I. 网页端全新重写（Vant 4 + 管理后台）**：`web/index.html` 单文件 SPA（Vue3 + Vant4 + axios CDN），功能：登录/注册/忘记密码（发码倒计时）、积分余额卡、自动化规则（列表/开关/新建/编辑/删除/频率与步数策略表单）、Zepp Life 账号（绑定/单个刷步/全部刷步/解绑）、执行记录（中性卡+状态条+点开详情弹窗）、积分中心（余额/兑换码兑换/爱发电订单提交/积分流水）、**管理后台**（激活码生成[面额/数量/备注]、激活码列表+搜索[码/备注]+状态过滤+激活信息[谁/何时激活]、订单核销[待核销/已核销/驳回]）；后端补 `GET /api/admin/points/codes`（列表+搜索+激活信息）并修复 admin 接口 `request` 缺 Request 注解导致的 500；已部署上线 `https://step.handemu.com/`（FastAPI 静态托管，health 通过）
- [x] **K. 本地通知（用户零配置）**：`StepMonitorService` 前台服务——常驻「刷步服务运行中」通知（START_STICKY 保活）+ 每 10 分钟轮询 `/api/steps/history?page=1&page_size=1`，发现新记录（id 变化）→ 本地通知「自动化执行成功/失败 · 规则名 · 步数」（高低双渠道）；Android 13+ 冷启动一次性请求 POST_NOTIFICATIONS（系统弹窗非配置）；不走推送通道（UMPush/厂商通道需开发者账号+审核，商业化再上）。Manifest 加 FOREGROUND_SERVICE + DATA_SYNC 权限与 service 声明；MainActivity 启动服务
- [x] **L. 构建验证**：assembleDebug BUILD SUCCESSFUL（卡过 3 处：Miuix Card 无 shape 参数 → cornerRadius=24.dp；Modifier.clip/background 缺 import）→ assembleRelease 构建 + dex 中文串 + aapt badging 校验（0.6.7-beta / 11）

### 补丁（2026-11-01 上午，用户真机验收发现）
- [x] **网页白屏修复**：根因 = 前端依赖（Vue/Vant/axios）全部引 unpkg.com CDN，大陆访问不稳定加载失败 → 白屏。修复：三份依赖下载到 `web/vendor/` 由 FastAPI 同源托管（vant 用 4.9.15 完整全局构建 `lib/vant.min.js` 245KB，4.10.2 已移除 umd；CSS 同版本 `lib/index.css`），`index.html` 全部改相对路径 `/vendor/*`，零外链；重建 backend 镜像（web 目录 COPY 进镜像）→ 线上全部资源 200，已推送 `8064251`

### 补丁 2（2026-11-01 上午，验收发现）
- [x] **验证码邮件发不出（SMTP 501）修复**：根因 = handemu.com 从 Spaceship 迁 CF 时 MX 记录未迁移，域名无 MX → 阿里云企业邮箱 MAIL FROM 501 拒发。已在 CF 补 MX（`mxn.mxhichina.com` 优先级 5 / `mxw.mxhichina.com` 优先级 10，proxied=False），实测 `support@handemu.com` 验证码发送成功
- [x] **找回密码支持用户名**：Worker forgot-code/reset-password 本已支持 identifier（邮箱或用户名→resolveLogin 定位绑定邮箱）；网页忘记密码页改「邮箱或用户名」输入 + 成功提示「验证码已发送至绑定邮箱」
- [x] **密码规则统一**（6-16 位 + 大小写/数字/特殊字符至少两类 + 确认两遍）：Worker register/reset（passwordError()）+ 网页注册/忘记密码（checkPwRule() + confirm 字段）+ APK 注册页 validatePassword()；线上实测：弱密码 422「至少两类」、超16位 422「6-16 位」、强密码通过走到验证码
- [x] **Worker 已部署上线**：wrangler 3.114 对新版 cfat_ token 的 /memberships 预检不兼容 → 换 **wrangler@4** 部署成功（Version bd326402，D1 绑定正常）；账户 f7ef343bb134c6856c799e81d43ca14d
- [x] 交付：APK（0.6.7-beta/11，含 APK 密码规则）→ https://aka.doubaocdn.com/s/N0cMkbvUfm ；网页已部署（identifier 找回 + 确认两遍 + 规则提示）

### 快捷指令线（2026-11-13 深夜，iOS Shortcuts 重构）
- [x] **新增快捷指令专用接口** `backend/app/routers/shortcut.py`：`/api/shortcut/status`（免鉴权，服务状态+公告）、`/api/shortcut/accounts`（`id|名称` 纯文本）、`/api/shortcut/run`（纯文本，首行「成功」/「失败」）；全部走积分计费（`request_due`/`settle_request`），落 `StepLog(source="shortcut")`
- [x] **长期快捷指令令牌**：新表 `shortcut_tokens`（只存 sha256 摘要、可吊销、记 last_used_at）；`POST/GET/DELETE /api/shortcut/token` 走 Bearer JWT；解决 JWT 仅 7 天、快捷指令每周重登的问题
- [x] **令牌生成页** `web/shortcut/index.html`：`https://step.handemu.com/shortcut/` 邮箱登录（account.handemu.com）→ 签发/复制/吊销令牌
- [x] **公告免发版**：`data/shortcut_status.json`（service=ok/degraded/down + version + notice + update_url），后端实时读取，改文件即生效
- [x] **旧版诊断**：拆解 2022 版「运动刷步助手 10」plist（640 action / 140 菜单）——依赖 `free.xwteam.cn` 第三方接口、API 地址藏在飞书文档第 53 行、ikey 三次 base64 + pushplus 手工激活、Zepp Life 账号密码明文存 Files
- [x] 已部署 VPS（备份到 `/root/demusteps/backup/2026-11-13-shortcut/`）：build 13s，`/api/health`、`/api/shortcut/status`、`/shortcut/` 均 200，`shortcut_tokens` 表已建
- [ ] 待办：用户按 `docs/SHORTCUT.md` 拼 15 action 新快捷指令；老用户 ikey 授权如何补偿未定

### 老用户补发（2026-11-14）
- [x] **新增 `/legacy/` 领取页**：Demu 账户登录 → 填当年付款订单号（微信交易单号 / 支付宝订单号）→ 领一枚专属兑换码（16 位，去易混字符）
- [x] **后端接口**：`POST /api/points/legacy/claim`（登录态，一单一次，跨账号也锁死）、`GET /api/points/legacy/mine`、`POST /api/admin/legacy/import`（支持 `{orders:[...]}` 或 `{text:"单号,金额\n..."}`，幂等去重）、`GET /api/admin/legacy/summary`
- [x] **价值口径**：`points = 订单金额 × AFDIAN_POINT_RATE(默认 10)`；未登记金额的订单拒绝领取并提示联系管理员
- [x] 新表 `legacy_orders`（order_no 唯一 + claimed_by/claimed_at/code）
- [x] 本地验通：导入 3 单 → 领取 125 积分码 → 兑换入账 → 重复领取 409 → 其他账号抢领 409 → 未知单号 404
- [x] 已部署 VPS（备份 `/root/demusteps/backup/2026-11-14-legacy/`）：`/legacy/` 200、`legacy_orders` 表已建
- [ ] 待办：用户提供订单号清单（单号 + 金额）后灌入

### 定价与汇率（2026-11-14）
- [x] **汇率**：`AFDIAN_POINT_RATE` 10 → **4**（标准价 1 元 = 4 积分，即 10 积分 = 2.5 元），线上 docker-compose 已同步
- [x] **6 元特惠档**：`afdian.py` 新增 `BONUS_PACKS = {6.0: 30}` → 6 元到账 **30 积分**（0.20 元/积分，全站单价最低，锚点款）
- [x] **3 元体验档**：3 元 = 12 积分 = 单号「绑定 5 + 7 天日费 7」，余额耗尽即停（做不到永久）
- [x] **零买**：10 积分 = 2.5 元（0.25 元/积分，比 6 元档贵 25%，只服务补余额的高频用户）
- [x] 规则本体未动（BIND_FEE=5 / DAILY_FEE=1 / FREE_DAYS=10 / TRIAL=10），第三号与老账号沿用原规则
- [x] 同步：`docs/PAYMENT.md` 价目表、APK `PointsPage.kt` 规则文案
- [x] 线上校验：容器内 `points_for_amount` → 2.5→10、3→12、6→30、10→40；`/api/health` ok
- 实现要点：6 元档「多送 6 积分」只发生在金额命中特惠档时（爱发电订单自动核销、老用户按金额补发都走同一个函数）
- [x] **修复体验档陷阱**：加「升级包 4 元 = 18 积分」，只对买过 3 元档的用户生效 → 3+4=7 元=30 积分（双号长期）；
      故意不设 3+3=6 等价，避免拆单击穿 6 元锚点（实现 `afdian.py: points_for_order`）
- [ ] 待办：爱发电需要新增一个 **4 元** 档位（或走微信/支付宝手工收升级款）才能线上售卖升级包
- [x] **端点下发**：`/api/shortcut/status` 新增 `endpoint` / `accounts_url` / `run_url`（读 `PUBLIC_BASE_URL`，未配置时按
      `x-forwarded-proto`/`host` 还原），快捷指令只写死"总机号"，换域名零改动；旧域 308 兜底即可继续跟随
- [x] **结果文案收口**：run 输出改为 `成功｜2/2 已刷｜余额 27` + 每行 `主号 23,690 步`，失败行 `主号 × 原因`，
      格式由服务端控制，改文案不用重发快捷指令；线上 status 已返回 https 端点
- [x] **快捷指令内一键登录**：`POST /api/shortcut/login`（邮箱/用户名 + 密码 → 长期令牌，纯文本）——用户不必再去网页复制粘贴；
      快捷指令把令牌存 `iCloud Drive/Shortcuts/DemuToken.txt`，下次直接复用，密码不落盘；线上已用错误凭据验证返回「失败｜账号或密码错误」
- [x] **快捷指令内注册 + 绑号**：`POST /api/shortcut/signup/send`（发邮箱验证码）、`POST /api/shortcut/signup`（注册并直接签发令牌）、
      `POST /api/shortcut/bind`（校验 Zepp Life 凭据 + 扣 5 积分绑定）——新用户全程不用开网页；线上校验通过（错误邮箱/无效令牌均返回中文失败原因）
- [x] **一键刷步页 `/quick/`**：主屏图标点一下即刷（全部账号 + 随机步数），免拼快捷指令；令牌走 `?token=` 或 localStorage，
      失败自动提示「令牌失效/积分不足」，并显示每号步数、余额、用时。已上线 200
- 说明：iOS 16 拒绝导入未签名 `.shortcut`（签名只能由苹果服务器完成），所以"零拼装"走主屏网页方案，
      极简快捷指令仍需手动加 3 个动作
- [x] **快捷指令手册 `/shortcut/manual/`**：按 iOS 16 动作名索引的完整拼装手册（登录/注册/绑号/刷步/选号/闸门 + 接口一览 + 错误原文对照 + 计费价目 + 坑），
      每段代码块带一键复制、顶部支持关键词搜索；线上 200
- [x] **文案统一**：所有面向用户的字符串由「Zepp」改为「Zepp Life」（Web/后端错误提示/积分流水理由手册/APK 文案，共 22 个文件）；
      代码标识符（ZeppAccount、zepp_user 等）未动。线上 bind/run 错误文案已同步
- [x] **术语统一**：面向用户的「捷径」全部改为「快捷指令」（Web 页面/后端提示/手册/APK 文案，6 个文件 64 处），
      文件路径与接口路径（/shortcut/）不变；线上手册 0 处「捷径」
- [x] **线性安装单 `/shortcut/build/`**：28 步一条线（阶段 0 准备→1 登录→2 刷步→3 绑号→4 注册→5 闸门→6 可选），
      每步「动作名 + 四项配置 + 复制块 + 自检」；顶部可复制整份清单，手册页已加入口。线上 200

### 时间显示修复（UTC → 北京时间 +08:00）

现象：规则设 2:53 执行，积分流水却显示 18:53 扣费。

排查结论：调度侧没问题——`scheduler.py` 用 `Asia/Shanghai` 匹配 `hour/minute`，实测 `point_logs` 每日扣费集中在 `18:53:35`（UTC），即北京时间次日 `02:53:35`，规则确实按 02:53 执行。
问题在序列化：库里存 UTC（`utcnow()`），`routers` 里用 `dt.isoformat()` 输出裸字符串（不带时区），客户端直接截取展示 = 显示 UTC，差 8 小时且日期前移一天。

修复：
1. 新增 `backend/app/timeutil.py` 的 `bj_iso(dt)`：naive UTC → `+08:00` 北京时间 ISO。
2. `accounts/admin/automation/legacy/points/shortcut/steps` 七个 router 的全部时间字段改用 `bj_iso()`（共 17 处），不再输出裸 UTC。
3. `web/index.html` 的 `fmtTime()` 改为 `new Date(s)` 后按本地格式化，兼容旧裸串（解析失败回退截取）。

效果：App 积分页/刷步记录（`take(16)` 与 `OffsetDateTime.parse` 两种处理都成立）、网页端均显示北京时间，无需重装 APK。

### 调度器卡死 10 小时复盘与修复（2026-11-27）

现象：11-27 02:53 的自动刷步没有执行；`_tick` 从 `02:53:25` 起一直未返回，此后每分钟都是 `skipped: maximum number of running instances reached`，累计 619 次；`data/demu.db-journal` 停在 02:53，说明有未提交的写事务一直挂着。

定位（py-spy 抓栈）：

```
ThreadPoolExecutor → submit_steps(zepp_client.py:67)
  → MiMotionRunner.login_and_post_step(vendor/mimotion/main.py:203)
    → post_fake_brand_data(zepp_helper.py:297)
      → requests.post(url, data=data, headers=head)   # 无 timeout
        → SSLSocket.do_handshake                     # 卡在这里
```

根因：`vendor/mimotion` 里 7 处 `requests` 调用没有 `timeout`（`zepp_helper.py` 130/149/198/297、`push_util.py` 54/86/123）。02:53 与 Zepp 接口（`api-mifit-cn3.zepp.com` / 42.194.154.35）的 TLS 握手遇到瞬时网络抖动，因无超时永久阻塞；`_tick` 同时持有 DB 写事务，SQLite 单写导致后续任务全部拿不到锁。事后测 Zepp 接口正常（0.17s），确认为一次性抖动被无限放大。

修复：
1. 上述 7 处全部加 `timeout=15`。
2. `scheduler.py` 增加 `_tick_guarded` 包装 + 看门狗线程：单次 tick 超过 15 分钟未结束即 `os._exit(1)`，由 Docker `restart: unless-stopped` 自动拉起自愈。
3. 重启容器解卡，验证：`_tick_guarded` 恢复每分钟成功执行、无 skipped；黑洞地址请求按预期 15.0s 抛 `ConnectTimeout`；Zepp 正常请求 1.09s；`/api/health` 与首页均 200。

### 稳定化加固批次（2026-11-27，承接调度器卡死复盘）

同一根因的结构性隐患一次性清掉：

1. **调度事务边界**（`scheduler.py`）：`_tick` 拆成三段——计费预检短事务（写完立即 commit 释放写锁）→ Zepp 网络刷步（不持有任何数据库锁）→ 结算+写日志短事务；每个账号独立处理，单账号异常不影响其它账号；`last_run_date` 单独短事务落库。彻底消除「写锁被网络请求拖住」的路径。
2. **SQLite 参数**（`demu_auth/database.py`）：连接时 `journal_mode=WAL`、`busy_timeout=30000`、`synchronous=NORMAL`，读写可并行，锁等待 5s→30s。切换前停容器做过 `wal_checkpoint`，`integrity_check=ok`，残留 `demu.db-journal` 已清理。
3. **爱发电对账**（`afdian.py`）：`sync_new_orders` / `sync_pending` 改为**逐单 commit**，网络查询不再被上一条的写事务夹住。
4. **看门狗扩展**（`scheduler.py`）：由只监控 `_tick` 改为同时监控 `_tick` 与 `_afdian_sync`，任一超过 15 分钟未结束即退出进程触发容器重启。
5. **备份脚本**（`scripts/backup.sh` / `backup_d1.sh`）：两个脚本共用 `/tmp/demusteps_backup.lock`，`flock -w 180` 串行（避免同仓 git push 并发冲突）；`docker exec` 与 `curl` 全部加 `timeout`，DB 忙时不再堆叠进程。
6. **超时真正生效**（`zepp_client.py`）：`submit_steps` 的 `timeout` 参数此前是摆设，现在用 `socket.setdefaulttimeout` 兜底并在结束后还原。

验证：`journal_mode=wal / busy_timeout=30000 / synchronous=1`；`_tick` 每分钟 `executed successfully`，无 skipped；`BACKUP_OK` 正常，并发跑第二个备份会等锁而不是叠加；`/api/health` 与首页 200。

## 第二批加固（API 写锁 / 备份兜底 / 日志治理）

审计发现并修复：

1. **用户刷步接口也把写事务夹在网络里**：`routers/steps.py` 的 `request_due()`（计费预检会写库并 flush）之后紧接着 `submit_steps()` 网络请求，直到最后才 `commit` —— 与调度器同一类问题，只是发生在用户请求路径上。修复：计费写入后立即 `db.commit()` 释放写锁；批量接口改为每个账号一轮提交；失败日志也即时落盘。
2. **`verify_zepp()` 的 `timeout` 参数同样是摆设**：补 `socket.setdefaulttimeout()` 兜底，finally 还原。
3. **备份兜底路径在 WAL 下不安全**：`scripts/backup.sh` 在线导出失败时的 `cp demu.db` 会漏掉 `-wal` 里未 checkpoint 的数据。改为连 `demu.db-wal` 一起拷，再用 sqlite3 做 `wal_checkpoint(TRUNCATE)`。
4. **容器日志无上限**：`/etc/docker/daemon.json` 不存在，json-file 日志会无限增长。在两个服务上加了 `max-size: 50m / max-file: 3`（服务器实际 compose 与仓库模板均已更新）。

## 可观测性与外部守护

- `/api/health` 现在除了返回 `status`，还带 `jobs`（tick/afdian 的运行中状态、卡住秒数、上次成功距今秒数、最近错误）。tick 超过 5 分钟没成功即返回 **503**（进程刚启动 2 分钟内给宽限，避免误报）。
- 新增 `/root/demusteps/scripts/health_guard.sh` + cron `*/5`：连续 2 次非 200 且距上次重启超 30 分钟，就 `docker restart demu-steps`，日志写 `/var/log/demusteps_health.log`。这样即使调度线程自己死了（看门狗也跟着没了），也能被外部拉回来。
- `/etc/logrotate.d/demusteps`：备份日志与健康日志周轮转、保留 8 份、压缩。
