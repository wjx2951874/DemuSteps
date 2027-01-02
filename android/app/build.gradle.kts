plugins {
    id("com.android.application")
    // AGP 9.0 起内置 Kotlin 支持，org.jetbrains.kotlin.android 已废弃且会报错，不能加。
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.handemu.step"
    // compileSdk 必须 >= 37：Miuix 0.9.4 的 AAR 声明 minCompileSdk=37（其字节码为 Java 21）。
    // 低于 37 会被 AAR 元数据检查拦截；此前用 disable CheckAarMetadataTask 绕过，是错误做法。
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    // 低内存机器上 Compose lint vital 分析会卡在 minify 之后、打包之前；release 出包跳过 lint 校验，
    // 静态问题由编译与人工 review 兜底（abortOnError=false 也不阻断）。
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    defaultConfig {
        applicationId = "com.handemu.step"
        minSdk = 33
        targetSdk = 35
        // 10 = 大标题改 Miuix TopAppBar(largeTitle) + 分组小字改 HyperFlow GroupTitle
        // 11 = 0.6.7-beta：本地缓存 + 刷步进度框 + 遮罩 0.2 + 网络错误根治 + 版本号正式对外可辨
        // 14 = 0.6.10-beta：登录页法律文本改为统一远程页，内容更新不再依赖发版
        // 15 = 0.6.11-beta：修复 Miuix Text 不触发 LinkAnnotation，协议链接改 ClickableText
        // 16 = 0.6.12-beta：ClickableText 偏移命中仍失效，改为独立 Text + Modifier.clickable
        // 17 = 0.6.13-beta：改用 TextButton 真实按钮 + 系统 Dialog，点击有 Toast 反馈
        // 18 = 0.6.14-beta：协议链接透明底蓝字，WebView 加载无导航栏的嵌入式法律页
        // 19 = 0.6.15-beta：法律弹窗改回 Miuix HyperDialog，WebView 跟随 Miuix 主题配色
        // 20 = 0.6.16-beta：登录页处于独立 Dialog 层级，OverlayDialog 挂不上宿主；改系统独立窗口 + Miuix 卡片
        // 21 = 0.6.17-beta：法律弹窗改为 Miuix 底部贴边样式，修正账户协议登录方式残留
        // 22 = 0.6.18-beta：登录协议行统一 Miuix 主题 body2 字号，去掉自绘字号/行高与胶囊覆盖
        // 23 = 0.6.19-beta：设置页新增使用教程二级页（Zepp 绑定 · 刷步 · 定时 · 快捷指令）
        // 24 = 0.6.20-beta：教程页横向留白 16→20dp，缓解长文贴边
        // 25 = 0.6.21-beta：教程页横向留白 20→24dp，进一步放宽左右边距
        // 26 = 0.6.22-beta：教程第一节插入 Zepp 登录/注册两张裁剪截图与图注
        // 27 = 0.6.23-beta：教程按新大纲重排并润色文案
        // 28 = 0.6.24-beta：教程定稿，第二节拆分注册/绑号小节，同步网页/App/文档
        // 29 = 0.6.25-beta：接入 demu-account-ui 共享账户套件（三步注册/用户名检测/密码双输/协议续接）
        // 30 = 0.6.26-beta：套件对齐主线新版骨架（TopAppBar 大标题 + TabRow 分段切换 + 分组卡片直铺）
        // 31 = 0.6.27-beta：登录屏大标题恢复、协议链接上蓝并压两行、Tab 配色对齐积分页、加载用 Miuix 原生 spinner
        // 32 = 0.6.28-beta：加载态改页面中部原生 spinner +「加载中…」，去掉全屏压暗遮罩，圈色跟随主题
        // 33 = 0.6.29-beta：删副标题/创建账户标题、协议两行、检测图标左移、邮箱格式正确发送验证码变蓝、邮箱已注册引导登录
        // 34 = 0.6.30-beta：协议正文弹窗改只读（不再点一份即勾总框，综合确认弹窗保留）；发码阶段识别已注册邮箱并给直接登录入口、拦截新注册；检测图标再内移不挡边
        // 35 = 0.6.31-beta：修复发码后加载态不取消（加载不再包住倒计时）；加载指示器上移到内容区上中部
        // 36 = 0.6.32-beta：协议行改 FlowRow 流式自动折行，不再强制两行，链接按整体排列、保留全称
        // 37 = 0.6.33-beta：协议正文弹窗底部加蓝色「我知道了」关闭按钮，不再底部留白
        // 38 = 0.6.34-beta：协议行字号回到 miuix 原生 body2(14sp)；综合确认弹窗协议名改蓝字可点直达
        // 39 = 0.6.35-beta：去掉悬浮加载圈改主按钮内联转圈；表单错误提示由内联红字改为 miuix 原生弹窗
        // 40 = 0.6.36-beta：弹窗改垂直水平居中，参数对齐官方 DialogDefaults（外距12/内距24/圆角32/宽420/标题title4/正文body1）；协议 WebView 字号放大
        // 41 = 0.6.37-beta：面板回滚官方底部贴边形态；弹窗内标题/正文/提示文案改为居中，综合确认整段居中排列
        // 42 = 0.6.38-beta：确认弹窗正文改 AnnotatedString 自然折行；头像弹窗按钮颜色归位；用户名不可用/格式错误改输入框下内联提示，不再弹窗打断
        // 43 = 0.6.39-beta：登录页协议行同样改单文本 AnnotatedString 自然折行，去掉 FlowRow 片段拆分
        // 44 = 0.6.40-beta：用户名格式不符本地即判红叉+内联提示；发送验证码按钮要求用户名已通过检测才置蓝
        // 47 = 0.6.43-beta：订单超时单标「已超时」不可操作；未超时支付宝单可重新付款；管理后台二级页系统返回先回列表不退出
        // 48 = 0.6.44-beta：未登录隐藏右上角记录入口，登录后才显示；账户标题去掉账号数量括号
        // 49 = 0.6.45-beta：管理后台按钮分层（危险操作红色）、原生 Checkbox、入口卡与角色标签统一、清理死代码
        // 52 = 0.6.48-beta：设置页合并版本号与检测更新；交流群弹窗群号旁加「打开」一键跳转 QQ；移除崩溃日志入口
        // 53 = 0.6.49-beta：群「打开」改用后端返回的 HTTP 群链接，不再走 mqqapi scheme 闪退
        // 54 = 0.6.50-beta：修复外链打不开：resolveActivity 校验、无应用兜底复制链接、Manifest 补浏览器可见性
        // 55 = 0.6.51-beta：群弹窗按钮分层（打开主色/复制中性），复制按钮补「已复制」toast 反馈
        // 56 = 0.6.52-beta：积分规则页卡片化重做（获取积分·账号计费·超额阶梯分块），规则文案补爱发电下单与 1 元=3 积分零买
        // 57 = 0.6.53-beta：批量刷步头像首字 + 固定/随机步数；后台次要按钮不透明；头像清除按钮白字；教程/记录二级页返回拦截；规则弹窗限高半屏、次要计费折叠
        // 58 = 0.6.54-beta：机器人代刷记录标 robot；记录来源筛选补机器人
        // 59 = 0.6.55-beta：包名统一 com.handemu.step；记录来源胶囊补齐机器人（快捷前）
        // 60 = 0.6.56-beta：应用内下载更新：安装/通知权限校验，通知栏进度，完成自动拉起安装、可点通知安装
        // 100 = 1.0.0：首个正式版，结束 beta 阶段
        // 101 = 1.0.1：令牌滑动续期（/me 回发新令牌就地落地），401 沿用本地退登
        versionCode = 103
        versionName = "1.1.0"
    }

    signingConfigs {
        create("release") {
            storeFile = file(System.getenv("DEMU_KEYSTORE_FILE") ?: "../demu-release.jks")
            storePassword = System.getenv("DEMU_KEYSTORE_PASSWORD").orEmpty()
            keyAlias = System.getenv("DEMU_KEYSTORE_ALIAS") ?: "demu"
            keyPassword = System.getenv("DEMU_KEYSTORE_PASSWORD").orEmpty()
        }
    }

    buildTypes {
        release {
            // 本地内存紧张的机器可用 DEMU_NO_MINIFY=1 跳过 R8（仅用于快速出包验证 UI）
            isMinifyEnabled = System.getenv("DEMU_NO_MINIFY") != "1"
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        // Java 21：Miuix 0.9.4 的字节码是 major version 65（Java 21），
        // 且其 when/is 分支编译成 SwitchBootstraps.typeSwitch；必须 JDK 21 + AGP 9 才能正确脱糖。
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}

dependencies {
    // 共享账户套件（登录 / 注册 / 协议 / 资料 / 卡片）：JitPack 发布的 demu-account-ui
    implementation("com.github.wjx2951874:demu-account-ui:v1.0.3")

    implementation(platform("androidx.compose:compose-bom:2025.06.01"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material:material-icons-core")
    // 圆环状态图标（CheckCircleOutline / ErrorOutline 等，HyperFlow 同款）
    implementation("androidx.compose.material:material-icons-extended")

    // Miuix - HyperOS 设计规范组件库（0.9.4 与 HyperFlow beta 对齐，含 LiquidNavBar 所需 blur 组件）
    implementation("top.yukonga.miuix.kmp:miuix-ui-android:0.9.5-rc08")
    implementation("top.yukonga.miuix.kmp:miuix-blur-android:0.9.5-rc08")
    implementation("top.yukonga.miuix.kmp:miuix-preference-android:0.9.5-rc08")
    implementation("top.yukonga.miuix.kmp:miuix-icons-symbol-android:0.9.5-rc08")
    implementation("top.yukonga.miuix.kmp:miuix-material-android:0.9.5-rc08")
    implementation("top.yukonga.miuix.kmp:miuix-glass-android:0.9.5-rc08")

    // ===== 弹窗兜底返回分发器（HyperFlow beta31 同款，消除"点弹窗就崩"）=====
    // Miuix 弹窗/菜单被提升到根 Scaffold 的独立 composition 后读不到
    // LocalNavigationEventDispatcherOwner → NavigationBackHandler 抛 IllegalStateException 闪退。
    // 缺这两个依赖会直接编译不过（Miuix 0.9.4 内部引用 androidx.navigationevent）。
    implementation("androidx.navigationevent:navigationevent:1.1.2")
    implementation("androidx.navigationevent:navigationevent-compose:1.1.2")

    // 网络与序列化
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}
