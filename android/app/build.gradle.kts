plugins {
    id("com.android.application")
    // AGP 9.0 起内置 Kotlin 支持，org.jetbrains.kotlin.android 已废弃且会报错，不能加。
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.demu.steps"
    // compileSdk 必须 >= 37：Miuix 0.9.4 的 AAR 声明 minCompileSdk=37（其字节码为 Java 21）。
    // 低于 37 会被 AAR 元数据检查拦截；此前用 disable CheckAarMetadataTask 绕过，是错误做法。
    compileSdk = 37

    defaultConfig {
        applicationId = "com.demu.steps"
        minSdk = 33
        targetSdk = 35
        // 10 = 大标题改 Miuix TopAppBar(largeTitle) + 分组小字改 HyperFlow GroupTitle
        // 11 = 0.6.7-beta：本地缓存 + 刷步进度框 + 遮罩 0.2 + 网络错误根治 + 版本号正式对外可辨
        versionCode = 14
        versionName = "0.6.9-beta"
        // 极光推送：AppKey 走 gradle.properties / -PJPUSH_APPKEY，缺省留空则不初始化（不会崩）
        manifestPlaceholders["JPUSH_APPKEY"] = (project.findProperty("JPUSH_APPKEY") as String?) ?: ""
        manifestPlaceholders["JPUSH_CHANNEL"] = "developer-default"
        buildConfigField("String", "JPUSH_APPKEY", "\"${(project.findProperty("JPUSH_APPKEY") as String?) ?: ""}\"")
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
    implementation("top.yukonga.miuix.kmp:miuix-ui-android:0.9.4")
    implementation("top.yukonga.miuix.kmp:miuix-blur-android:0.9.4")
    implementation("top.yukonga.miuix.kmp:miuix-preference-android:0.9.4")
    implementation("top.yukonga.miuix.kmp:miuix-icons-android:0.9.4")

    // 极光推送（自动化执行结果通知；清后台靠厂商通道兜底）
    implementation(files("libs/jpush-6.3.1.aar"))
    implementation(files("libs/jcore-5.6.0.aar"))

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
