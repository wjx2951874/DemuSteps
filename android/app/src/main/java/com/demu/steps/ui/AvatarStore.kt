package com.demu.steps.ui

import androidx.compose.ui.graphics.ImageBitmap
import com.demu.steps.data.Store
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * 用户自定义头像的编解码。
 * 存的是 Base64（JPEG/PNG 原始字节），APK 与网页共用同一份实现：
 * 选图 → 平台钩子回传字节 → Base64 存 Kv → 渲染时解码成 ImageBitmap。
 */
@OptIn(ExperimentalEncodingApi::class)
object AvatarStore {
    /** 把选中的图片字节存进本地（限制 2MB 内，避免 Kv 撑爆） */
    fun save(bytes: ByteArray): Boolean {
        if (bytes.isEmpty() || bytes.size > 2 * 1024 * 1024) return false
        Store.avatar = Base64.encode(bytes)
        return true
    }

    /** 解码当前头像；没有或损坏时返回 null（界面回退成默认图标） */
    @OptIn(ExperimentalEncodingApi::class)
    fun bitmap(): ImageBitmap? {
        val raw = Store.avatar ?: return null
        return runCatching {
            PlatformHooks.decodeImage(Base64.decode(raw))
        }.getOrNull()
    }

    fun clear() {
        Store.avatar = null
    }
}
