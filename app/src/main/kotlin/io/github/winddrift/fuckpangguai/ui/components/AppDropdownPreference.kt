package io.github.winddrift.fuckpangguai.ui.components

import androidx.compose.runtime.Composable
import io.github.winddrift.fuckpangguai.ui.theme.UiStyle
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference

@Composable
fun AppDropdownPreference(
    items: List<String>,
    selectedIndex: Int,
    title: String,
    summary: String? = null,
    startAction: (@Composable () -> Unit)? = null,
    onSelectedIndexChange: (Int) -> Unit,
) {
    if (LocalUiStyle.current == UiStyle.HyperOS4) {
        GlassDropdownPreference(
            items = items,
            selectedIndex = selectedIndex,
            title = title,
            summary = summary,
            startAction = startAction,
            backdrop = LocalBackdrop.current,
            onSelectedIndexChange = onSelectedIndexChange,
        )
    } else {
        OverlayDropdownPreference(
            items = items,
            selectedIndex = selectedIndex,
            title = title,
            summary = summary,
            startAction = startAction,
            onSelectedIndexChange = onSelectedIndexChange,
        )
    }
}