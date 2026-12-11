plugins {
    kotlin("multiplatform")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
    kotlin("plugin.serialization")
}

kotlin {
    wasmJs {
        outputModuleName.set("demu")
        browser {
            commonWebpackConfig {
                outputFileName = "demu.js"
            }
        }
        binaries.executable()
    }

    sourceSets {
        val wasmJsMain = getByName("wasmJsMain") {
            // 直接复用 APK 的业务界面源码：同一份 StepTab / SettingsTab / 弹窗 / 积分页
            kotlin.srcDir(project.file("../../android/app/src/main/java"))
            kotlin.exclude(
                // Android 专有：Activity、前台服务、崩溃落盘、SharedPreferences、OkHttp
                "**/MainActivity.kt",
                "**/StepMonitorService.kt",
                "**/data/CrashLog.kt",
                "**/data/PrefsKv.kt",
                "**/api/OkHttpEngine.kt",
                // 液态玻璃底栏依赖 AGSL RuntimeShader（浏览器无法实现）
                "**/ui/hyperbar/**",
                // 外壳由网页端自己实现（底栏不同）
                "**/ui/MainScreen.kt",
                // 记录二级页依赖 java.time（仅 APK 用，入口在 MainScreen 内）
                "**/ui/StepsRecordScreen.kt",
                // 协议弹窗的 WebView 实现：浏览器端改用 LegalDocDialogWeb.kt 新标签打开
                "**/account/ui/LegalWebDialogAndroid.kt",
                // 平台差异层：Android 实现在此挡掉，改用 wasmJsMain 的 PlatformWeb.kt
                "**/platform/Platform.kt",
            )
            dependencies {
                implementation("org.jetbrains.compose.runtime:runtime:1.12.0")
                implementation("org.jetbrains.compose.foundation:foundation:1.12.0")
                implementation("org.jetbrains.compose.ui:ui:1.12.0")

                // Miuix 0.9.4 Web(Wasm) 产物，与 APK 端同一套组件
                // Miuix
                implementation("top.yukonga.miuix.kmp:miuix-ui-wasm-js:0.9.4")
                implementation("top.yukonga.miuix.kmp:miuix-nav-wasm-js:0.9.4")
                implementation("top.yukonga.miuix.kmp:miuix-icons-wasm-js:0.9.4")
                implementation("top.yukonga.miuix.kmp:miuix-squircle-wasm-js:0.9.4")
                implementation("top.yukonga.miuix.kmp:miuix-blur-wasm-js:0.9.4")
                implementation("top.yukonga.miuix.kmp:miuix-preference-wasm-js:0.9.4")

                implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
                implementation("org.jetbrains.kotlinx:kotlinx-datetime:0.6.2")
                implementation("io.ktor:ktor-client-core:3.3.0")
                implementation("io.ktor:ktor-client-js:3.3.0")
            }
        }
    }
}
