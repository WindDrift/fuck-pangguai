package io.github.winddrift.fuckpangguai.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import io.github.winddrift.fuckpangguai.ui.theme.UiStyle
import top.yukonga.miuix.kmp.blur.Backdrop

val LocalUiStyle = staticCompositionLocalOf { UiStyle.HyperOS3 }
val LocalBackdrop = staticCompositionLocalOf<Backdrop?> { null }

// 弹层家族在打开时锁定，风格切换待下次打开生效，避免出场动画中途换族。
@Composable
fun rememberGlassPopup(show: Boolean): Boolean {
    val glass = LocalUiStyle.current == UiStyle.HyperOS4
    return remember(show) { glass }
}