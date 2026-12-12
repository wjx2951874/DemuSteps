package com.handemu.step.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue

/**
 * 全局滚动 tick：页面滚动时 +1，内容容器 graphicsLayer 读它建立依赖
 * → 滚动即重绘 → glassBackdrop 每帧重录（液态玻璃滚动不黑块，HyperFlow 同款机制）。
 * 网页端同样使用（驱动 Web 侧重绘）。
 */
object ScrollTick {
    var value by mutableLongStateOf(0L)
}
