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

                implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
                implementation("io.ktor:ktor-client-core:3.3.0")
                implementation("io.ktor:ktor-client-js:3.3.0")
            }
        }
    }
}
