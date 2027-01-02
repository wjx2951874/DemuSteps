package com.handemu.step.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Contacts

/**
 * 统一头像控件：有自定义头像就画图，没有就用默认人形图标。
 * editable = true 时点击可换图，选好后通过 onPicked 把 data URL 交给调用方（调用方负责上传到 Demu 账户）。
 */
@Composable
fun DemuAvatar(
    size: Dp,
    modifier: Modifier = Modifier,
    editable: Boolean = false,
    onPicked: ((String) -> Unit)? = null,
    /** 外部点击回调：传入后点击只触发它（由调用方弹菜单），不再直接打开相册 */
    onClick: (() -> Unit)? = null,
) {
    // version 自增后这里重新取图（换头像立刻生效，不用退出重进）
    val bmp = remember(AvatarRevision.version) { AvatarStore.bitmap() }

    val clickModifier = when {
        onClick != null -> Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
        ) { onClick() }
        editable -> Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
        ) {
            PlatformHooks.pickImage { dataUrl ->
                if (dataUrl != null) {
                    if (AvatarStore.save(dataUrl)) {
                        onPicked?.invoke(dataUrl)
                    } else {
                        PlatformHooks.toast("图片太大，请换一张小一点的")
                    }
                }
            }
        }
        else -> Modifier
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(MiuixTheme.colorScheme.primary)
            .then(clickModifier),
        contentAlignment = Alignment.Center,
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = "头像",
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(size).clip(CircleShape),
            )
        } else {
            Icon(
                imageVector = rememberMiuixIcon(MiuixIcons.Symbol.Contacts),
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(size * 0.55f),
            )
        }
    }
}
