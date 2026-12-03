package io.github.winddrift.fuckpangguai.ui.components

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 弹层内容的底部留白，取导航栏 insets 与保底间距的较大值。
 * 键盘关闭时避开手势导航区；键盘打开后导航栏 insets 不再提供底部留白，由保底间距维持内容与键盘的距离。
 * 宿主弹层已应用并消费 ime insets，内容侧不要再叠加 imePadding。
 */
@Composable
fun Modifier.sheetBottomGap(): Modifier {
    val navigationBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    return padding(bottom = maxOf(navigationBarBottom, 16.dp))
}