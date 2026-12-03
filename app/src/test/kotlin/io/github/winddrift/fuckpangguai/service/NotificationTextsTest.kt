package io.github.winddrift.fuckpangguai.service

import io.github.winddrift.fuckpangguai.water.SessionPhase
import io.github.winddrift.fuckpangguai.water.WaterSession
import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationTextsTest {

    private fun session(phase: String, amount: String = ""): WaterSession = WaterSession(
        goodsId = "goods",
        skuId = "sku",
        deviceName = "device",
        imei = "imei",
        orderNo = "order",
        msgId = "msg",
        supportAppUserFinish = true,
        startedAt = 1L,
        phase = phase,
        amount = amount,
    )

    @Test
    fun `using phase shows short amount when available`() {
        assertEquals("取水中", NotificationTexts.sessionShortCritical(session(SessionPhase.USING)))
        assertEquals(
            "取水中 12.5",
            NotificationTexts.sessionShortCritical(session(SessionPhase.USING, amount = "12.5")),
        )
        assertEquals(
            "取水中",
            NotificationTexts.sessionShortCritical(
                session(SessionPhase.USING, amount = "123456789"),
            ),
        )
    }

    @Test
    fun `terminal phases map to short labels`() {
        assertEquals(
            "取水完成",
            NotificationTexts.sessionShortCritical(session(SessionPhase.PAID)),
        )
        assertEquals(
            "取水结束",
            NotificationTexts.sessionShortCritical(session(SessionPhase.FINISHED_NO_CHARGE)),
        )
        assertEquals(
            "待核对",
            NotificationTexts.sessionShortCritical(session(SessionPhase.PAY_UNKNOWN)),
        )
        assertEquals(
            "设备异常",
            NotificationTexts.sessionShortCritical(session(SessionPhase.FAULT)),
        )
    }

    @Test
    fun `active phases and missing session map safely`() {
        assertEquals(
            "结算中",
            NotificationTexts.sessionShortCritical(session(SessionPhase.SETTLING)),
        )
        assertEquals(
            "结束中",
            NotificationTexts.sessionShortCritical(session(SessionPhase.ENDING)),
        )
        assertEquals("接水中", NotificationTexts.sessionShortCritical(null))
    }

    @Test
    fun `headline stays within four characters without amount`() {
        assertEquals("取水中", NotificationTexts.sessionHeadline(session(SessionPhase.USING, amount = "12.5")))
        assertEquals("已完成", NotificationTexts.sessionHeadline(session(SessionPhase.PAID)))
        assertEquals("设备异常", NotificationTexts.sessionHeadline(session(SessionPhase.FAULT)))
        assertEquals("接水中", NotificationTexts.sessionHeadline(null))
    }

    @Test
    fun `stage progress jumps by phase and fault has no progress`() {
        assertEquals(60, NotificationTexts.sessionProgress(session(SessionPhase.USING)))
        assertEquals(70, NotificationTexts.sessionProgress(session(SessionPhase.ENDING)))
        assertEquals(90, NotificationTexts.sessionProgress(session(SessionPhase.SETTLING)))
        assertEquals(100, NotificationTexts.sessionProgress(session(SessionPhase.PAID)))
        assertEquals(100, NotificationTexts.sessionProgress(session(SessionPhase.PAY_UNKNOWN)))
        assertEquals(null, NotificationTexts.sessionProgress(session(SessionPhase.FAULT)))
        assertEquals(null, NotificationTexts.sessionProgress(null))
    }

    @Test
    fun `progress label carries usage text and terminal labels`() {
        assertEquals(
            "用量 12.5",
            NotificationTexts.sessionProgressLabel(session(SessionPhase.USING, amount = "12.5")),
        )
        assertEquals("出水中", NotificationTexts.sessionProgressLabel(session(SessionPhase.USING)))
        assertEquals("结算中", NotificationTexts.sessionProgressLabel(session(SessionPhase.SETTLING)))
        assertEquals("已支付", NotificationTexts.sessionProgressLabel(session(SessionPhase.PAID)))
        assertEquals("", NotificationTexts.sessionProgressLabel(session(SessionPhase.FAULT)))
    }
}
