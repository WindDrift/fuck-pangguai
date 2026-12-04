package io.github.winddrift.fuckpangguai.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.icon.symbol.Filter
import top.yukonga.miuix.kmp.icon.symbol.Hide
import top.yukonga.miuix.kmp.icon.symbol.Import
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.Link
import top.yukonga.miuix.kmp.icon.symbol.Lock
import top.yukonga.miuix.kmp.icon.symbol.Photos
import top.yukonga.miuix.kmp.icon.symbol.Promotions
import top.yukonga.miuix.kmp.icon.symbol.Recent
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Replace
import top.yukonga.miuix.kmp.icon.symbol.Report
import top.yukonga.miuix.kmp.icon.symbol.Scan
import top.yukonga.miuix.kmp.icon.symbol.SearchDevice
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.icon.symbol.Show
import top.yukonga.miuix.kmp.icon.symbol.Theme
import top.yukonga.miuix.kmp.icon.symbol.Tune
import top.yukonga.miuix.kmp.icon.symbol.Update
import top.yukonga.miuix.kmp.symbol.toImageVector

/** Miuix 图标集没有手电筒，这里保持同一套 24dp 线性视觉。 */
val TorchIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "Torch",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(10f, 22f)
            lineTo(14f, 22f)
            lineTo(14f, 9f)
            lineTo(16f, 6f)
            lineTo(16f, 3f)
            lineTo(8f, 3f)
            lineTo(8f, 6f)
            lineTo(10f, 9f)
            close()
        }
    }.build()
}

object AppIcons {
    val Back: ImageVector by lazy { MiuixIcons.Symbol.Back.toImageVector() }
    val ChevronForward: ImageVector by lazy { MiuixIcons.Symbol.ChevronForward.toImageVector() }
    val Close: ImageVector by lazy { MiuixIcons.Symbol.Close1.toImageVector() }
    val Copy: ImageVector by lazy { MiuixIcons.Symbol.Copy.toImageVector() }
    val Delete: ImageVector by lazy { MiuixIcons.Symbol.Delete.toImageVector() }
    val Download: ImageVector by lazy { MiuixIcons.Symbol.Download.toImageVector() }
    val Edit: ImageVector by lazy { MiuixIcons.Symbol.Edit.toImageVector() }
    val Filter: ImageVector by lazy { MiuixIcons.Symbol.Filter.toImageVector() }
    val Hide: ImageVector by lazy { MiuixIcons.Symbol.Hide.toImageVector() }
    val Import: ImageVector by lazy { MiuixIcons.Symbol.Import.toImageVector() }
    val Info: ImageVector by lazy { MiuixIcons.Symbol.Info.toImageVector() }
    val Link: ImageVector by lazy { MiuixIcons.Symbol.Link.toImageVector() }
    val Lock: ImageVector by lazy { MiuixIcons.Symbol.Lock.toImageVector() }
    val Photos: ImageVector by lazy { MiuixIcons.Symbol.Photos.toImageVector() }
    val Promotions: ImageVector by lazy { MiuixIcons.Symbol.Promotions.toImageVector() }
    val Recent: ImageVector by lazy { MiuixIcons.Symbol.Recent.toImageVector() }
    val Refresh: ImageVector by lazy { MiuixIcons.Symbol.Refresh.toImageVector() }
    val Replace: ImageVector by lazy { MiuixIcons.Symbol.Replace.toImageVector() }
    val Report: ImageVector by lazy { MiuixIcons.Symbol.Report.toImageVector() }
    val Scan: ImageVector by lazy { MiuixIcons.Symbol.Scan.toImageVector() }
    val SearchDevice: ImageVector by lazy { MiuixIcons.Symbol.SearchDevice.toImageVector() }
    val Settings: ImageVector by lazy { MiuixIcons.Symbol.Settings.toImageVector() }
    val Show: ImageVector by lazy { MiuixIcons.Symbol.Show.toImageVector() }
    val Theme: ImageVector by lazy { MiuixIcons.Symbol.Theme.toImageVector() }
    val Tune: ImageVector by lazy { MiuixIcons.Symbol.Tune.toImageVector() }
    val Update: ImageVector by lazy { MiuixIcons.Symbol.Update.toImageVector() }
}