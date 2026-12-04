package io.github.winddrift.fuckpangguai.ui.navigation

import androidx.compose.ui.graphics.vector.ImageVector
import io.github.winddrift.fuckpangguai.account.AuthTarget
import io.github.winddrift.fuckpangguai.device.ResolvedDevice
import io.github.winddrift.fuckpangguai.ui.components.AppIcons

enum class MainTab(val label: String) {
    Scan("扫码"),
    History("历史"),
    Points("积分"),
    Settings("设置"),
}

val MainTab.icon: ImageVector
    get() = when (this) {
        MainTab.Scan -> AppIcons.Scan
        MainTab.History -> AppIcons.Recent
        MainTab.Points -> AppIcons.Promotions
        MainTab.Settings -> AppIcons.Settings
    }

sealed interface SecondaryPage {
    data class Confirm(val device: ResolvedDevice) : SecondaryPage
    data object About : SecondaryPage
    data object NfcTags : SecondaryPage
    data object RootEnhancements : SecondaryPage
    data class Debug(val backToAbout: Boolean = false) : SecondaryPage
    data class AccountAccess(val target: AuthTarget) : SecondaryPage
    data class Tickets(val shopId: String = "", val shopName: String = "") : SecondaryPage
    data class TicketRecharge(val shopId: String, val shopName: String) : SecondaryPage
}
