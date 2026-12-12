package com.handemu.step.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import com.handemu.step.data.Store

/**
 * 用户自定义头像（属于 Demu 账户）。
 * 存两处：本地文件 / localStorage（退出应用、重进页面都能秒显）+ 账户接口（换设备、网页端一致）。
 */
object AvatarRevision {
    /** 头像变更计数：变更后自增，界面用它做 remember key 触发刷新 */
    var version by mutableIntStateOf(0)
}

object AvatarStore {
    /** 当前头像 data URL：本地持久化优先，其次账户缓存 */
    fun current(): String? = PlatformHooks.loadAvatar()?.takeIf { it.isNotBlank() } ?: Store.avatar

    /** 解码当前头像；没有或损坏时返回 null（界面回退默认图标） */
    fun bitmap(): ImageBitmap? {
        val url = current() ?: return null
        return runCatching { PlatformHooks.decodeImage(url) }.getOrNull()
    }

    /**
     * 保存头像：先落本地（保证退出后仍在），再写 Kv 缓存，最后触发重组。
     * 上限 200KB，与账户接口一致。
     */
    fun save(dataUrl: String): Boolean {
        if (!dataUrl.startsWith("data:image/") || dataUrl.length > 200 * 1024) return false
        PlatformHooks.saveAvatar(dataUrl)
        Store.avatar = dataUrl
        AvatarRevision.version++
        return true
    }

    fun clear() {
        Store.avatar = null
        PlatformHooks.saveAvatar("")
        AvatarRevision.version++
    }
}
