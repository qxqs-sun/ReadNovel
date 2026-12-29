package com.readnovel.app.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.readnovel.app.core.model.BlockStyle
import com.readnovel.app.core.model.BlockType
import com.readnovel.app.core.model.IrBlock
import com.readnovel.app.core.model.IrSpan
import com.readnovel.app.core.model.Palettes
import com.readnovel.app.core.model.ThemePalette
import com.readnovel.app.core.util.TextUtil
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/**
 * Drives ReaderPageView.onDraw through its header / battery / auto-turn / cover-animation branches.
 * Graphics are Robolectric's legacy stubs (no pixels are asserted), so this catches crashes and state
 * regressions such as a missing battery readout or an animation that never resets.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.LEGACY)
class ReaderPageViewTest {
    private fun longChapter() = TextUtil.chapter(
        buildList {
            add(
                IrBlock(
                    BlockType.HEADING,
                    listOf(IrSpan("第一章 很长很长的章节标题用于测试页眉省略与电量显示")),
                    BlockStyle(headingLevel = 1, firstLineIndentEm = 0f),
                ),
            )
            for (i in 1..40) {
                add(IrBlock(BlockType.PARAGRAPH, listOf(IrSpan("第 $i 段：翻页动画与页眉电量显示的渲染路径测试。".repeat(3)))))
            }
        },
    )

    @Test
    fun headerBatteryAutoTurnAndCoverAnimationRender() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val view = ReaderPageView(context)
        val width = 720
        val height = 1520
        view.layout(0, 0, width, height)
        val geo = PageGeometryFactory.compute(width, height, 2f, 20f, 16f)
        val style = ReaderStyle()
        val layout = PaginationEngine.paginate(1, longChapter(), File("."), geo, style, 38f)
        assertTrue("expected multiple pages", layout.pages.size >= 2)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val palette = Palettes.byId("paper")
        val title = "第一章 很长很长的章节标题用于测试页眉省略与电量显示"

        fun render(index: Int, animate: Boolean, battery: Int, charging: Boolean, auto: Boolean, pal: ThemePalette = palette) {
            view.setPage(
                paginated = layout,
                pageIndex = index,
                geometry = geo,
                style = style,
                palette = pal,
                headerTitle = title,
                clockText = "12:34",
                percentText = "12%",
                isBookmarked = index == 0,
                animate = animate,
                warmth = 0.12f,
                highlight = TextHighlight(1, 0, 10),
                accessibilityPageText = "正文",
                autoTurnActive = auto,
                autoTurnRemainingMs = 7_000,
                autoTurnTotalMs = 15_000,
                batteryPercent = battery,
                batteryCharging = charging,
            )
            view.draw(canvas)
        }

        // Static page: charging battery + auto-turn indicator + long title + highlight.
        render(0, animate = false, battery = 82, charging = true, auto = true)
        assertTrue(view.contentDescription.contains("电量 82%"))
        assertTrue(view.contentDescription.contains("充电中"))
        assertTrue(view.contentDescription.contains("自动翻页中"))

        // Low battery, normal state, then unknown battery (no readout) on a dark theme.
        render(0, animate = false, battery = 12, charging = false, auto = false)
        assertTrue(view.contentDescription.contains("电量 12%"))
        render(0, animate = false, battery = -1, charging = false, auto = false, pal = Palettes.byId("night"))
        assertTrue(!view.contentDescription.contains("电量"))

        // Forward cover animation: start, mid and end frames (exercises shadow, scrim and translated page drawing).
        render(1, animate = true, battery = 50, charging = false, auto = false)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(140))
        view.draw(canvas)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(240))
        view.draw(canvas)
        assertTrue(view.contentDescription.startsWith("第 2 页"))

        // Backward cover animation: start, mid and end frames.
        render(0, animate = true, battery = 50, charging = false, auto = false)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(140))
        view.draw(canvas)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(240))
        view.draw(canvas)
        assertTrue(view.contentDescription.startsWith("第 1 页"))

        // Page animation disabled (pageTurn == "none"): immediate switch without partial frames.
        render(1, animate = false, battery = 50, charging = false, auto = false)
        assertTrue(view.contentDescription.startsWith("第 2 页"))
    }
}
