plugins {
    // ===== 工具链版本与 HyperFlow beta66 对齐（HANDOFF §8.9）=====
    // AGP 必须 >= 9.1.0：Miuix 0.9.4 传递依赖 androidx.compose.*:1.12.0，
    // 该版本 POM 声明 requires AGP 9.1.0+，AGP 8.x 会在配置期直接失败。
    // 同时 AGP 9.x 内置 D8/R8 8.10+，会把 Java 21 的 SwitchBootstraps.typeSwitch 脱糖；
    // AGP 8.5.2 的旧 D8 不脱糖 → Miuix 的 typeSwitch invokedynamic 原样进 dex，
    // 真机 ART bootstrap 失败，任何触摸都抛 BootstrapMethodError（点加号/登录/切换全崩）。
    id("com.android.application") version "9.4.1" apply false
    id("com.android.library") version "9.4.1" apply false
    id("org.jetbrains.kotlin.android") version "2.4.20" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.20" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.4.20" apply false
}
