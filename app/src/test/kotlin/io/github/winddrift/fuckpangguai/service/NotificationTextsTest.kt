package io.github.winddrift.fuckpangguai.service

import io.github.winddrift.fuckpangguai.water.SessionPhase
import io.github.winddrift.fuckpangguai.water.WaterConversion
import io.github.winddrift.fuckpangguai.water.WaterSession
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal

class NotificationTextsTest {

    private val conversion = WaterConversion(
        usageBase = BigDecimal("100"),
        waterMl = BigDecimal("1000"),
    )

    private fun session(
        phase: String,
        amount: String = "",
        startedAt: Long = 1_000L,
        endedAt: Long = 0L,
        error: String = "",
    ): WaterSession = WaterSession(
        goodsId = "goods",
        skuId = "sku",
        deviceName = "device",
        imei = "imei",
        orderNo = "order",
        msgId = "msg",
        supportAppUserFinish = true,
        startedAt = startedAt,
        phase = phase,
        amount = amount,
        endedAt = endedAt,
        error = error,
    )

    @Test
    fun `using short critical carries elapsed time instead of amount`() {
        assertEquals(
            "取水中 12 秒",
            NotificationTexts.sessionShortCritical(session(SessionPhase.USING), now = 13_000L),
        )
        assertEquals(
            "取水中",
            NotificationTexts.sessionShortCritical(session(SessionPhase.USING, startedAt = 0L)),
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
    fun `using progress label shows only elapsed time`() {
        assertEquals(
            "12 秒",
            NotificationTexts.sessionProgressLabel(
                session(SessionPhase.USING, amount = "104"),
                conversion,
                now = 13_000L,
            ),
        )
        assertEquals(
            "出水中",
            NotificationTexts.sessionProgressLabel(session(SessionPhase.USING, startedAt = 0L)),
        )
        assertEquals("结算中", NotificationTexts.sessionProgressLabel(session(SessionPhase.SETTLING)))
        assertEquals("", NotificationTexts.sessionProgressLabel(session(SessionPhase.FAULT)))
    }

    @Test
    fun `terminal progress label carries water volume and total time`() {
        assertEquals(
            "1.04 L · 共 12 秒",
            NotificationTexts.sessionProgressLabel(
                session(SessionPhase.PAID, amount = "104", endedAt = 13_000L),
                conversion,
            ),
        )
        assertEquals(
            "共 12 秒",
            NotificationTexts.sessionProgressLabel(
                session(SessionPhase.FINISHED_NO_CHARGE, endedAt = 13_000L),
            ),
        )
        assertEquals(
            "已支付",
            NotificationTexts.sessionProgressLabel(session(SessionPhase.PAID)),
        )
        assertEquals(
            "待核对",
            NotificationTexts.sessionProgressLabel(session(SessionPhase.PAY_UNKNOWN)),
        )
    }

    @Test
    fun `expanded content omits device name and appends duration`() {
        assertEquals(
            "用量 104 · 1.04 L · 12 秒",
            NotificationTexts.sessionContent(
                session(SessionPhase.USING, amount = "104"),
                conversion,
                now = 13_000L,
            ),
        )
        assertEquals(
            "用量 104 · 1.04 L · 共 12 秒",
            NotificationTexts.sessionContent(
                session(SessionPhase.PAID, amount = "104", endedAt = 13_000L),
                conversion,
            ),
        )
        assertEquals(
            "用量 104 · 共 12 秒 · 支付状态未确认",
            NotificationTexts.sessionContent(
                session(SessionPhase.PAY_UNKNOWN, amount = "104", endedAt = 13_000L, error = "支付状态未确认"),
            ),
        )
        assertEquals("等待设备出水", NotificationTexts.sessionContent(session(SessionPhase.USING, startedAt = 0L)))
        assertEquals("保持前台服务，等待设备结算", NotificationTexts.sessionContent(null))
    }

    @Test
    fun `duration formats seconds and minutes`() {
        assertEquals("0 秒", NotificationTexts.formatDuration(-5))
        assertEquals("12 秒", NotificationTexts.formatDuration(12_900))
        assertEquals("1 分", NotificationTexts.formatDuration(60_000))
        assertEquals("1 分 12 秒", NotificationTexts.formatDuration(72_000))
    }
}
