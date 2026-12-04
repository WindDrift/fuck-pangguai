package io.github.winddrift.fuckpangguai.service

import io.github.winddrift.fuckpangguai.water.SessionPhase
import io.github.winddrift.fuckpangguai.water.WaterConversion
import io.github.winddrift.fuckpangguai.water.WaterSession
import io.github.winddrift.fuckpangguai.water.formatAmountWithWater
import io.github.winddrift.fuckpangguai.water.formatConvertedWater

object NotificationTexts {

    /** 超级岛/实时活动的短文本，约 11 个汉字封顶，不展示 SN、余额与设备名。 */
    fun sessionShortCritical(
        session: WaterSession?,
        now: Long = System.currentTimeMillis(),
    ): String = when (session?.phase) {
        SessionPhase.SETTLING -> "结算中"
        SessionPhase.PAID -> "取水完成"
        SessionPhase.FINISHED_NO_CHARGE -> "取水结束"
        SessionPhase.PAY_UNKNOWN -> "待核对"
        SessionPhase.FAULT -> "设备异常"
        SessionPhase.ENDING -> "结束中"
        SessionPhase.USING -> usingDuration(session, now)?.let { "取水中 $it" } ?: "取水中"
        else -> "接水中"
    }

    /** 超级岛大岛主字，模板限制为 4 个汉字以内。 */
    fun sessionHeadline(session: WaterSession?): String = when (session?.phase) {
        SessionPhase.SETTLING -> "结算中"
        SessionPhase.PAID -> "已完成"
        SessionPhase.FINISHED_NO_CHARGE -> "已结束"
        SessionPhase.PAY_UNKNOWN -> "待核对"
        SessionPhase.FAULT -> "设备异常"
        SessionPhase.ENDING -> "结束中"
        SessionPhase.USING -> "取水中"
        else -> "接水中"
    }

    /** 阶段节点进度：解锁→出水→结算三节点，进度按阶段跳跃，水量只做文本。 */
    fun sessionProgress(session: WaterSession?): Int? = when (session?.phase) {
        SessionPhase.USING -> 60
        SessionPhase.ENDING -> 70
        SessionPhase.SETTLING -> 90
        SessionPhase.PAID, SessionPhase.FINISHED_NO_CHARGE, SessionPhase.PAY_UNKNOWN -> 100
        else -> null
    }

    /** 摘要态进度条旁文字：取水中仅时长，终态为水量与总时长。 */
    fun sessionProgressLabel(
        session: WaterSession?,
        conversion: WaterConversion? = null,
        now: Long = System.currentTimeMillis(),
    ): String = when (session?.phase) {
        SessionPhase.USING -> usingDuration(session, now) ?: "出水中"
        SessionPhase.ENDING -> "结束中"
        SessionPhase.SETTLING -> "结算中"
        SessionPhase.PAID, SessionPhase.FINISHED_NO_CHARGE, SessionPhase.PAY_UNKNOWN ->
            terminalSummary(session, conversion)
        else -> ""
    }

    /** 展开态小字：大字已承载设备名，正文不再重复设备名。 */
    fun sessionContent(
        session: WaterSession?,
        conversion: WaterConversion? = null,
        now: Long = System.currentTimeMillis(),
    ): String {
        if (session == null) return "保持前台服务，等待设备结算"
        val usage = session.amount.takeIf { it.isNotBlank() }
            ?.let { "用量 " + formatAmountWithWater(it, conversion) }
        val duration = when {
            session.phase in SessionPhase.TERMINAL -> totalDuration(session)?.let { "共 $it" }
            session.startedAt > 0L -> formatDuration(now - session.startedAt)
            else -> null
        }
        val body = listOfNotNull(usage, duration).joinToString(" · ").ifBlank {
            if (session.phase in SessionPhase.TERMINAL) "接水已结束" else "等待设备出水"
        }
        return if (session.phase in SessionPhase.TERMINAL && session.error.isNotBlank()) {
            "$body · ${session.error}"
        } else {
            body
        }
    }

    fun formatDuration(millis: Long): String {
        val seconds = (millis / 1000).coerceAtLeast(0)
        if (seconds < 60) return "$seconds 秒"
        val minutes = seconds / 60
        val rest = seconds % 60
        return if (rest > 0) "$minutes 分 $rest 秒" else "$minutes 分"
    }

    private fun usingDuration(session: WaterSession, now: Long): String? =
        session.startedAt.takeIf { it > 0L }?.let { formatDuration(now - it) }

    private fun totalDuration(session: WaterSession): String? =
        if (session.startedAt > 0L && session.endedAt > session.startedAt) {
            formatDuration(session.endedAt - session.startedAt)
        } else {
            null
        }

    private fun terminalSummary(session: WaterSession, conversion: WaterConversion?): String {
        val water = session.amount.takeIf { it.isNotBlank() }
            ?.let { formatConvertedWater(it, conversion) }
        val total = totalDuration(session)?.let { "共 $it" }
        return listOfNotNull(water, total).joinToString(" · ").ifBlank {
            when (session.phase) {
                SessionPhase.PAID -> "已支付"
                SessionPhase.FINISHED_NO_CHARGE -> "已结束"
                else -> "待核对"
            }
        }
    }
}
