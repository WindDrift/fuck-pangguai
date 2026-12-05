package io.github.winddrift.fuckpangguai.ui.components

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.winddrift.fuckpangguai.ui.theme.UiStyle
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported

@Composable
fun AppTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    scrollBehavior: ScrollBehavior? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    if (LocalUiStyle.current == UiStyle.HyperOS4) {
        val backdrop = LocalBackdrop.current
        val blurActive = backdrop != null && isRuntimeShaderSupported()
        val contentScrolled by remember(scrollBehavior) {
            derivedStateOf {
                scrollBehavior?.state?.let { it.contentOffset < -1f || it.overscrollOffset < -1f } ?: false
            }
        }
        // 无滚动源的页面静止时不画渐变带，避免遮罩压住首行内容；滚动/过冲时才浮现。
        val backgroundAlpha: () -> Float = if (!blurActive || scrollBehavior != null || contentScrolled) {
            { 1f }
        } else {
            { 0f }
        }
        GlassTopAppBar(
            title = title,
            isContentScrolled = contentScrolled,
            scrollBehavior = scrollBehavior,
            progressiveBlur = blurActive,
            backdrop = backdrop,
            backgroundAlpha = backgroundAlpha,
            navigationIcon = {
                if (onBack != null) {
                    GlassIconButton(onClick = onBack) {
                        Icon(
                            imageVector = AppIcons.Back,
                            contentDescription = "返回",
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            },
            actions = actions,
        )
    } else {
        TopAppBar(
            title = title,
            scrollBehavior = scrollBehavior,
            navigationIcon = {
                if (onBack != null) {
                    IconButton(
                        onClick = onBack,
                        backgroundColor = Color.Transparent,
                    ) {
                        Icon(
                            imageVector = AppIcons.Back,
                            contentDescription = "返回",
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            },
            actions = actions,
        )
    }
}
