package io.github.winddrift.fuckpangguai.ui

import io.github.winddrift.fuckpangguai.account.AuthTarget
import io.github.winddrift.fuckpangguai.device.ResolvedDevice
import io.github.winddrift.fuckpangguai.net.dto.GoodsDetail
import io.github.winddrift.fuckpangguai.net.dto.ScanV2Bean
import io.github.winddrift.fuckpangguai.ui.navigation.SecondaryPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GlobalNfcRoutingTest {

    @Test
    fun `allows browsing pages when idle`() {
        assertNull(
            globalNfcIgnoreReason(
                sessionActive = false,
                secondary = null,
                ticketRequiresLeave = false,
            ),
        )
        assertNull(globalNfcIgnoreReason(false, SecondaryPage.About, false))
        assertNull(globalNfcIgnoreReason(false, SecondaryPage.NfcTags, false))
        assertNull(globalNfcIgnoreReason(false, SecondaryPage.RootEnhancements, false))
        assertNull(globalNfcIgnoreReason(false, SecondaryPage.Debug(), false))
        assertNull(globalNfcIgnoreReason(false, SecondaryPage.Tickets(), false))
        assertNull(
            globalNfcIgnoreReason(
                false,
                SecondaryPage.TicketRecharge("shop-1", "一店"),
                false,
            ),
        )
    }

    @Test
    fun `saves safe static pages but discards transient pages`() {
        assertEquals("about", saveableSecondaryPage(SecondaryPage.About))
        assertEquals("nfc-tags", saveableSecondaryPage(SecondaryPage.NfcTags))
        assertEquals("root-enhancements", saveableSecondaryPage(SecondaryPage.RootEnhancements))
        assertEquals("debug-about", saveableSecondaryPage(SecondaryPage.Debug(backToAbout = true)))
        assertEquals("debug", saveableSecondaryPage(SecondaryPage.Debug()))
        assertEquals("", saveableSecondaryPage(SecondaryPage.Confirm(device())))
        assertEquals("", saveableSecondaryPage(SecondaryPage.AccountAccess(AuthTarget.AddAccount)))
        assertEquals("", saveableSecondaryPage(SecondaryPage.TicketRecharge("shop-1", "一店")))
    }

    @Test
    fun `restores only safe static pages`() {
        assertEquals(SecondaryPage.About, restoreableSecondaryPage("about"))
        assertEquals(SecondaryPage.NfcTags, restoreableSecondaryPage("nfc-tags"))
        assertEquals(SecondaryPage.RootEnhancements, restoreableSecondaryPage("root-enhancements"))
        assertEquals(SecondaryPage.Debug(backToAbout = true), restoreableSecondaryPage("debug-about"))
        assertEquals(SecondaryPage.Debug(), restoreableSecondaryPage("debug"))
        assertNull(restoreableSecondaryPage(""))
        assertNull(restoreableSecondaryPage("unknown"))
    }

    @Test
    fun `ignores tags while water session is active`() {
        assertEquals(
            GlobalNfcIgnoreReason.SessionActive,
            globalNfcIgnoreReason(true, null, false),
        )
        assertEquals(
            GlobalNfcIgnoreReason.SessionActive,
            globalNfcIgnoreReason(true, SecondaryPage.About, false),
        )
    }

    @Test
    fun `ignores tags on confirm page`() {
        assertEquals(
            GlobalNfcIgnoreReason.ConfirmOpen,
            globalNfcIgnoreReason(false, SecondaryPage.Confirm(device()), false),
        )
    }

    @Test
    fun `ignores tags while account access is in progress`() {
        assertEquals(
            GlobalNfcIgnoreReason.AccountAccess,
            globalNfcIgnoreReason(
                false,
                SecondaryPage.AccountAccess(AuthTarget.AddAccount),
                false,
            ),
        )
    }

    @Test
    fun `ignores tags only when ticket recharge has unsaved work`() {
        val page = SecondaryPage.TicketRecharge("shop-1", "一店")
        assertEquals(
            GlobalNfcIgnoreReason.TicketLeavePending,
            globalNfcIgnoreReason(false, page, ticketRequiresLeave = true),
        )
        assertNull(globalNfcIgnoreReason(false, page, ticketRequiresLeave = false))
    }

    @Test
    fun `session takes precedence over other blocking pages`() {
        assertEquals(
            GlobalNfcIgnoreReason.SessionActive,
            globalNfcIgnoreReason(true, SecondaryPage.Confirm(device()), true),
        )
    }

    private fun device() = ResolvedDevice(
        scan = ScanV2Bean(categoryCode = "04", categoryName = "饮水机", id = "goods-1"),
        detail = GoodsDetail(
            goodsId = "goods-1",
            imei = "imei-1",
            categoryCode = "04",
            orgId = "org-1",
            shopId = "shop-1",
            name = "水机",
        ),
        sourceKey = "SN",
        sourceValue = "SN-1",
    )
}
