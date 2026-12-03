package io.github.winddrift.fuckpangguai.service

import io.github.winddrift.fuckpangguai.water.SessionPhase
import io.github.winddrift.fuckpangguai.water.WaterConversion
import io.github.winddrift.fuckpangguai.water.WaterSession
import io.github.winddrift.fuckpangguai.water.formatAmountWithWater

object NotificationTexts {

    /** 超级岛/实时活动的短文本，约 11 个汉字封顶，不展示 SN、余额与设备名。 */
    fun sessionShortCritical(session: WaterSession?): String =
        when (session?.phase) {
            SessionPhase.SETTLING -> "结算中"
            SessionPhase.PAID -> "取水完成"
            SessionPhase.FINISHED_NO_CHARGE -> "取水结束"
            SessionPhase.PAY_UNKNOWN -> "待核对"
            SessionPhase.FAULT -> "设备异常"
            SessionPhase.ENDING -> "结束中"
            SessionPhase.USING -> session.amount
                .takeIf { it.isNotBlank() && it.length <= 6 }
                ?.let { "取水中 $it" }
                ?: "取水中"
            else -> "接水中"
        }

    /** 超级岛大岛主字，模板限制为 4 个汉字以内。 */
    fun sessionHeadline(session: WaterSession?): String =
        when (session?.phase) {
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
    fun sessionProgress(session: WaterSession?): Int? =
        when (session?.phase) {
            SessionPhase.USING -> 60
            SessionPhase.ENDING -> 70
            SessionPhase.SETTLING -> 90
            SessionPhase.PAID, SessionPhase.FINISHED_NO_CHARGE, SessionPhase.PAY_UNKNOWN -> 100
            else -> null
        }

    fun sessionProgressLabel(session: WaterSession?, conversion: WaterConversion? = null): String =
        when (session?.phase) {
            SessionPhase.USING -> session.amount.takeIf { it.isNotBlank() }
                ?.let { "用量 " + formatAmountWithWater(it, conversion) }
                ?: "出水中"
            SessionPhase.ENDING -> "结束中"
            SessionPhase.SETTLING -> "结算中"
            SessionPhase.PAID -> "已支付"
            SessionPhase.FINISHED_NO_CHARGE -> "已结束"
            SessionPhase.PAY_UNKNOWN -> "待核对"
            else -> ""
        }
}
