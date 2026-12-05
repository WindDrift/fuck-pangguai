package io.github.winddrift.fuckpangguai.ui.components

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 底部渐变过渡带：17 档 smootherstep 曲线从透明渐变到 surface，遮罩底缘滚动内容。 */
object BottomBarBandDefaults {

    /** 过渡带底缘的最大不透明度。 */
    const val MaxAlpha: Float = 0.90f

    /** 过渡带在胶囊顶缘之上延伸的高度。 */
    val Overhang: Dp = 16.dp

    internal val stops: List<Float> = List(17) { it / 16f }

    internal val opacities: List<Float> = stops.map { t ->
        val fade = t * t * t * (t * (t * 6f - 15f) + 10f)
        MaxAlpha * fade
    }

    fun bandBrush(color: Color): Brush {
        val colorStops = stops.zip(opacities) { stop, opacity ->
            stop to color.copy(alpha = color.alpha * opacity)
        }.toTypedArray()
        return Brush.verticalGradient(*colorStops)
    }
}