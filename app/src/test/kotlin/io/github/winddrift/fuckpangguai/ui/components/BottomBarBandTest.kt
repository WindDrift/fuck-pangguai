package io.github.winddrift.fuckpangguai.ui.components

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BottomBarBandTest {

    @Test
    fun rampEndpointsMatchBandContract() {
        assertEquals(0f, BottomBarBandDefaults.opacities.first(), 0f)
        assertEquals(BottomBarBandDefaults.MaxAlpha, BottomBarBandDefaults.opacities.last(), 1e-6f)
        assertEquals(0f, BottomBarBandDefaults.stops.first(), 0f)
        assertEquals(1f, BottomBarBandDefaults.stops.last(), 0f)
        assertEquals(17, BottomBarBandDefaults.stops.size)
    }

    @Test
    fun rampIsMonotonicSmootherstep() {
        val opacities = BottomBarBandDefaults.opacities
        assertTrue(opacities.zipWithNext().all { (a, b) -> b >= a })
        assertEquals(BottomBarBandDefaults.MaxAlpha / 2f, opacities[opacities.size / 2], 1e-6f)
    }

    @Test
    fun bandBrushConstructsForTranslucentSurface() {
        assertNotNull(BottomBarBandDefaults.bandBrush(Color.White.copy(alpha = 0.5f)))
    }
}