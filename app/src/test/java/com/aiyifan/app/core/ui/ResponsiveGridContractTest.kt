package com.aiyifan.app.core.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 网格列数自适应的调用点契约。
 *
 * 各列表的最小宽度与下限定在手机端必须保持 2 列；改动 [com.aiyifan.app.core.ui.fitGridSpansToWidth]
 * 的调用参数或 dimens 值时，这里会先失败。
 */
class ResponsiveGridContractTest {

    @Test
    fun `lists that keep two columns on phones pin minSpans to two`() {
        listOf(
            "feature/home/HomeFragment.kt",
            "feature/shortdrama/ShortDramaFragment.kt",
            "feature/navigation/NavigationActivity.kt",
        ).forEach { path ->
            val source = sourceFile(path)
            val call = source.lineSequence().firstOrNull { it.contains("fitGridSpansToWidth(") }
            assertTrue("$path 未调用 fitGridSpansToWidth", call != null)
            // 容忍 `minSpans=2` 等不同空格写法，只校验参数确实传入
            assertTrue(
                "$path 未传 minSpans = 2，窄屏会退化成单列",
                Regex("""minSpans\s*=\s*2""").containsMatchIn(call!!),
            )
        }
    }

    @Test
    fun `navigation tag width keeps two columns at 412dp`() {
        // 导航可用宽度 = 屏宽 - 固定 rail 100dp；412dp 是主流中端机宽度
        val minWidth = dimension("navigation_tag_min_width")
        assertTrue(
            "navigation_tag_min_width=${minWidth}dp 会让 412dp 手机的导航标签变成 3 列",
            (412 - 100) / minWidth == 2,
        )
    }

    @Test
    fun `home card width keeps two columns at 340dp`() {
        // 340dp 是仍在使用的小屏下限，列表左右各 10dp padding
        val minWidth = dimension("home_video_card_min_width")
        assertTrue(
            "home_video_card_min_width=${minWidth}dp 会让 340dp 手机上首页退化成单列",
            (340 - 20) / minWidth >= 2,
        )
    }

    private fun dimension(name: String): Int =
        Regex("""<dimen name="$name">(\d+)dp</dimen>""")
            .find(dimensFile().readText())
            ?.groupValues
            ?.get(1)
            ?.toInt()
            ?: error("dimens.xml 缺少 $name")

    private fun dimensFile(): File = sequenceOf(
        File("src/main/res/values/dimens.xml"),
        File("app/src/main/res/values/dimens.xml"),
    ).first(File::isFile)

    private fun sourceFile(relativePath: String): String = sequenceOf(
        File("src/main/java/com/aiyifan/app/$relativePath"),
        File("app/src/main/java/com/aiyifan/app/$relativePath"),
    ).first(File::isFile).readText()
}
