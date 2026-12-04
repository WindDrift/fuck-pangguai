package io.github.winddrift.fuckpangguai.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Test

class UiStyleTest {

    @Test
    fun defaultFollowsDevice() {
        assertEquals(UiStyle.HyperOS4, UiStyle.Default.resolve(isHyperOs4 = true))
        assertEquals(UiStyle.HyperOS3, UiStyle.Default.resolve(isHyperOs4 = false))
    }

    @Test
    fun explicitStyleIgnoresDevice() {
        assertEquals(UiStyle.HyperOS3, UiStyle.HyperOS3.resolve(isHyperOs4 = true))
        assertEquals(UiStyle.HyperOS4, UiStyle.HyperOS4.resolve(isHyperOs4 = false))
    }
}