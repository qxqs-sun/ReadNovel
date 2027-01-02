package com.readnovel.app.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.MotionEvent
import androidx.test.core.app.ApplicationProvider
import com.readnovel.app.core.model.BlockStyle
import com.readnovel.app.core.model.BlockType
import com.readnovel.app.core.model.IrBlock
import com.readnovel.app.core.model.IrSpan
import com.readnovel.app.core.model.Palettes
import com.readnovel.app.core.model.ThemePalette
import com.readnovel.app.core.util.TextUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration
import kotlin.math.roundToInt

/**
 * Drives ReaderPageView without Compose: header / battery / auto-turn / cover-animation drawing,
 * paged touch gestures (horizontal swipe, swipe-down bookmark, tap zones) and the continuous
 * scroll mode (drag scrolling, left swipe bookmark, pull-down at chapter top to go to the previous chapter,
 * pull-up chapter end, animated chapter-to-chapter transitions).
 * Graphics are Robolectric's legacy stubs (no pixels asserted), so this catches crashes and state regressions.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.LEGACY)
class ReaderPageViewTest {
    private val width = 720
    private val height = 1520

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
                add(IrBlock(BlockType.PARAGRAPH, listOf(IrSpan("第 $i 段：滚动阅读与翻页手势的渲染路径测试。".repeat(3)))))
            }
        },
    )

    private fun newView(): Pair<ReaderPageView, Canvas> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val view = ReaderPageView(context)
        view.layout(0, 0, width, height)
        val canvas = Canvas(Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888))
        return view to canvas
    }

    private fun event(type: Int, x: Float, y: Float, time: Long): MotionEvent =
        MotionEvent.obtain(0L, time, type, x, y, 0)

    private fun tap(view: ReaderPageView, x: Float, y: Float) {
        val t = 1000L
        view.onTouchEvent(event(MotionEvent.ACTION_DOWN, x, y, t)).also { it }
        view.onTouchEvent(event(MotionEvent.ACTION_UP, x, y, t + 50))
    }

    private fun drag(view: ReaderPageView, x: Float, fromY: Float, toY: Float, steps: Int = 8, stepMs: Long = 16L) {
        var t = 1000L
        view.onTouchEvent(event(MotionEvent.ACTION_DOWN, x, fromY, t))
        for (i in 1..steps) {
            t += stepMs
            val y = fromY + (toY - fromY) * i / steps
            view.onTouchEvent(event(MotionEvent.ACTION_MOVE, x, y, t))
        }
        view.onTouchEvent(event(MotionEvent.ACTION_UP, x, toY, t + stepMs))
    }

    @Test
    fun headerBatteryAutoTurnAndCoverAnimationRender() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val view = ReaderPageView(context)
        view.layout(0, 0, width, height)
        val geo = PageGeometryFactory.compute(width, height, 2f, 20f, 16f)
        val style = ReaderStyle()
        val layout = PaginationEngine.paginate(1, longChapter(), File("."), geo, style, 38f)
        assertTrue("expected multiple pages", layout.pages.size >= 2)
        val canvas = Canvas(Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888))
        val palette = Palettes.byId("paper")
        val title = "第一章 很长很长的章节标题用于测试页眉省略与电量显示"

        fun render(
            index: Int,
            animate: Boolean,
            battery: Int,
            charging: Boolean,
            auto: Boolean,
            styleName: String = "slide",
            pal: ThemePalette = palette,
            mode: String = "paged",
        ) {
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
                readingMode = mode,
                pageTurnStyle = styleName,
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

        // Forward + backward cover animation in both directions ("旧页滑出" slide, "新页覆盖" cover): start / mid / end frames.
        for (styleName in listOf("slide", "cover")) {
            render(1, animate = true, battery = 50, charging = false, auto = false, styleName = styleName)
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(140))
            view.draw(canvas)
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(240))
            view.draw(canvas)
            assertTrue(view.contentDescription.startsWith("第 2 页"))

            render(0, animate = true, battery = 50, charging = false, auto = false, styleName = styleName)
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(140))
            view.draw(canvas)
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(240))
            view.draw(canvas)
            assertTrue(view.contentDescription.startsWith("第 1 页"))
        }

        // Page animation disabled (pageTurn == "none"): immediate switch without partial frames.
        render(1, animate = false, battery = 50, charging = false, auto = false)
        assertTrue(view.contentDescription.startsWith("第 2 页"))

        // Continuous scroll mode renders all visible pages, fixed header/footer and the scroll indicator.
        render(0, animate = false, battery = 50, charging = false, auto = true, mode = "scroll")
        view.draw(canvas)
        assertTrue(view.contentDescription.startsWith("第 1 页"))
    }

    @Test
    fun pagedGesturesHorizontalSwipeDownBookmarkAndTaps() {
        val palette = Palettes.byId("paper")
        val geo = PageGeometryFactory.compute(width, height, 2f, 20f, 16f)
        val style = ReaderStyle()
        val layout = PaginationEngine.paginate(0, longChapter(), File("."), geo, style, 38f)
        val (view, canvas) = newView()
        var next = 0
        var prev = 0
        var center = 0
        var bookmark = 0
        view.onNext = { next++ }
        view.onPrev = { prev++ }
        view.onCenterTap = { center++ }
        view.onBookmarkSwipe = { bookmark++ }
        view.setPage(
            paginated = layout, pageIndex = 0, geometry = geo, style = style, palette = palette,
            headerTitle = "标题", clockText = "12:00", percentText = "1%", isBookmarked = false,
            animate = false, batteryPercent = 80, readingMode = "paged", pageTurnStyle = "slide",
        )
        view.draw(canvas)

        tap(view, width * 0.8f, height * 0.5f)
        assertEquals(1, next)
        tap(view, width * 0.15f, height * 0.5f)
        assertEquals(1, prev)
        tap(view, width * 0.5f, height * 0.5f)
        assertEquals(1, center)

        // Horizontal swipes still page: left = next, right = previous.
        dragHorizontal(view, 640f, 200f)
        assertEquals(2, next)
        dragHorizontal(view, 200f, 640f)
        assertEquals(2, prev)

        // Swipe down marks a bookmark; swipe up does nothing (no vertical page turning any more).
        drag(view, 360f, 500f, 800f)
        assertEquals(1, bookmark)
        assertEquals(2, next)
        assertEquals(2, prev)
        drag(view, 360f, 800f, 420f)
        assertEquals(1, bookmark)
        assertEquals(2, next)
        assertEquals(2, prev)
    }

    private fun dragHorizontal(view: ReaderPageView, fromX: Float, toX: Float) {
        var t = 2000L
        val y = 700f
        view.onTouchEvent(event(MotionEvent.ACTION_DOWN, fromX, y, t))
        for (i in 1..4) {
            t += 16L
            view.onTouchEvent(event(MotionEvent.ACTION_MOVE, fromX + (toX - fromX) * i / 4f, y, t))
        }
        view.onTouchEvent(event(MotionEvent.ACTION_UP, toX, y, t + 16L))
    }

    @Test
    fun scrollModeFlowsSeamlesslyAcrossChaptersAndMarksBookmarks() {
        val palette = Palettes.byId("paper")
        val geo = PageGeometryFactory.compute(width, height, 2f, 20f, 16f)
        val style = ReaderStyle()
        val a = PaginationEngine.paginate(0, longChapter(), File("."), geo, style, 38f)
        val b = PaginationEngine.paginate(1, longChapter(), File("."), geo, style, 38f)
        val pagesA = a.pages.size
        val pagesB = b.pages.size
        assertTrue("expected multiple pages", pagesA >= 2 && pagesB >= 2)
        val slot = geo.contentHeight
        val window = listOf(ScrollChapterRef(0, a, "第一章"), ScrollChapterRef(1, b, "第二章"))
        val (view, canvas) = newView()
        val locations = ArrayList<Pair<Int, Int>>()
        var bookmarkCount = 0
        view.onScrollLocation = { ch, pg -> locations.add(ch to pg) }
        view.onBookmarkSwipe = { bookmarkCount++ }
        view.setPage(
            paginated = a, pageIndex = 0, geometry = geo, style = style, palette = palette,
            headerTitle = "第一章", clockText = "12:00", percentText = "1%", isBookmarked = false,
            animate = false, batteryPercent = 80, readingMode = "scroll", pageTurnStyle = "slide",
            scrollChapters = window, scrollJumpToken = 1L, chapterIdx = 0, totalChapters = 2,
        )
        view.draw(canvas)
        assertEquals((pagesA + pagesB) * slot - slot, view.maxScrollForTesting())
        assertEquals(2, view.windowChapterCountForTesting())

        // Swiping left marks a bookmark once per gesture; vertical scrolling never fires it.
        dragHorizontal(view, 650f, 150f)
        assertEquals(1, bookmarkCount)
        dragHorizontal(view, 150f, 650f)
        assertEquals(1, bookmarkCount)

        // A slow drag stops exactly where the finger left it (no snapping to a page top).
        drag(view, 360f, 900f, 700f, steps = 8, stepMs = 200L)
        assertEquals(200f, view.scrollYForTesting(), 0.5f)
        assertTrue("still on the first page, no location change yet", locations.isEmpty())
        view.draw(canvas)

        // Keep dragging slowly while staying well below the chapter boundary.
        val boundary = pagesA * slot.toFloat()
        while (view.scrollYForTesting() < boundary - 800f) {
            val before = view.scrollYForTesting()
            drag(view, 360f, 1100f, 300f, steps = 8, stepMs = 200L)
            view.draw(canvas)
            assertTrue("drag should advance the stream", view.scrollYForTesting() > before)
        }
        // Cross the boundary by 120 px in one slow drag: position is preserved pixel-for-pixel and the location
        // naturally rolls over into chapter 2 page 1 without any jump or chapter button.
        val distance = boundary + 120f - view.scrollYForTesting()
        drag(view, 360f, 1200f, 1200f - distance, steps = 8, stepMs = 200L)
        view.draw(canvas)
        assertEquals(boundary + 120f, view.scrollYForTesting(), 0.5f)
        assertEquals(1, locations.last().first)
        assertEquals(0, locations.last().second)
        assertEquals(1, bookmarkCount)
    }

    @Test
    fun scrollWindowGrowsWithoutMovingTheVisiblePosition() {
        val palette = Palettes.byId("paper")
        val geo = PageGeometryFactory.compute(width, height, 2f, 20f, 16f)
        val style = ReaderStyle()
        val a = PaginationEngine.paginate(0, longChapter(), File("."), geo, style, 38f)
        val b = PaginationEngine.paginate(1, longChapter(), File("."), geo, style, 38f)
        val slot = geo.contentHeight
        val batchesA = a.pages.size
        val (view, canvas) = newView()
        val locations = ArrayList<Pair<Int, Int>>()
        view.onScrollLocation = { ch, pg -> locations.add(ch to pg) }
        var jumpToken = 1L
        var chapters = listOf(ScrollChapterRef(1, b, "第二章"))
        fun show(activeChapter: Int, activePage: Int) {
            view.setPage(
                paginated = if (activeChapter == 1) b else a, pageIndex = activePage, geometry = geo, style = style,
                palette = palette, headerTitle = if (activeChapter == 1) "第二章" else "第一章",
                clockText = "12:00", percentText = "1%", isBookmarked = false, animate = false,
                batteryPercent = 80, readingMode = "scroll", pageTurnStyle = "slide",
                scrollChapters = chapters, scrollJumpToken = jumpToken, chapterIdx = activeChapter,
                totalChapters = 2,
            )
        }

        // Initially only chapter 2 is loaded; the reader drags 300 px into it.
        show(1, 0)
        view.draw(canvas)
        drag(view, 360f, 900f, 600f, steps = 8, stepMs = 200L)
        assertEquals(300f, view.scrollYForTesting(), 0.5f)
        // Still on chapter 2 page 1, which ViewModel already knows: no redundant callback.
        assertTrue(locations.isEmpty())

        // Once chapter 1 finishes preloading it is prepended above: the window grows, the visible content stays put.
        chapters = listOf(ScrollChapterRef(0, a, "第一章"), ScrollChapterRef(1, b, "第二章"))
        show(1, 0)
        view.draw(canvas)
        assertEquals(batchesA * slot + 300f, view.scrollYForTesting(), 0.5f)
        assertTrue("prepending a chapter must not report a position change", locations.isEmpty())

        // Dragging down (scrollY decreasing) from there seamlessly enters chapter 1's last page.
        drag(view, 360f, 500f, 1100f, steps = 8, stepMs = 200L)
        view.draw(canvas)
        assertEquals(batchesA * slot - 300f, view.scrollYForTesting(), 0.5f)
        assertEquals(0, locations.last().first)

        // An explicit jump token resets the anchor to the requested chapter / page (TOC / search / slider).
        jumpToken = 2L
        show(0, 0)
        assertEquals(0f, view.scrollYForTesting(), 0.5f)
    }
}
