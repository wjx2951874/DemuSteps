# DemuSteps release R8 / ProGuard keep rules
# 开启 isMinifyEnabled=true 后生效；原则：只 keep 反射/清单必需，其余交给 R8 压缩混淆。

# —— Android 组件（清单引用，保险 keep）——
-keep class com.handemu.step.MainActivity { *; }

# —— API 数据模型（kotlinx.serialization 反射反序列化必需，全 keep 最稳）——
-keepattributes *Annotation*, InnerClasses, Signature
-keep class com.handemu.step.api.** { *; }
-keep,includedescriptorclasses class com.handemu.step.api.**$$serializer { *; }

# —— kotlinx.serialization 通用（防误删 descriptor）——
-dontwarn kotlinx.serialization.**

# —— Compose / Miuix / okhttp：库自带 consumer rules，无需额外 keep ——
# 若真机出现 R8 相关闪退（NoSuchMethodError / ClassNotFound），按堆栈在下面补 keep，
# 优先 keep 具体报错类而非整库。
