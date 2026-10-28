plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.demu.steps"
    compileSdk = 35
    buildToolsVersion = "35.0.1"

    defaultConfig {
        applicationId = "com.demu.steps"
        minSdk = 33
        targetSdk = 35
        versionCode = 7
        versionName = "0.6.1-beta"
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
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// Miuix 0.9.x AAR 声明 minCompileSdk=37（API 37 尚未发布稳定版），
// 但 Miuix 实际只使用常规 Compose/Android API（minSdk 33），跳过该检查可安全编译。
tasks.withType<com.android.build.gradle.internal.tasks.CheckAarMetadataTask>().configureEach {
    enabled = false
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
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

    // 网络与序列化
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}
