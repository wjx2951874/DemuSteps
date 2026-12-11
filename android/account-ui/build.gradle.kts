plugins {
    id("com.android.library")
    // AGP 9.0 起内置 Kotlin 支持，不能再加 org.jetbrains.kotlin.android。
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.demu.account.ui"
    // compileSdk 必须 >= 37：Miuix 0.9.4 的 AAR 声明 minCompileSdk=37（其字节码为 Java 21）。
    compileSdk = 37

    defaultConfig {
        minSdk = 33
    }

    compileOptions {
        // Java 21：Miuix 0.9.4 字节码 major version 65。
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.06.01"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")

    // Miuix - HyperOS 设计规范组件库（0.9.4）
    implementation("top.yukonga.miuix.kmp:miuix-ui-android:0.9.4")
    implementation("top.yukonga.miuix.kmp:miuix-icons-android:0.9.4")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Miuix 弹窗/菜单内部引用 androidx.navigationevent，缺了编译不过。
    implementation("androidx.navigationevent:navigationevent:1.1.2")
    implementation("androidx.navigationevent:navigationevent-compose:1.1.2")
}
