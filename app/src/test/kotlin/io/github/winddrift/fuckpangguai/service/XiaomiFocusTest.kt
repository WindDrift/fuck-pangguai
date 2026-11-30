package io.github.winddrift.fuckpangguai.service

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XiaomiFocusTest {

    private val prompt = XiaomiFocus.IslandContent(
        headline = "待确认",
        ticker = "待确认",
        frontTitle = "碰一下",
        infoTitle = "待确认",
        infoContent = "点按确认取水",
        baseTitle = "碰一下待确认",
        baseContent = "点按打开 App 确认取水",
        timeoutMinutes = 10,
    )

    @Test
    fun `param json carries island template fields`() {
        val v2 = Json.parseToJsonElement(XiaomiFocus.buildParamJson(prompt)).jsonObject
            .getValue("param_v2").jsonObject
        assertEquals(1, v2.getValue("protocol").jsonPrimitive.int)
        assertEquals(10, v2.getValue("islandTimeout").jsonPrimitive.int)
        assertEquals("待确认", v2.getValue("ticker").jsonPrimitive.content)
        assertEquals("待确认", v2.getValue("aodTitle").jsonPrimitive.content)

        val island = v2.getValue("param_island").jsonObject
        val big = island.getValue("bigIslandArea").jsonObject
        val left = big.getValue("imageTextInfoLeft").jsonObject
        assertEquals(XiaomiFocus.PIC_PRIMARY, left.getValue("picInfo").jsonObject.getValue("pic").jsonPrimitive.content)
        assertEquals("待确认", left.getValue("textInfo").jsonObject.getValue("title").jsonPrimitive.content)
        val right = big.getValue("textInfo").jsonObject
        assertEquals("碰一下", right.getValue("frontTitle").jsonPrimitive.content)
        assertEquals("点按确认取水", right.getValue("content").jsonPrimitive.content)

        val small = island.getValue("smallIslandArea").jsonObject.getValue("picInfo").jsonObject
        assertEquals(XiaomiFocus.PIC_PRIMARY, small.getValue("pic").jsonPrimitive.content)

        val base = v2.getValue("baseInfo").jsonObject
        assertEquals("碰一下待确认", base.getValue("title").jsonPrimitive.content)
        assertEquals("点按打开 App 确认取水", base.getValue("content").jsonPrimitive.content)

        val action = v2.getValue("actions").jsonArray.single().jsonObject
        assertEquals(XiaomiFocus.ACTION_OPEN, action.getValue("action").jsonPrimitive.content)
    }

    @Test
    fun `blank ticker omits status bar text`() {
        val v2 = Json.parseToJsonElement(
            XiaomiFocus.buildParamJson(prompt.copy(ticker = "")),
        ).jsonObject.getValue("param_v2").jsonObject
        assertFalse(v2.containsKey("ticker"))
        assertFalse(v2.containsKey("aodTitle"))
        assertTrue(v2.containsKey("param_island"))
    }
}
