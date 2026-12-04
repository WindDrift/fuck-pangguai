package io.github.winddrift.fuckpangguai.service

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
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
        title = "碰一下待确认",
        content = "点按确认取水",
        baseTitle = "碰一下待确认",
        baseContent = "点按打开 App 确认取水",
        timeoutSeconds = 600,
    )

    private fun v2(content: XiaomiFocus.IslandContent, os3: Boolean = true) =
        Json.parseToJsonElement(XiaomiFocus.buildParamJson(content, os3)).jsonObject
            .getValue("param_v2").jsonObject

    @Test
    fun `island timeout uses seconds and top-level timeout uses minutes`() {
        val v2 = v2(prompt)
        assertEquals(10, v2.getValue("timeout").jsonPrimitive.int)
        assertEquals(600, v2.getValue("param_island").jsonObject.getValue("islandTimeout").jsonPrimitive.int)
        assertFalse(v2.containsKey("islandTimeout"))
    }

    @Test
    fun `os3 confirm stage uses template 16 icon text and confirm action`() {
        val v2 = v2(prompt)
        val iconText = v2.getValue("iconTextInfo").jsonObject
        assertEquals("碰一下待确认", iconText.getValue("title").jsonPrimitive.content)
        val anim = iconText.getValue("animIconInfo").jsonObject
        assertEquals(0, anim.getValue("type").jsonPrimitive.int)
        assertEquals(XiaomiFocus.PIC_PRIMARY, anim.getValue("src").jsonPrimitive.content)
        assertEquals(XiaomiFocus.PIC_PRIMARY_DARK, anim.getValue("srcDark").jsonPrimitive.content)
        assertFalse(v2.containsKey("multiProgressInfo"))

        val big = v2.getValue("param_island").jsonObject.getValue("bigIslandArea").jsonObject
        val left = big.getValue("imageTextInfoLeft").jsonObject
        assertEquals("待确认", left.getValue("textInfo").jsonObject.getValue("title").jsonPrimitive.content)
        assertTrue(big.containsKey("textInfo"))
        assertFalse(big.containsKey("progressTextInfo"))
        val small = v2.getValue("param_island").jsonObject.getValue("smallIslandArea").jsonObject
        assertTrue(small.containsKey("picInfo"))
        assertFalse(small.containsKey("combinePicInfo"))
    }

    @Test
    fun `os3 progress stage uses template 22 with nodes and island progress`() {
        val content = prompt.copy(
            headline = "取水中",
            progress = 50,
            progressPoints = 3,
            progressLabel = "已出水 100 mL",
        )
        val v2 = v2(content)
        val multi = v2.getValue("multiProgressInfo").jsonObject
        assertEquals(50, multi.getValue("progress").jsonPrimitive.int)
        assertEquals(3, multi.getValue("points").jsonPrimitive.int)
        assertEquals("已出水 100 mL", multi.getValue("title").jsonPrimitive.content)
        assertTrue(v2.containsKey("picInfo"))
        assertTrue(v2.containsKey("iconTextInfo"))
        assertFalse(v2.containsKey("baseInfo"))

        val island = v2.getValue("param_island").jsonObject
        val big = island.getValue("bigIslandArea").jsonObject
        val progressText = big.getValue("progressTextInfo").jsonObject
        assertEquals(50, progressText.getValue("progressInfo").jsonObject.getValue("progress").jsonPrimitive.int)
        assertEquals("已出水 100 mL", progressText.getValue("textInfo").jsonObject.getValue("title").jsonPrimitive.content)
        val combine = island.getValue("smallIslandArea").jsonObject.getValue("combinePicInfo").jsonObject
        assertEquals(50, combine.getValue("progressInfo").jsonObject.getValue("progress").jsonPrimitive.int)
        assertFalse(combine.getValue("progressInfo").jsonObject.getValue("isCCW").jsonPrimitive.boolean)
    }

    @Test
    fun `os2 progress stage uses template 6 base info and progress bar`() {
        val content = prompt.copy(progress = 80, progressLabel = "结算中")
        val v2 = v2(content, os3 = false)
        val base = v2.getValue("baseInfo").jsonObject
        assertEquals(2, base.getValue("type").jsonPrimitive.int)
        val progress = v2.getValue("progressInfo").jsonObject
        assertEquals(80, progress.getValue("progress").jsonPrimitive.int)
        assertTrue(progress.containsKey("colorProgress"))
        assertFalse(v2.containsKey("param_island"))
        assertFalse(v2.containsKey("multiProgressInfo"))
        assertEquals(XiaomiFocus.PIC_PRIMARY, v2.getValue("tickerPic").jsonPrimitive.content)
    }

    @Test
    fun `os2 confirm stage uses template 12 chat info`() {
        val v2 = Json.parseToJsonElement(
            XiaomiFocus.buildParamJson(prompt, os3 = false, hasConfirm = true),
        ).jsonObject.getValue("param_v2").jsonObject
        val chat = v2.getValue("chatInfo").jsonObject
        assertEquals("碰一下待确认", chat.getValue("title").jsonPrimitive.content)
        assertEquals(XiaomiFocus.PIC_PRIMARY, chat.getValue("picProfile").jsonPrimitive.content)
        assertFalse(v2.containsKey("baseInfo"))
    }

    @Test
    fun `progress and points are clamped to valid ranges`() {
        val v2 = v2(prompt.copy(progress = 180, progressPoints = 9))
        val multi = v2.getValue("multiProgressInfo").jsonObject
        assertEquals(100, multi.getValue("progress").jsonPrimitive.int)
        assertEquals(4, multi.getValue("points").jsonPrimitive.int)
    }

    @Test
    fun `actions always carry open and confirm leads when present`() {
        val openOnly = v2(prompt).getValue("actions").jsonArray
        assertEquals(XiaomiFocus.ACTION_OPEN, openOnly.single().jsonObject.getValue("action").jsonPrimitive.content)

        val withConfirm = Json.parseToJsonElement(
            XiaomiFocus.buildParamJson(prompt, os3 = true, hasConfirm = true),
        ).jsonObject.getValue("param_v2").jsonObject.getValue("actions").jsonArray
        assertEquals(XiaomiFocus.ACTION_CONFIRM, withConfirm.first().jsonObject.getValue("action").jsonPrimitive.content)
        assertEquals(XiaomiFocus.ACTION_OPEN, withConfirm.last().jsonObject.getValue("action").jsonPrimitive.content)
        assertEquals(0, withConfirm.first().jsonObject.getValue("type").jsonPrimitive.int)
    }

    @Test
    fun `blank ticker omits status bar text`() {
        val v2 = v2(prompt.copy(ticker = ""))
        assertFalse(v2.containsKey("ticker"))
        assertFalse(v2.containsKey("aodTitle"))
        assertTrue(v2.containsKey("param_island"))
    }

    @Test
    fun `auto expand only drives first float and updates never re expand`() {
        val collapsed = v2(prompt)
        assertFalse(collapsed.getValue("islandFirstFloat").jsonPrimitive.boolean)
        assertFalse(collapsed.getValue("enableFloat").jsonPrimitive.boolean)

        val expanded = v2(prompt.copy(autoExpand = true))
        assertTrue(expanded.getValue("islandFirstFloat").jsonPrimitive.boolean)
        assertFalse(expanded.getValue("enableFloat").jsonPrimitive.boolean)
    }
}
