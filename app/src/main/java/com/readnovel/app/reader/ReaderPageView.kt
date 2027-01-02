package com.readnovel.app.reader

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.util.LruCache
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.OverScroller
import androidx.compose.ui.graphics.toArgb
import com.readnovel.app.core.model.ThemePalette
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt

private data class ScrollLocation(
    val ref: ScrollChapterRef,
    val pageIndex: Int,
    val chapterIndex: Int,
    val chapterTop: Float,
)

class ReaderPageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var onPrev: (() -> Unit)? = null
    var onNext: (() -> Unit)? = null
    var onCenterTap: (() -> Unit)? = null
    /** Continuous-scroll mode: the page at the top of the viewport changed (may be in a neighbouring chapter). */
    var onScrollLocation: ((chapterIdx: Int, pageIdx: Int) -> Unit)? = null
    /** Swipe down in paged mode, or swipe left in scroll mode, marks a bookmark. */
    var onBookmarkSwipe: (() -> Unit)? = null
    /** Continuous-scroll mode: auto scroll reached the end of the whole book and stopped. */
    var onAutoScrollEnd: (() -> Unit)? = null

    private var paginated: PaginatedChapter? = null
    private var pageIndex: Int = 0
    private var geometry: PageGeometry? = null
    private var style: ReaderStyle = ReaderStyle()
    private var palette: ThemePalette? = null
    private var headerTitle: String = ""
    private var footerRight: String = ""
    private var clockText: String = ""
    private var bookmarked: Boolean = false
    private var warmth: Float = 0f
    private var highlight: TextHighlight? = null
    private var autoTurnActive: Boolean = false
    private var autoTurnRemainingMs: Long = 0L
    private var autoTurnTotalMs: Long = 0L
    private var batteryPercent: Int = -1
    private var batteryCharging: Boolean = false
    private var scrollMode: Boolean = false
    /** When true (default "旧页滑出"): forward = current page slides out left. When false ("新页覆盖"): next page slides in from the right on top. */
    private var slideOutStyle: Boolean = true

    // Paged cover animation state.
    private var animOld: PaginatedChapter? = null
    private var animOldPage: Int = 0
    private var animOldHeader: String = ""
    private var animOldFooterRight: String = ""
    private var animOldGeometry: PageGeometry? = null
    private var animProgress: Float = 1f
    private var animForward: Boolean = true
    private var animator: ValueAnimator? = null

    // Continuous-scroll state: one tall stream made of the loaded chapters (previous / current / next).
    private var windowChapters: List<ScrollChapterRef> = emptyList()
    private var windowTotalHeight: Int = 0
    private var totalBookChapters: Int = 1
    private var scrollY: Float = 0f
    private var maxScroll: Int = 0
    private var lastJumpToken: Long = -1L
    private var lastReportedChapter: Int = -1
    private var lastReportedPage: Int = -1
    private val scroller = OverScroller(context)
    private var velocityTracker: VelocityTracker? = null
    private var lastTouchY: Float = 0f
    private var dragging: Boolean = false
    private var scrollGestureAxis: Int = 0 // 0 = undecided, 1 = vertical scroll, 2 = horizontal gesture
    private var horizontalBookmarkFired: Boolean = false

    // Continuous auto scroll (scroll mode auto-turn): advances scrollY every frame so the text glides downward.
    private var autoScrollLoopRunning: Boolean = false
    private var autoScrollLastFrameMs: Long = 0L
    private var autoScrollUserTouching: Boolean = false
    private val autoScrollRunnable = object : Runnable {
        override fun run() {
            if (!autoScrollLoopRunning) return
            if (!(scrollMode && autoTurnActive && autoTurnTotalMs > 0L && windowChapters.isNotEmpty())) {
                autoScrollLoopRunning = false
                autoScrollLastFrameMs = 0L
                return
            }
            val now = android.os.SystemClock.uptimeMillis()
            val last = autoScrollLastFrameMs
            autoScrollLastFrameMs = now
            if (last != 0L && !autoScrollUserTouching && !dragging) {
                val dt = (now - last).coerceIn(0L, 64L)
                val slot = slotHeight()
                val pxPerSec = slot.toFloat() * 1000f / autoTurnTotalMs.coerceAtLeast(1000L)
                val delta = pxPerSec * dt / 1000f
                val before = scrollY
                setScrollYFromUser(scrollY + delta)
                if (scrollY >= maxScroll - 0.5f && (before >= maxScroll - 0.5f || (delta > 0f && scrollY > before))) {
                    val lastLoaded = windowChapters.lastOrNull()?.chapterIdx ?: -1
                    if (lastLoaded >= totalBookChapters - 1) {
                        // End of the whole book: stop and tell ViewModel. At a window edge the next chapter is still
                        // loading; just hold here and resume when the window grows.
                        autoScrollLoopRunning = false
                        autoScrollLastFrameMs = 0L
                        removeCallbacks(this)
                        onAutoScrollEnd?.invoke()
                        return
                    }
                }
            }
            postOnAnimation(this)
        }
    }

    // Frame driver for fling / tap glide. We advance the OverScroller ourselves instead of relying on a parent
    // ViewGroup to call computeScroll(), so inertia works inside Compose's AndroidView as well.
    private val scrollFrameRunnable = object : Runnable {
        override fun run() {
            if (!scrollMode || windowChapters.isEmpty()) return
            if (scroller.computeScrollOffset()) {
                val newY = scroller.currY.coerceIn(0, maxScroll).toFloat()
                if (newY != scrollY) {
                    scrollY = newY
                    reportScrollLocation()
                    invalidate()
                }
                postOnAnimation(this)
            }
        }
    }

    private val headerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val imagePaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val placeholderPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val autoTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val autoBarPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pageBgPaint = Paint()
    private val scrimPaint = Paint()
    private val edgeShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val batteryFramePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val batteryFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val scrollBarPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val batteryBoltPath = Path()
    private val rect = RectF()
    private var density = resources.displayMetrics.density

    private val downX = FloatArray(1)
    private val downY = FloatArray(1)
    private var downTime = 0L
    private val touchSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop

    // Gentle deceleration: the page leaves quickly and settles softly instead of stopping abruptly.
    private val pageTurnInterpolator = PathInterpolator(0.22f, 0.61f, 0.36f, 1f)

    fun setPage(
        paginated: PaginatedChapter?,
        pageIndex: Int,
        geometry: PageGeometry,
        style: ReaderStyle,
        palette: ThemePalette,
        headerTitle: String,
        clockText: String,
        percentText: String,
        isBookmarked: Boolean,
        animate: Boolean,
        warmth: Float = 0f,
        highlight: TextHighlight? = null,
        accessibilityPageText: String = "",
        autoTurnActive: Boolean = false,
        autoTurnRemainingMs: Long = 0L,
        autoTurnTotalMs: Long = 0L,
        batteryPercent: Int = -1,
        batteryCharging: Boolean = false,
        readingMode: String = "paged",
        pageTurnStyle: String = "slide",
        scrollChapters: List<ScrollChapterRef> = emptyList(),
        scrollJumpToken: Long = 0L,
        chapterIdx: Int = 0,
        totalChapters: Int = 1,
    ) {
        density = geometry.density
        this.warmth = warmth.coerceIn(0f, 0.3f)
        this.highlight = highlight
        this.autoTurnActive = autoTurnActive && autoTurnTotalMs > 0L
        this.autoTurnRemainingMs = autoTurnRemainingMs.coerceAtLeast(0L)
        this.autoTurnTotalMs = autoTurnTotalMs.coerceAtLeast(0L)
        this.batteryPercent = batteryPercent
        this.batteryCharging = batteryCharging
        this.scrollMode = readingMode == "scroll"
        this.slideOutStyle = pageTurnStyle != "cover"
        highlightPaint.color = palette.accent.copy(alpha = 0.30f).toArgb()
        val oldPaginated = this.paginated
        val oldIndex = this.pageIndex
        val oldGeometry = this.geometry
        val indexChanged = oldPaginated !== paginated || oldIndex != pageIndex
        val sameChapter = oldPaginated != null && paginated != null && oldPaginated === paginated
        val canAnimate = !scrollMode && animate && indexChanged && sameChapter && oldGeometry == geometry && abs(pageIndex - oldIndex) == 1

        if (canAnimate) {
            animator?.cancel()
            animOld = oldPaginated
            animOldPage = oldIndex
            animOldHeader = headerTitle
            animOldFooterRight = footerRight
            animOldGeometry = oldGeometry
            animForward = pageIndex > oldIndex
            animProgress = 0f
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = ANIM_DURATION_MS
                interpolator = pageTurnInterpolator
                addUpdateListener {
                    animProgress = it.animatedValue as Float
                    invalidate()
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        animOld = null
                        animProgress = 1f
                        invalidate()
                    }

                    override fun onAnimationCancel(animation: android.animation.Animator) {
                        animOld = null
                        animProgress = 1f
                    }
                })
                start()
            }
        } else if (indexChanged || oldGeometry != geometry || scrollMode) {
            animator?.cancel()
            animator = null
            animOld = null
            animProgress = 1f
        }

        this.paginated = paginated
        this.pageIndex = pageIndex
        this.geometry = geometry
        this.style = style
        this.palette = palette
        this.headerTitle = headerTitle
        this.clockText = clockText
        this.footerRight = percentText
        this.bookmarked = isBookmarked
        val pageCount = paginated?.pages?.size ?: 0

        headerPaint.textSize = 12f * density
        headerPaint.color = palette.secondary.toArgb()
        footerPaint.textSize = 11.5f * density
        footerPaint.color = palette.secondary.toArgb()
        placeholderPaint.color = palette.text.copy(alpha = 0.08f).toArgb()

        if (scrollMode) {
            applyScrollWindow(scrollChapters, chapterIdx, pageIndex, scrollJumpToken, totalChapters, geometry)
        } else {
            windowChapters = emptyList()
            windowTotalHeight = 0
            maxScroll = 0
            scrollY = 0f
            lastJumpToken = -1L
            lastReportedChapter = -1
            lastReportedPage = -1
            scroller.forceFinished(true)
        }

        val loc = if (scrollMode && windowChapters.isNotEmpty()) locateScroll(scrollY) else null
        val shownPage = loc?.pageIndex ?: pageIndex
        val shownCount = loc?.ref?.paginated?.pages?.size ?: pageCount
        contentDescription = if (paginated != null && shownCount > 0) {
            val battery = if (this.batteryPercent in 0..100) {
                "电量 ${this.batteryPercent}%" + (if (this.batteryCharging) "（充电中）" else "") + "。"
            } else ""
            "第 ${shownPage.coerceIn(0, shownCount - 1) + 1} 页，共 $shownCount 页。" + battery +
                (if (this.autoTurnActive) (if (scrollMode) "自动滚动中。" else "自动翻页中。") else "") + accessibilityPageText.take(1800)
        } else ""
        updateAutoScrollLoop()
        invalidate()
    }

    /** Test-only accessors (same module unit tests). */
    internal fun scrollYForTesting(): Float = scrollY
    internal fun maxScrollForTesting(): Int = maxScroll
    internal fun windowChapterCountForTesting(): Int = windowChapters.size

    private fun updateAutoScrollLoop() {
        val shouldRun = scrollMode && autoTurnActive && autoTurnTotalMs > 0L && windowChapters.isNotEmpty()
        if (shouldRun) {
            if (!autoScrollLoopRunning) {
                autoScrollLoopRunning = true
                autoScrollLastFrameMs = 0L
                removeCallbacks(autoScrollRunnable)
                postOnAnimation(autoScrollRunnable)
            }
        } else if (autoScrollLoopRunning) {
            autoScrollLoopRunning = false
            autoScrollLastFrameMs = 0L
            removeCallbacks(autoScrollRunnable)
        }
    }

    fun clearPage() {
        animator?.cancel()
        animOld = null
        paginated = null
        pageIndex = 0
        windowChapters = emptyList()
        windowTotalHeight = 0
        scrollY = 0f
        maxScroll = 0
        lastJumpToken = -1L
        lastReportedChapter = -1
        lastReportedPage = -1
        autoScrollLoopRunning = false
        autoScrollLastFrameMs = 0L
        autoScrollUserTouching = false
        removeCallbacks(autoScrollRunnable)
        removeCallbacks(scrollFrameRunnable)
        scroller.forceFinished(true)
        invalidate()
    }

    // ----- seamless continuous scroll (window of chapters) -----

    private fun slotHeight(): Int = geometry?.contentHeight?.coerceAtLeast(1) ?: 1

    private fun chapterTopOf(chapterIdx: Int, chapters: List<ScrollChapterRef>, slot: Int): Float {
        var top = 0f
        for (ch in chapters) {
            if (ch.chapterIdx == chapterIdx) return top
            top += ch.paginated.pages.size.coerceAtLeast(1) * slot
        }
        return -1f
    }

    private fun locateIn(chapters: List<ScrollChapterRef>, y: Float, slot: Int): ScrollLocation {
        var top = 0f
        for ((i, ch) in chapters.withIndex()) {
            val pages = ch.paginated.pages.size.coerceAtLeast(1)
            val h = pages * slot
            if (y < top + h || i == chapters.lastIndex) {
                val local = (y - top).coerceAtLeast(0f)
                val page = (local / slot).toInt().coerceIn(0, pages - 1)
                return ScrollLocation(ch, page, i, top)
            }
            top += h
        }
        val ch = chapters.last()
        return ScrollLocation(ch, 0, chapters.lastIndex, 0f)
    }

    private fun locateScroll(y: Float): ScrollLocation? {
        if (windowChapters.isEmpty()) return null
        return locateIn(windowChapters, y, slotHeight())
    }

    /**
     * Replaces the loaded scroll window while keeping the exact visual position (same chapter + pixel offset).
     * When [jumpToken] changes (TOC / search / slider jump, re-layout), the window is anchored to the requested
     * chapter / page instead. This is what lets scrolling stop wherever the reader leaves it.
     */
    private fun applyScrollWindow(
        chapters: List<ScrollChapterRef>,
        activeChapter: Int,
        activePage: Int,
        jumpToken: Long,
        totalChapters: Int,
        geo: PageGeometry,
    ) {
        val slot = geo.contentHeight.coerceAtLeast(1)
        totalBookChapters = totalChapters.coerceAtLeast(1)
        val incoming = chapters.ifEmpty {
            val cur = paginated
            if (cur != null) listOf(ScrollChapterRef(activeChapter, cur, headerTitle)) else emptyList()
        }
        if (incoming.isEmpty()) {
            windowChapters = emptyList()
            windowTotalHeight = 0
            maxScroll = 0
            scrollY = 0f
            lastJumpToken = jumpToken
            return
        }
        val oldChapters = windowChapters
        val tokenChanged = jumpToken != lastJumpToken
        val windowChanged = incoming != oldChapters
        lastJumpToken = jumpToken
        // Ordinary recompositions (clock, battery, page callback) leave the scroll offset and any running fling alone.
        if (!windowChanged && !tokenChanged && oldChapters.isNotEmpty()) return

        val oldTopChapter: Int
        val oldOffsetInChapter: Float
        if (oldChapters.isNotEmpty()) {
            val loc = locateIn(oldChapters, scrollY, slot)
            oldTopChapter = loc.ref.chapterIdx
            oldOffsetInChapter = scrollY - loc.chapterTop
        } else {
            oldTopChapter = -1
            oldOffsetInChapter = 0f
        }
        windowChapters = incoming
        var total = 0
        for (ch in incoming) total += ch.paginated.pages.size.coerceAtLeast(1) * slot
        windowTotalHeight = total
        maxScroll = (total - slot).coerceAtLeast(0)
        val forceAnchor = tokenChanged || oldTopChapter < 0 || incoming.none { it.chapterIdx == oldTopChapter }
        val target = if (forceAnchor) {
            val top = chapterTopOf(activeChapter, incoming, slot)
            if (top >= 0f) top + activePage.coerceAtLeast(0) * slot else 0f
        } else {
            val newTop = chapterTopOf(oldTopChapter, incoming, slot)
            if (newTop >= 0f) newTop + oldOffsetInChapter else 0f
        }
        val oldY = scrollY
        scrollY = target.coerceIn(0f, maxScroll.toFloat())
        if (forceAnchor || kotlin.math.abs(scrollY - oldY) > 0.5f) {
            scroller.forceFinished(true)
            removeCallbacks(scrollFrameRunnable)
        }
        if (forceAnchor || oldChapters.isEmpty()) {
            val loc = locateIn(incoming, scrollY, slot)
            lastReportedChapter = loc.ref.chapterIdx
            lastReportedPage = loc.pageIndex
        }
    }

    /** Tells ViewModel the top-of-viewport location changed. Only fires when chapter or page actually changes. */
    private fun reportScrollLocation() {
        if (!scrollMode) return
        val loc = locateScroll(scrollY) ?: return
        if (loc.ref.chapterIdx == lastReportedChapter && loc.pageIndex == lastReportedPage) return
        lastReportedChapter = loc.ref.chapterIdx
        lastReportedPage = loc.pageIndex
        onScrollLocation?.invoke(loc.ref.chapterIdx, loc.pageIndex)
    }

    private fun setScrollYFromUser(value: Float) {
        val clamped = value.coerceIn(0f, maxScroll.toFloat())
        if (clamped == scrollY) return
        scrollY = clamped
        reportScrollLocation()
        invalidate()
    }

    /** Tap zones: glide to the previous / next page slot in the continuous stream (crosses chapters seamlessly). */
    private fun smoothScrollToGlobalPage(targetPage: Int) {
        val slot = slotHeight()
        val totalPages = (windowTotalHeight / slot).coerceAtLeast(1)
        val targetY = (targetPage.coerceIn(0, totalPages - 1) * slot).coerceIn(0, maxScroll)
        val from = scrollY.roundToInt().coerceIn(0, maxScroll)
        if (from == targetY) return
        scroller.forceFinished(true)
        scroller.startScroll(0, from, 0, targetY - from, SCROLL_ANIM_MS)
        removeCallbacks(scrollFrameRunnable)
        postOnAnimation(scrollFrameRunnable)
        postInvalidateOnAnimation()
    }

    override fun computeScroll() {
        if (!scrollMode) return
        if (scroller.computeScrollOffset()) {
            val newY = scroller.currY.coerceIn(0, maxScroll).toFloat()
            if (newY != scrollY) {
                scrollY = newY
                reportScrollLocation()
                invalidate()
            }
            postInvalidateOnAnimation()
        }
    }

    // ----- drawing -----

    override fun onDraw(canvas: Canvas) {
        val pal = palette ?: return
        canvas.drawColor(pal.bg.toArgb())
        val geo = geometry ?: return
        val pg = paginated
        if (pg == null || pg.pages.isEmpty()) return

        if (scrollMode) {
            drawScrollMode(canvas, pg, geo, style, pal)
        } else {
            val old = animOld
            val oldGeo = animOldGeometry
            if (old != null && oldGeo != null && animProgress < 1f) {
                val p = animProgress.coerceIn(0f, 1f)
                // True when the moving page is leaving the screen, which reveals the static page beneath it.
                val leaving = if (slideOutStyle) animForward else !animForward
                // The page beneath starts dimmed when revealed / while being covered and eases back to normal by the end,
                // so there is no brightness jump on the final frame.
                val dim = if (leaving) (1f - p) else p
                val scrimAlpha = (0.14f * dim * 255f).roundToInt().coerceIn(0, 255)
                // The edge shadow of a page that is sliding off fades to nothing before the animation ends.
                val shadowProgress = p * (if (leaving) kotlin.math.sqrt((1f - p).coerceAtLeast(0f)) else 1f)
                if (slideOutStyle) {
                    // "旧页滑出" — the page being left slides along the reading direction (left for forward).
                    if (animForward) {
                        // Next page (new) waits underneath; current page (old) slides out to the left on top.
                        drawPage(canvas, pg, pageIndex, geo, style, pal, headerTitle, footerRight, clockText, bookmarked, highlight, true)
                        scrimPaint.color = android.graphics.Color.argb(scrimAlpha, 0, 0, 0)
                        canvas.drawRect(0f, 0f, geo.widthPx.toFloat(), geo.heightPx.toFloat(), scrimPaint)
                        val offsetX = -geo.widthPx * p
                        drawEdgeShadow(canvas, offsetX + geo.widthPx, shadowToLeft = false, progress = shadowProgress, widthPx = geo.widthPx, heightPx = geo.heightPx)
                        val save = canvas.save()
                        canvas.translate(offsetX, 0f)
                        drawPage(canvas, old, animOldPage, oldGeo, style, pal, animOldHeader, animOldFooterRight, clockText, false, null, false)
                        canvas.restoreToCount(save)
                    } else {
                        // Current page (old) waits underneath; previous page (new) slides in from the left on top.
                        drawPage(canvas, old, animOldPage, oldGeo, style, pal, animOldHeader, animOldFooterRight, clockText, false, null, false)
                        scrimPaint.color = android.graphics.Color.argb(scrimAlpha, 0, 0, 0)
                        canvas.drawRect(0f, 0f, geo.widthPx.toFloat(), geo.heightPx.toFloat(), scrimPaint)
                        val offsetX = -geo.widthPx * (1f - p)
                        drawEdgeShadow(canvas, offsetX + geo.widthPx, shadowToLeft = false, progress = shadowProgress, widthPx = geo.widthPx, heightPx = geo.heightPx)
                        val save = canvas.save()
                        canvas.translate(offsetX, 0f)
                        drawPage(canvas, pg, pageIndex, geo, style, pal, headerTitle, footerRight, clockText, bookmarked, highlight, true)
                        canvas.restoreToCount(save)
                    }
                } else {
                    // "新页覆盖" — the incoming page is on top, sliding in from the right.
                    if (animForward) {
                        drawPage(canvas, old, animOldPage, oldGeo, style, pal, animOldHeader, animOldFooterRight, clockText, false, null, false)
                        scrimPaint.color = android.graphics.Color.argb(scrimAlpha, 0, 0, 0)
                        canvas.drawRect(0f, 0f, geo.widthPx.toFloat(), geo.heightPx.toFloat(), scrimPaint)
                        val offsetX = geo.widthPx * (1f - p)
                        drawEdgeShadow(canvas, offsetX, shadowToLeft = true, progress = shadowProgress, widthPx = geo.widthPx, heightPx = geo.heightPx)
                        val save = canvas.save()
                        canvas.translate(offsetX, 0f)
                        drawPage(canvas, pg, pageIndex, geo, style, pal, headerTitle, footerRight, clockText, bookmarked, highlight, true)
                        canvas.restoreToCount(save)
                    } else {
                        drawPage(canvas, pg, pageIndex, geo, style, pal, headerTitle, footerRight, clockText, bookmarked, highlight, true)
                        scrimPaint.color = android.graphics.Color.argb(scrimAlpha, 0, 0, 0)
                        canvas.drawRect(0f, 0f, geo.widthPx.toFloat(), geo.heightPx.toFloat(), scrimPaint)
                        val offsetX = geo.widthPx * p
                        drawEdgeShadow(canvas, offsetX, shadowToLeft = true, progress = shadowProgress, widthPx = geo.widthPx, heightPx = geo.heightPx)
                        val save = canvas.save()
                        canvas.translate(offsetX, 0f)
                        drawPage(canvas, old, animOldPage, oldGeo, style, pal, animOldHeader, animOldFooterRight, clockText, false, null, false)
                        canvas.restoreToCount(save)
                    }
                }
            } else {
                drawPage(canvas, pg, pageIndex, geo, style, pal, headerTitle, footerRight, clockText, bookmarked, highlight, true)
            }
        }
        if (warmth > 0f) {
            canvas.drawColor(android.graphics.Color.argb((warmth * 255f).roundToInt(), 255, 171, 64))
        }
    }

    /** Seamless vertical reading: every loaded chapter's pages are stacked into one tall continuous column. */
    private fun drawScrollMode(canvas: Canvas, pg: PaginatedChapter, geo: PageGeometry, style: ReaderStyle, pal: ThemePalette) {
        val chapters = windowChapters
        if (chapters.isEmpty()) return
        val slot = geo.contentHeight.coerceAtLeast(1)
        pageBgPaint.color = pal.bg.toArgb()
        canvas.drawRect(0f, 0f, geo.widthPx.toFloat(), geo.heightPx.toFloat(), pageBgPaint)
        val y = scrollY.coerceIn(0f, maxScroll.toFloat())
        val right = (geo.contentLeft + geo.contentWidth).toFloat()

        val save = canvas.save()
        canvas.clipRect(geo.contentLeft.toFloat(), geo.contentTop.toFloat(), right, (geo.contentTop + geo.contentHeight).toFloat())
        canvas.translate(geo.contentLeft.toFloat(), geo.contentTop.toFloat())
        var top = 0f
        for (ch in chapters) {
            val pages = ch.paginated.pages.size.coerceAtLeast(1)
            val h = pages * slot
            if (top + h > y && top < y + slot) {
                val hl = highlight?.takeIf { it.chapterIdx == ch.chapterIdx }
                drawScrollColumn(canvas, ch.paginated, geo, pal, top - y, hl)
            }
            top += h
            if (top >= y + slot) break
        }
        canvas.restoreToCount(save)

        val loc = locateIn(chapters, y, slot)
        drawHeader(canvas, geo, pal, loc.ref.title, clockText, isCurrentPage = true)
        drawFooter(canvas, loc.ref.paginated, loc.pageIndex, geo, pal, footerRight, bookmarked)
        drawAutoBar(canvas, geo, pal, isCurrentPage = true)

        // Slim scroll indicator over the whole loaded stream.
        if (windowTotalHeight > slot) {
            val contentTop = geo.contentTop.toFloat()
            val contentH = geo.contentHeight.toFloat()
            val thumbH = (contentH * contentH / windowTotalHeight.toFloat()).coerceAtLeast(24f * density).coerceAtMost(contentH)
            val travel = (contentH - thumbH).coerceAtLeast(0f)
            val ratio = if (maxScroll > 0) (y / maxScroll.toFloat()).coerceIn(0f, 1f) else 0f
            val thumbTop = contentTop + travel * ratio
            val w = 2.5f * density
            val left = geo.widthPx - 4.5f * density
            scrollBarPaint.color = pal.secondary.copy(alpha = 0.38f).toArgb()
            rect.set(left, thumbTop, left + w, thumbTop + thumbH)
            canvas.drawRoundRect(rect, w / 2f, w / 2f, scrollBarPaint)
        }
    }

    /** Draws the visible pages of one chapter column shifted vertically by [offsetY] (content coordinates). */
    private fun drawScrollColumn(
        canvas: Canvas,
        pg: PaginatedChapter,
        geo: PageGeometry,
        pal: ThemePalette,
        offsetY: Float,
        hl: TextHighlight?,
    ) {
        if (pg.pages.isEmpty()) return
        val slot = geo.contentHeight.coerceAtLeast(1)
        val first = ((-offsetY) / slot).toInt().coerceIn(0, pg.pages.size - 1)
        val last = ((-offsetY + slot - 1f) / slot).toInt().coerceIn(first, pg.pages.size - 1)
        for (i in first..last) {
            val cs = canvas.save()
            canvas.translate(0f, i * slot + offsetY)
            drawPageBody(canvas, pg, pg.pages[i], geo, pal, hl)
            canvas.restoreToCount(cs)
        }
    }

    /**
     * Soft gradient cast by the edge of the moving page onto the static page underneath.
     * [edgeX] is the vertical edge of the moving page that faces the uncovered area.
     * [shadowToLeft] = true for a shadow extending to the left of [edgeX], false for one extending to the right.
     */
    private fun drawEdgeShadow(canvas: Canvas, edgeX: Float, shadowToLeft: Boolean, progress: Float, widthPx: Int, heightPx: Int) {
        val shadowW = 18f * density
        val strength = 0.34f * progress.coerceIn(0f, 1f)
        val mid = android.graphics.Color.argb((strength * 0.42f * 255f).roundToInt(), 0, 0, 0)
        val edge = android.graphics.Color.argb((strength * 255f).roundToInt(), 0, 0, 0)
        if (shadowToLeft) {
            val end = edgeX.coerceAtMost(widthPx.toFloat())
            val start = (end - shadowW).coerceAtLeast(0f)
            if (end - start < 0.5f) return
            edgeShadowPaint.shader = LinearGradient(start, 0f, end, 0f, intArrayOf(0x00000000, mid, edge), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            canvas.drawRect(start, 0f, end, heightPx.toFloat(), edgeShadowPaint)
        } else {
            val start = edgeX.coerceAtLeast(0f)
            val end = (start + shadowW).coerceAtMost(widthPx.toFloat())
            if (end - start < 0.5f) return
            edgeShadowPaint.shader = LinearGradient(start, 0f, end, 0f, intArrayOf(edge, mid, 0x00000000), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
            canvas.drawRect(start, 0f, end, heightPx.toFloat(), edgeShadowPaint)
        }
        edgeShadowPaint.shader = null
    }

    /** Draws a small battery glyph; fill level reflects [percent], a bolt overlays it while charging. */
    private fun drawBatteryIcon(canvas: Canvas, x: Float, top: Float, w: Float, h: Float, color: Int, percent: Int, charging: Boolean) {
        val stroke = 1.15f * density
        val bodyW = w - 2.2f * density
        batteryFramePaint.style = Paint.Style.STROKE
        batteryFramePaint.strokeWidth = stroke
        batteryFramePaint.color = color
        rect.set(x + stroke / 2f, top + stroke / 2f, x + bodyW - stroke / 2f, top + h - stroke / 2f)
        canvas.drawRoundRect(rect, 2f * density, 2f * density, batteryFramePaint)
        // Terminal cap on the right.
        batteryFillPaint.color = color
        rect.set(x + bodyW + 0.3f * density, top + h * 0.3f, x + w, top + h * 0.7f)
        canvas.drawRoundRect(rect, 0.9f * density, 0.9f * density, batteryFillPaint)
        // Charge level.
        val inset = stroke + 1.2f * density
        val maxFillW = bodyW - inset * 2f
        val fillW = maxFillW * percent.coerceIn(0, 100) / 100f
        if (fillW > 0.6f) {
            batteryFillPaint.color = if (charging) (color and 0x00FFFFFF) or (0x59000000) else color
            rect.set(x + inset, top + inset, x + inset + maxOf(fillW, 1.5f * density), top + h - inset)
            canvas.drawRoundRect(rect, 0.8f * density, 0.8f * density, batteryFillPaint)
        }
        if (charging) {
            val cx = x + stroke + (bodyW - stroke * 2f) * 0.5f
            val cy = top + h * 0.5f
            val bw = bodyW * 0.3f
            val bh = h * 0.38f
            batteryBoltPath.reset()
            batteryBoltPath.moveTo(cx + bw * 0.15f, cy - bh)
            batteryBoltPath.lineTo(cx - bw * 0.6f, cy + bh * 0.1f)
            batteryBoltPath.lineTo(cx - bw * 0.05f, cy + bh * 0.1f)
            batteryBoltPath.lineTo(cx - bw * 0.2f, cy + bh)
            batteryBoltPath.lineTo(cx + bw * 0.6f, cy - bh * 0.12f)
            batteryBoltPath.lineTo(cx + bw * 0.05f, cy - bh * 0.12f)
            batteryBoltPath.close()
            batteryFillPaint.color = color
            canvas.drawPath(batteryBoltPath, batteryFillPaint)
        }
    }

    private fun headerRightColor(pal: ThemePalette, autoActive: Boolean): Int = when {
        autoActive -> pal.accent.toArgb()
        batteryPercent in 0..15 && !batteryCharging -> LOW_BATTERY_COLOR
        batteryPercent in 0..100 && batteryCharging -> pal.accent.toArgb()
        else -> pal.secondary.toArgb()
    }

    /** Fixed header: chapter title on the left; clock / auto-turn label, battery glyph and percent on the right. */
    private fun drawHeader(canvas: Canvas, geo: PageGeometry, pal: ThemePalette, header: String, clock: String, isCurrentPage: Boolean) {
        val right = (geo.contentLeft + geo.contentWidth).toFloat()
        val autoActive = isCurrentPage && autoTurnActive && autoTurnTotalMs > 0L
        val rightLabel = when {
            autoActive && scrollMode -> "自动滚动中"
            autoActive -> "自动翻页 ${((autoTurnRemainingMs + 999L) / 1000L)}s"
            else -> clock
        }
        val rightColor = headerRightColor(pal, autoActive)
        headerPaint.color = rightColor
        val rightLabelW = headerPaint.measureText(rightLabel)
        canvas.drawText(rightLabel, right - rightLabelW, geo.headerBaselinePx, headerPaint)
        var rightStart = right - rightLabelW
        if (batteryPercent in 0..100) {
            val pctText = "$batteryPercent%"
            headerPaint.color = rightColor
            val pctW = headerPaint.measureText(pctText)
            val pctX = rightStart - 9f * density - pctW
            canvas.drawText(pctText, pctX, geo.headerBaselinePx, headerPaint)
            val iconW = 17f * density
            val iconH = 8.6f * density
            val iconX = pctX - 4f * density - iconW
            drawBatteryIcon(canvas, iconX, geo.headerBaselinePx - iconH - 1.2f * density, iconW, iconH, rightColor, batteryPercent, batteryCharging)
            rightStart = iconX
        }
        val titleAvail = rightStart - 8f * density - geo.contentLeft.toFloat()
        if (header.isNotEmpty() && titleAvail > 10f) {
            headerPaint.color = pal.secondary.toArgb()
            val shown = TextUtils.ellipsize(header, headerPaint, titleAvail, TextUtils.TruncateAt.END)
            canvas.drawText(shown.toString(), geo.contentLeft.toFloat(), geo.headerBaselinePx, headerPaint)
        }
        headerPaint.color = pal.secondary.toArgb()
    }

    private fun drawFooter(canvas: Canvas, pg: PaginatedChapter, index: Int, geo: PageGeometry, pal: ThemePalette, percentText: String, marked: Boolean) {
        val right = (geo.contentLeft + geo.contentWidth).toFloat()
        footerPaint.color = pal.secondary.toArgb()
        var leftTextX = geo.contentLeft.toFloat()
        if (marked) {
            val r = 2.6f * density
            val cy = geo.footerBaselinePx - 3.6f * density
            canvas.drawCircle(leftTextX + r, cy, r, markerPaint.apply { color = pal.accent.toArgb() })
            leftTextX += 9f * density
        }
        val safeIndex = index.coerceIn(0, (pg.pages.size - 1).coerceAtLeast(0))
        canvas.drawText("第 ${safeIndex + 1} / ${pg.pages.size} 页", leftTextX, geo.footerBaselinePx, footerPaint)
        canvas.drawText(percentText, right - footerPaint.measureText(percentText), geo.footerBaselinePx, footerPaint)
    }

    /** Thin countdown bar along the very bottom edge while automatic page turning is active. */
    private fun drawAutoBar(canvas: Canvas, geo: PageGeometry, pal: ThemePalette, isCurrentPage: Boolean) {
        if (!(isCurrentPage && autoTurnActive && autoTurnTotalMs > 0L)) return
        val barH = 2.5f * density
        val top = geo.heightPx - barH
        autoTrackPaint.color = pal.secondary.copy(alpha = 0.18f).toArgb()
        autoBarPaint.color = pal.accent.toArgb()
        canvas.drawRect(0f, top, geo.widthPx.toFloat(), geo.heightPx.toFloat(), autoTrackPaint)
        val fraction = (autoTurnRemainingMs.toFloat() / autoTurnTotalMs.toFloat()).coerceIn(0f, 1f)
        canvas.drawRect(0f, top, geo.widthPx * fraction, geo.heightPx.toFloat(), autoBarPaint)
    }

    /** Draws one whole paged screen: own background rectangle, header, footer, body and auto-turn bar. */
    private fun drawPage(
        canvas: Canvas,
        pg: PaginatedChapter,
        index: Int,
        geo: PageGeometry,
        @Suppress("UNUSED_PARAMETER") style: ReaderStyle,
        pal: ThemePalette,
        header: String,
        percentText: String,
        clock: String,
        marked: Boolean,
        hl: TextHighlight?,
        isCurrentPage: Boolean,
    ) {
        if (pg.pages.isEmpty()) return
        val page = pg.pages[index.coerceIn(0, pg.pages.size - 1)]
        // Fill only this page's own rectangle so a translated page never erases the page beneath it.
        pageBgPaint.color = pal.bg.toArgb()
        canvas.drawRect(0f, 0f, geo.widthPx.toFloat(), geo.heightPx.toFloat(), pageBgPaint)
        val right = (geo.contentLeft + geo.contentWidth).toFloat()
        drawHeader(canvas, geo, pal, header, clock, isCurrentPage)
        drawFooter(canvas, pg, index, geo, pal, percentText, marked)
        val save = canvas.save()
        canvas.clipRect(geo.contentLeft.toFloat(), geo.contentTop.toFloat(), right, (geo.contentTop + geo.contentHeight).toFloat())
        canvas.translate(geo.contentLeft.toFloat(), geo.contentTop.toFloat())
        drawPageBody(canvas, pg, page, geo, pal, hl)
        canvas.restoreToCount(save)
        drawAutoBar(canvas, geo, pal, isCurrentPage)
    }

    /** Draws one page's items with the canvas origin translated to the page's content top-left. */
    private fun drawPageBody(canvas: Canvas, pg: PaginatedChapter, page: PageSlice, geo: PageGeometry, pal: ThemePalette, hl: TextHighlight?) {
        for (item in page.items) {
            val layout = item.layout
            if (layout != null) {
                val cs = canvas.save()
                canvas.clipRect(0f, item.y.toFloat(), geo.contentWidth.toFloat(), (item.y + item.height + 1).toFloat())
                val dy = (item.y - layout.getLineTop(item.startLine)).toFloat()
                canvas.translate(0f, dy)
                if (hl != null && hl.chapterIdx == pg.chapterIdx) {
                    // Highlight the part of [hl.start, hl.end) that falls into this page item, behind the glyphs.
                    val blockStart = item.charStart - layout.getLineStart(item.startLine)
                    val localStart = (hl.start - blockStart).coerceIn(0, layout.text.length)
                    val localEnd = (hl.end - blockStart).coerceIn(0, layout.text.length)
                    if (localEnd > localStart) {
                        val firstLine = layout.getLineForOffset(localStart)
                        val lastLine = layout.getLineForOffset((localEnd - 1).coerceAtLeast(localStart))
                        for (line in firstLine..lastLine) {
                            if (line < item.startLine || line >= item.endLine) continue
                            val lineStart = layout.getLineStart(line)
                            val lineEnd = layout.getLineEnd(line)
                            val x1 = when {
                                localStart <= lineStart -> layout.getLineLeft(line)
                                localStart >= lineEnd -> layout.getLineRight(line)
                                else -> layout.getPrimaryHorizontal(localStart)
                            }
                            val x2 = when {
                                localEnd <= lineStart -> layout.getLineLeft(line)
                                localEnd >= lineEnd -> layout.getLineRight(line)
                                else -> layout.getPrimaryHorizontal(localEnd)
                            }
                            canvas.drawRect(kotlin.math.min(x1, x2), layout.getLineTop(line).toFloat(), kotlin.math.max(x1, x2), layout.getLineBottom(line).toFloat(), highlightPaint)
                        }
                    }
                }
                layout.draw(canvas)
                canvas.restoreToCount(cs)
            } else {
                val img = item.image ?: continue
                val left = when (img.align) {
                    1 -> ((geo.contentWidth - img.dstWidth) / 2f)
                    2 -> (geo.contentWidth - img.dstWidth).toFloat()
                    else -> 0f
                }
                rect.set(left, item.y.toFloat(), left + img.dstWidth, (item.y + img.dstHeight).toFloat())
                val key = imageKey(img)
                val bmp = imageCache.get(key)
                if (bmp != null) {
                    canvas.drawBitmap(bmp, null, rect, imagePaint)
                } else {
                    canvas.drawRoundRect(rect, 6f * density, 6f * density, placeholderPaint)
                    enqueueImage(img)
                }
            }
        }
    }

    // ----- touch handling -----

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (scrollMode) return handleScrollTouch(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX[0] = event.x
                downY[0] = event.y
                downTime = System.currentTimeMillis()
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (paginated == null) return true
                val dx = event.x - downX[0]
                val dy = event.y - downY[0]
                val absDx = abs(dx)
                val absDy = abs(dy)
                val dt = System.currentTimeMillis() - downTime
                val swipeSlop = touchSlop * 2
                if (absDx > swipeSlop && absDx > absDy) {
                    // Horizontal swipe (paged mode): left = next page, right = previous page.
                    if (dx < 0) onNext?.invoke() else onPrev?.invoke()
                    performClick()
                    return true
                }
                if (absDy > swipeSlop && absDy > absDx) {
                    // Vertical swipe (paged mode): swipe down marks a bookmark; swipe up is ignored.
                    if (dy > 0) onBookmarkSwipe?.invoke()
                    performClick()
                    return true
                }
                if (absDx < touchSlop && absDy < touchSlop && dt < 400) {
                    val w = width.toFloat().coerceAtLeast(1f)
                    when {
                        event.x < w * 0.28f -> onPrev?.invoke()
                        event.x > w * 0.72f -> onNext?.invoke()
                        else -> onCenterTap?.invoke()
                    }
                    performClick()
                    return true
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> return true
        }
        return super.onTouchEvent(event)
    }

    private fun handleScrollTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                scroller.forceFinished(true)
                removeCallbacks(scrollFrameRunnable)
                downX[0] = event.x
                downY[0] = event.y
                downTime = System.currentTimeMillis()
                lastTouchY = event.y
                dragging = false
                scrollGestureAxis = 0
                horizontalBookmarkFired = false
                // Continuous auto scroll pauses while the finger is down and resumes after release.
                autoScrollUserTouching = true
                autoScrollLastFrameMs = 0L
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().also { it.addMovement(event) }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(event)
                if (windowChapters.isEmpty()) return true
                val y = event.y
                val totalDx = event.x - downX[0]
                val totalDy = y - downY[0]
                if (scrollGestureAxis == 0 && (abs(totalDx) > touchSlop || abs(totalDy) > touchSlop)) {
                    // Decide the gesture axis once: clearly horizontal motion is a bookmark swipe, not a scroll.
                    scrollGestureAxis = if (abs(totalDx) > abs(totalDy) * 1.25f) 2 else 1
                }
                if (scrollGestureAxis == 2) {
                    lastTouchY = y
                    if (!horizontalBookmarkFired && totalDx < -BOOKMARK_SWIPE_DP * density) {
                        horizontalBookmarkFired = true
                        onBookmarkSwipe?.invoke()
                    }
                    return true
                }
                if (!dragging && (abs(totalDx) > touchSlop || abs(totalDy) > touchSlop)) dragging = true
                if (!dragging) return true
                val dy = lastTouchY - y // > 0 when the finger moves up (revealing later content)
                lastTouchY = y
                setScrollYFromUser(scrollY + dy)
                return true
            }
            MotionEvent.ACTION_UP -> {
                autoScrollUserTouching = false
                autoScrollLastFrameMs = 0L
                val vt = velocityTracker
                var vy = 0f
                if (vt != null) {
                    vt.addMovement(event)
                    vt.computeCurrentVelocity(1000)
                    vy = vt.yVelocity
                    vt.recycle()
                    velocityTracker = null
                }
                if (windowChapters.isEmpty()) return true
                if (dragging) {
                    if (abs(vy) > FLING_MIN_VELOCITY) {
                        val from = scrollY.roundToInt().coerceIn(0, maxScroll)
                        scroller.fling(0, from, 0, (-vy).roundToInt(), 0, 0, 0, maxScroll)
                        removeCallbacks(scrollFrameRunnable)
                        postOnAnimation(scrollFrameRunnable)
                        postInvalidateOnAnimation()
                    }
                    return true
                }
                // Tap zones: glide one page up / down within the continuous stream; centre opens the menu.
                val dt = System.currentTimeMillis() - downTime
                val dx = event.x - downX[0]
                val dy = event.y - downY[0]
                if (abs(dx) < touchSlop && abs(dy) < touchSlop && dt < 400) {
                    val slot = slotHeight()
                    val pageGlobal = (scrollY / slot).toInt().coerceAtLeast(0)
                    val w = width.toFloat().coerceAtLeast(1f)
                    when {
                        event.x < w * 0.28f -> {
                            val target = if (scrollY - pageGlobal * slot > 1f) pageGlobal else pageGlobal - 1
                            smoothScrollToGlobalPage(target)
                        }
                        event.x > w * 0.72f -> smoothScrollToGlobalPage(pageGlobal + 1)
                        else -> onCenterTap?.invoke()
                    }
                    performClick()
                    return true
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                velocityTracker?.recycle()
                velocityTracker = null
                dragging = false
                scrollGestureAxis = 0
                autoScrollUserTouching = false
                autoScrollLastFrameMs = 0L
                return true
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun imageKey(img: PageImage): String = "${img.file.absolutePath}@${img.dstWidth}x${img.dstHeight}"

    private fun enqueueImage(img: PageImage) {
        val key = imageKey(img)
        synchronized(pendingImages) {
            if (!pendingImages.add(key)) return
        }
        imageExecutor.execute {
            var bmp: Bitmap? = null
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(img.file.absolutePath, bounds)
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= img.dstWidth && bounds.outHeight / (sample * 2) >= img.dstHeight) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                bmp = BitmapFactory.decodeFile(img.file.absolutePath, opts)
            } catch (_: Exception) {
                bmp = null
            }
            synchronized(pendingImages) { pendingImages.remove(key) }
            if (bmp != null) {
                imageCache.put(key, bmp)
                postInvalidateOnAnimation()
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (scrollMode && autoTurnActive && autoTurnTotalMs > 0L && windowChapters.isNotEmpty() && !autoScrollLoopRunning) {
            autoScrollLoopRunning = true
            autoScrollLastFrameMs = 0L
            removeCallbacks(autoScrollRunnable)
            postOnAnimation(autoScrollRunnable)
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        autoScrollLoopRunning = false
        autoScrollLastFrameMs = 0L
        removeCallbacks(autoScrollRunnable)
        removeCallbacks(scrollFrameRunnable)
        velocityTracker?.recycle()
        velocityTracker = null
        scroller.forceFinished(true)
        super.onDetachedFromWindow()
    }

    companion object {
        private const val ANIM_DURATION_MS = 280L
        private const val SCROLL_ANIM_MS = 280
        /** Horizontal travel (dp) to the left before the scroll-mode bookmark gesture fires. */
        private const val BOOKMARK_SWIPE_DP = 40f
        private const val LOW_BATTERY_COLOR = 0xFFB3261E.toInt()
        private const val FLING_MIN_VELOCITY = 600f

        private val imageExecutor = Executors.newFixedThreadPool(2) { r ->
            Thread(r, "readnovel-image").apply { isDaemon = true }
        }

        private val pendingImages = HashSet<String>()

        private val imageCache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
            override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount.coerceAtLeast(1)
        }
    }
}
