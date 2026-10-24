# vendor 说明

## mimotion（已入库）
- 来源：https://github.com/TonyJiangWJ/mimotion（depth 1 clone，commit 0272f3954bc0dea6577bdd0f48d8b94d6ba83cb4，2026-10-23）
- 协议：GPL-3.0（LICENSE 已随源码保留）
- 用途：Zepp Life（原小米运动）官方协议刷步核心，作为后端 vendor 复用，不重写协议

## Miuix（未入库，仅参考）
- 来源：https://github.com/Yukonga/Miuix（v0.9.2，Apache-2.0）
- 依赖方式：Gradle 坐标 `top.yukonga.miuix.kmp:miuix-{ui,blur,preference,squircle}-android:0.9.2`
- 本地 vendor 副本仅用于查 API 签名/官方示例，不入库
- API 文档：https://compose-miuix-ui.github.io/miuix/zh_CN/
