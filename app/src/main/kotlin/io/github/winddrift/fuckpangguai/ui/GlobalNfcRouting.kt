package io.github.winddrift.fuckpangguai.ui

import io.github.winddrift.fuckpangguai.ui.navigation.MainTab
import io.github.winddrift.fuckpangguai.ui.navigation.SecondaryPage

internal data class NfcJumpSource(
    val tab: MainTab,
    val secondary: SecondaryPage?,
)

internal enum class GlobalNfcIgnoreReason {
    SessionActive,
    ConfirmOpen,
    AccountAccess,
    TicketLeavePending,
}

internal fun globalNfcIgnoreReason(
    sessionActive: Boolean,
    secondary: SecondaryPage?,
    ticketRequiresLeave: Boolean,
): GlobalNfcIgnoreReason? = when {
    sessionActive -> GlobalNfcIgnoreReason.SessionActive
    secondary is SecondaryPage.Confirm -> GlobalNfcIgnoreReason.ConfirmOpen
    secondary is SecondaryPage.AccountAccess -> GlobalNfcIgnoreReason.AccountAccess
    secondary is SecondaryPage.TicketRecharge && ticketRequiresLeave ->
        GlobalNfcIgnoreReason.TicketLeavePending
    else -> null
}
