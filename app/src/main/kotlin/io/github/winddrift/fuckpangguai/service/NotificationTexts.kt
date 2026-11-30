package io.github.winddrift.fuckpangguai.service

import io.github.winddrift.fuckpangguai.water.SessionPhase
import io.github.winddrift.fuckpangguai.water.WaterSession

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
}
