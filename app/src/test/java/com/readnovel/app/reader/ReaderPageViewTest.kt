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
    fun scrollModeManualChapterPanelsAndSwipeLeftBookmark() {
        val palette = Palettes.byId("paper")
        val geo = PageGeometryFactory.compute(width, height, 2f, 20f, 16f)
        val style = ReaderStyle()
        val layout = PaginationEngine.paginate(0, longChapter(), File("."), geo, style, 38f)
        val pages = layout.pages.size
        assertTrue("expected multiple pages, got $pages", pages >= 2)
        val slot = geo.contentHeight
        val panelH = (84f * geo.density).roundToInt()
        val (view, canvas) = newView()
        var startCount = 0
        var endCount = 0
        var bookmarkCount = 0
        val reportedPages = ArrayList<Int>()
        view.onScrollPage = { reportedPages.add(it) }
        view.onScrollStart = { startCount++ }
        view.onScrollEnd = { endCount++ }
        view.onBookmarkSwipe = { bookmarkCount++ }
        // Middle chapter: both the leading "上一章" panel and trailing "下一章" panel exist.
        view.setPage(
            paginated = layout, pageIndex = 0, geometry = geo, style = style, palette = palette,
            headerTitle = "第二章", clockText = "12:00", percentText = "1%", isBookmarked = false,
            animate = false, batteryPercent = 80, readingMode = "scroll", pageTurnStyle = "slide",
            hasPrevChapter = true, hasNextChapter = true,
        )
        view.draw(canvas)

        // Swiping left marks a bookmark once per gesture; swiping right does nothing.
        dragHorizontal(view, 650f, 150f)
        assertEquals(1, bookmarkCount)
        dragHorizontal(view, 150f, 650f)
        assertEquals(1, bookmarkCount)
        assertEquals("horizontal swipes never switch chapters", 0, startCount + endCount)

        // Pulling down at the top only reveals the "上一章" panel; it never switches chapters or adds bookmarks.
        drag(view, 360f, 300f, 620f, steps = 6)
        view.draw(canvas)
        assertEquals(0, startCount)
        assertEquals(0, endCount)
        assertEquals(1, bookmarkCount)

        // Tapping the revealed "上一章" button triggers the manual previous-chapter request.
        val centerX = geo.contentLeft + geo.contentWidth / 2f
        val topButtonY = geo.contentTop + panelH / 2f
        tap(view, centerX, topButtonY)
        assertEquals(1, startCount)
        assertEquals(0, endCount)

        // Scroll all the way to the bottom: the "下一章" panel is revealed, but nothing fires by itself.
        repeat(40) {
            drag(view, 360f, height - 40f, 40f, steps = 12, stepMs = 40L)
        }
        view.draw(canvas)
        assertEquals("reaching the end of a chapter must not request the next chapter", 0, endCount)
        assertEquals(1, startCount)
        assertEquals("vertical gestures never fire the bookmark gesture", 1, bookmarkCount)
        assertTrue("scrolling should report page changes", reportedPages.isNotEmpty())

        // Tapping the "下一章" button is what finally requests the next chapter.
        val bottomButtonY = geo.contentTop + slot - panelH / 2f
        tap(view, centerX, bottomButtonY)
        assertEquals(1, endCount)
        assertEquals(1, startCount)
    }

    @Test
    fun scrollModeChapterTransitionsAnimateAcrossChapterBoundaries() {
        val palette = Palettes.byId("paper")
        val geo = PageGeometryFactory.compute(width, height, 2f, 20f, 16f)
        val style = ReaderStyle()
        val first = PaginationEngine.paginate(0, longChapter(), File("."), geo, style, 38f)
        val second = PaginationEngine.paginate(1, longChapter(), File("."), geo, style, 38f)
        assertTrue(first.pages.size >= 2 && second.pages.size >= 2)
        val (view, canvas) = newView()
        var nextRequests = 0
        var prevRequests = 0
        view.onNext = { nextRequests++ }
        view.onPrev = { prevRequests++ }

        fun show(pg: PaginatedChapter, page: Int, chapter: Int, transition: Int) {
            view.setPage(
                paginated = pg, pageIndex = page, geometry = geo, style = style, palette = palette,
                headerTitle = if (chapter == 0) "第一章" else "第二章", clockText = "12:00", percentText = "1%",
                isBookmarked = false, animate = false, batteryPercent = 80,
                readingMode = "scroll", pageTurnStyle = "slide", chapterTransition = transition,
                hasPrevChapter = chapter > 0, hasNextChapter = chapter == 0,
            )
        }

        // Chapter 1 at its last page, ready to continue into chapter 2.
        show(first, first.pages.size - 1, 0, 0)
        view.draw(canvas)
        assertTrue(view.contentDescription.startsWith("第 ${first.pages.size} 页"))

        // Forward transition: old chapter slides out above while chapter 2 enters from below.
        show(second, 0, 1, 1)
        view.draw(canvas)
        assertTrue("transition must show chapter 2 page 1", view.contentDescription.startsWith("第 1 页"))
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(150))
        view.draw(canvas)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
        view.draw(canvas)
        assertTrue(view.contentDescription.startsWith("第 1 页"))

        // Backward transition: chapter 1 re-enters from above and lands on its last page.
        show(first, first.pages.size - 1, 0, -1)
        view.draw(canvas)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(150))
        view.draw(canvas)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
        view.draw(canvas)
        assertTrue(
            "backward transition must land on chapter 1's last page",
            view.contentDescription.startsWith("第 ${first.pages.size} 页"),
        )

        // A non-chapter relayout (same chapter, new PaginatedChapter) skips the transition and goes straight there.
        val relayout = PaginationEngine.paginate(0, longChapter(), File("."), geo, style, 38f)
        show(relayout, 0, 0, 0)
        view.draw(canvas)
        assertTrue(view.contentDescription.startsWith("第 1 页"))
        assertEquals(0, nextRequests + prevRequests)
    }
}
