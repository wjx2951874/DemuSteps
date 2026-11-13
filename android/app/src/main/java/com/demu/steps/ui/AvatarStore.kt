package com.demu.steps.ui

import androidx.compose.ui.graphics.ImageBitmap
import com.demu.steps.data.Store


/**
 * 用户自定义头像的编解码。
 * 存的是 Base64（JPEG/PNG 原始字节），APK 与网页共用同一份实现：
 * 选图 → 平台钩子回传字节 → Base64 存 Kv → 渲染时解码成 ImageBitmap。
 */
object AvatarStore {
    /** 校验并保存 data URL（与 Demu 账户里存的一致；上限 200KB 与账户接口对齐） */
    fun save(dataUrl: String): Boolean {
        val ok = dataUrl.startsWith("data:image/") && dataUrl.length <= 200 * 1024
        if (!ok) return false
        Store.avatar = dataUrl
        return true
    }

    /** 解码当前头像；没有或损坏时返回 null（界面回退成默认图标） */
    fun bitmap(): ImageBitmap? {
        val raw = Store.avatar ?: return null
        return runCatching { PlatformHooks.decodeImage(raw) }.getOrNull()
    }

    fun clear() {
        Store.avatar = null
    }
}
