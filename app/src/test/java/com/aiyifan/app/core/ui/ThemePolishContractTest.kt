package com.aiyifan.app.core.ui

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class ThemePolishContractTest {

    @Test
    fun `day and night palettes define semantic foreground colors`() {
        listOf("values", "values-night").forEach { directory ->
            assertTrue(colorNames(directory).containsAll(setOf("text_primary", "text_secondary", "text_on_accent")))
        }
    }

    @Test
    fun `primary and outline buttons share the twenty four dp action radius`() {
        // DESIGN.md「Shapes」：有背景的操作按钮统一 24dp 圆角，两个按钮使用同一轮廓。
        assertEquals("@dimen/action_button_radius", cornerRadius("bg_button_primary"))
        assertEquals("@dimen/action_button_radius", cornerRadius("bg_button_outline"))
        assertEquals("24dp", dimenValue("action_button_radius"))
    }

    @Test
    fun `mine no longer contains guest login affordances`() {
        val mine = layout("fragment_mine").readText()
        assertFalse(mine.contains("profileCard"))
        assertFalse(mine.contains("loginButton"))
    }

    @Test
    fun `simple list overlays a centered illustrated empty state`() {
        val root = root(layout("activity_simple_list"))
        assertEquals("FrameLayout", root.tagName)
        assertEquals("center", view(root, "emptyState").getAttribute("android:gravity"))
        assertEquals("ImageView", view(root, "emptyArtwork").tagName)
    }

    @Test
    fun `detail actions reserve forty eight dp touch targets`() {
        // 触控目标下限是 48dp（DESIGN.md「Shapes」），卡片播放按钮与详情页三个操作一致。
        assertEquals("@dimen/dp_48", view(root(layout("item_video_card")), "playButton").getAttribute("android:layout_height"))
        val player = root(layout("activity_video_player"))
        for (id in listOf("favoriteButton", "shareButton", "downloadButton")) {
            assertEquals("@dimen/dp_48", view(player, id).getAttribute("android:layout_height"))
        }
    }

    @Test
    fun `bottom destinations use a surface and downloads toolbar uses the page`() {
        val homeBackground = view(root(layout("activity_main")), "bottomTabs").getAttribute("android:background")
        val downloads = root(layout("activity_downloads"))
        assertEquals("@color/surface", homeBackground)
        assertEquals("@color/page_bg", view(downloads, "topBar").getAttribute("android:background"))
    }

    private fun colorNames(directory: String): Set<String> = root(resource("$directory/colors.xml"))
        .getElementsByTagName("color")
        .let { nodes -> (0 until nodes.length).map { nodes.item(it) as Element }.map { it.getAttribute("name") }.toSet() }

    private fun cornerRadius(name: String): String = root(resource("drawable/$name.xml"))
        .getElementsByTagName("corners")
        .item(0)
        .let { it as Element }
        .getAttribute("android:radius")

    private fun dimension(name: String): Element = root(resource("values/dimens.xml"))
        .getElementsByTagName("dimen")
        .let { nodes -> (0 until nodes.length).map { nodes.item(it) as Element }.first { it.getAttribute("name") == name } }

    private fun dimenValue(name: String): String = dimension(name).textContent.trim()

    private fun layout(name: String): File = resource("layout/$name.xml")

    private fun resource(path: String): File = sequenceOf(
        File("src/main/res/$path"),
        File("app/src/main/res/$path"),
    ).first(File::isFile)

    private fun root(file: File): Element = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement

    private fun view(root: Element, id: String): Element =
        (0 until root.getElementsByTagName("*").length).asSequence()
            .map(root.getElementsByTagName("*")::item)
            .map { it as Element }
            .first { it.getAttribute("android:id").substringAfter("@+id/") == id }
}
