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

class ReaderPageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var onPrev: (() -> Unit)? = null
    var onNext: (() -> Unit)? = null
    var onCenterTap: (() -> Unit)? = null
    /** Continuous-scroll mode only: the page at the top of the viewport changed due to user scrolling. */
    var onScrollPage: ((Int) -> Unit)? = null
    /** Continuous-scroll mode only: the user tapped the "下一章" button at the end of the chapter. */
    var onScrollEnd: (() -> Unit)? = null
    /** Continuous-scroll mode only: the user tapped the "上一章" button at the top of the chapter. */
    var onScrollStart: (() -> Unit)? = null
    /** Swipe down in paged mode, or swipe left in scroll mode, marks a bookmark. */
    var onBookmarkSwipe: (() -> Unit)? = null
    /** Continuous-scroll mode only: auto scroll reached the end of the chapter and stopped (never jumps chapters). */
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

    // Continuous-scroll state.
    private var scrollY: Float = 0f
    /** Bottom limit of the scroll range, including the trailing "下一章" panel when there is a next chapter. */
    private var maxScroll: Int = 0
    /** Top limit of the scroll range: negative when the leading "上一章" panel can be revealed. */
    private var minScroll: Int = 0
    /** Scroll limit of the pages alone (last page top). */
    private var contentMaxScroll: Int = 0
    private var topPad: Int = 0
    private var bottomPad: Int = 0
    private var hasPrevChapter: Boolean = false
    private var hasNextChapter: Boolean = false
    private var currentScrollPage: Int = 0
    private var scrollPaginated: PaginatedChapter? = null
    private var scrollGeometry: PageGeometry? = null
    private var scrollAnimTargetPage: Int? = null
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
            if (!(scrollMode && autoTurnActive && autoTurnTotalMs > 0L && paginated != null)) {
                autoScrollLoopRunning = false
                autoScrollLastFrameMs = 0L
                return
            }
            val now = android.os.SystemClock.uptimeMillis()
            val last = autoScrollLastFrameMs
            autoScrollLastFrameMs = now
            if (last != 0L && !transActive && !autoScrollUserTouching && !dragging) {
                val dt = (now - last).coerceIn(0L, 64L)
                val slot = geometry?.contentHeight?.coerceAtLeast(1) ?: 1
                val pxPerSec = slot.toFloat() * 1000f / autoTurnTotalMs.coerceAtLeast(1000L)
                val delta = pxPerSec * dt / 1000f
                val before = scrollY
                setScrollYFromUser(scrollY + delta)
                if (scrollY >= maxScroll - 0.5f && (before >= maxScroll - 0.5f || (delta > 0f && scrollY > before))) {
                    // End of the chapter (or the "下一章" panel): stop here, never cross chapters automatically.
                    autoScrollLoopRunning = false
                    autoScrollLastFrameMs = 0L
                    removeCallbacks(this)
                    onAutoScrollEnd?.invoke()
                    return
                }
            }
            postOnAnimation(this)
        }
    }

    // Scroll-mode chapter-to-chapter transitions: the old chapter and the new chapter slide together as one
    // continuous vertical column, instead of the new chapter popping in.
    private var transActive: Boolean = false
    private var transForward: Boolean = true
    private var transProgress: Float = 1f
    private var transOldPaginated: PaginatedChapter? = null
    private var transOldMax: Int = 0
    private var transOldContentMax: Int = 0
    private var transOldTopPad: Int = 0
    private var transOldBottomPad: Int = 0
    private var transOldScrollY: Float = 0f
    private var transAnimator: ValueAnimator? = null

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
    private val panelTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    private val panelBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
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
        chapterTransition: Int = 0,
        hasPrevChapter: Boolean = false,
        hasNextChapter: Boolean = false,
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
        this.hasPrevChapter = hasPrevChapter
        this.hasNextChapter = hasNextChapter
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
            syncScroll(paginated, pageIndex, geometry, chapterTransition)
        } else {
            cancelScrollTransition()
            scrollPaginated = null
            scrollGeometry = null
            scrollAnimTargetPage = null
            scroller.forceFinished(true)
        }

        val shownPage = if (scrollMode && paginated != null && pageCount > 0) currentScrollPage else pageIndex
        contentDescription = if (paginated != null && pageCount > 0) {
            val battery = if (this.batteryPercent in 0..100) {
                "电量 ${this.batteryPercent}%" + (if (this.batteryCharging) "（充电中）" else "") + "。"
            } else ""
            "第 ${shownPage.coerceIn(0, pageCount - 1) + 1} 页，共 $pageCount 页。" + battery +
                (if (this.autoTurnActive) (if (scrollMode) "自动滚动中。" else "自动翻页中。") else "") + accessibilityPageText.take(1800)
        } else ""
        updateAutoScrollLoop()
        invalidate()
    }

    private fun updateAutoScrollLoop() {
        val shouldRun = scrollMode && autoTurnActive && autoTurnTotalMs > 0L && paginated != null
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
        cancelScrollTransition()
        animOld = null
        paginated = null
        pageIndex = 0
        scrollPaginated = null
        scrollGeometry = null
        scrollY = 0f
        maxScroll = 0
        minScroll = 0
        contentMaxScroll = 0
        topPad = 0
        bottomPad = 0
        currentScrollPage = 0
        scrollAnimTargetPage = null
        autoScrollLoopRunning = false
        autoScrollLastFrameMs = 0L
        autoScrollUserTouching = false
        removeCallbacks(autoScrollRunnable)
        scroller.forceFinished(true)
        invalidate()
    }

    // ----- continuous scroll helpers -----

    private fun slotHeight(): Int = geometry?.contentHeight?.coerceAtLeast(1) ?: 1

    private fun lastPageIndex(): Int = (paginated?.pages?.size ?: 1).minus(1).coerceAtLeast(0)

    private fun pageForScroll(y: Float): Int = (y / slotHeight()).toInt().coerceIn(0, lastPageIndex())

    /** Height of the inline "上一章" / "下一章" panel that can be scrolled into view at chapter boundaries. */
    private fun panelHeight(): Int = (84f * density).roundToInt()

    private fun syncScroll(pg: PaginatedChapter?, pageIndex: Int, geo: PageGeometry, transitionDir: Int = 0) {
        val pageCount = pg?.pages?.size ?: 0
        if (pg == null || pageCount == 0) {
            cancelScrollTransition()
            scrollPaginated = null
            scrollGeometry = null
            scrollY = 0f
            maxScroll = 0
            minScroll = 0
            contentMaxScroll = 0
            topPad = 0
            bottomPad = 0
            currentScrollPage = 0
            scrollAnimTargetPage = null
            scroller.forceFinished(true)
            return
        }
        val slot = geo.contentHeight.coerceAtLeast(1)
        val newContentMax = ((pageCount - 1).coerceAtLeast(0)) * slot
        val newTopPad = if (hasPrevChapter) panelHeight() else 0
        val newBottomPad = if (hasNextChapter) panelHeight() else 0
        val newMax = newContentMax + newBottomPad
        val newMin = -newTopPad
        val oldPaginated = scrollPaginated
        val oldGeometry = scrollGeometry
        val oldScrollY = scrollY
        val oldContentMax = contentMaxScroll
        val oldTopPad = topPad
        val oldBottomPad = bottomPad
        val chapterChanged = oldPaginated !== pg || oldGeometry != geo
        val clampedPage = pageIndex.coerceIn(0, pageCount - 1)
        scrollPaginated = pg
        scrollGeometry = geo
        contentMaxScroll = newContentMax
        topPad = newTopPad
        bottomPad = newBottomPad
        minScroll = newMin
        maxScroll = newMax
        if (chapterChanged) {
            scroller.forceFinished(true)
            scrollAnimTargetPage = null
            // Abort any half-finished previous transition so its old chapter cannot leak into the new one.
            cancelScrollTransition()
            scrollY = (clampedPage * slot).toFloat().coerceIn(newMin.toFloat(), newMax.toFloat())
            currentScrollPage = clampedPage
            val oldPages = oldPaginated?.pages?.size ?: 0
            val canSlide = transitionDir != 0 && oldPaginated != null && oldGeometry == geo && oldPages > 0 &&
                (
                    // Forward: only from the end of the chapter (last page top or the "下一章" panel).
                    (transitionDir > 0 && clampedPage == 0 && oldScrollY >= oldContentMax - 0.5f) ||
                        // Backward: from anywhere inside the first page / the "上一章" panel.
                        (transitionDir < 0 && clampedPage == pageCount - 1)
                    )
            if (canSlide) {
                startScrollTransition(oldPaginated!!, oldContentMax, oldTopPad, oldBottomPad, oldScrollY, transitionDir > 0)
            }
            return
        }
        if (clampedPage != currentScrollPage && scrollAnimTargetPage != clampedPage) {
            // An external jump (tap zone, TOC, search hit, slider, auto-turn) within the same chapter.
            if (transActive) cancelScrollTransition()
            val from = scrollY.roundToInt().coerceIn(newMin, newMax)
            val targetY = (clampedPage * slot).coerceIn(newMin, newMax)
            scrollAnimTargetPage = clampedPage
            scroller.forceFinished(true)
            scroller.startScroll(0, from, 0, targetY - from, SCROLL_ANIM_MS)
            postInvalidateOnAnimation()
        }
    }

    private fun startScrollTransition(
        old: PaginatedChapter,
        oldContentMax: Int,
        oldTopPad: Int,
        oldBottomPad: Int,
        oldScrollY: Float,
        forward: Boolean,
    ) {
        transOldPaginated = old
        transOldMax = oldContentMax + oldBottomPad
        transOldContentMax = oldContentMax
        transOldTopPad = oldTopPad
        transOldBottomPad = oldBottomPad
        transOldScrollY = oldScrollY
        transForward = forward
        transActive = true
        transProgress = 0f
        transAnimator?.cancel()
        transAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = CHAPTER_TURN_MS
            interpolator = pageTurnInterpolator
            addUpdateListener {
                transProgress = it.animatedValue as Float
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    finishScrollTransition()
                }
            })
            start()
        }
        invalidate()
    }

    private fun finishScrollTransition() {
        transAnimator = null
        transActive = false
        transOldPaginated = null
        transProgress = 1f
        invalidate()
    }

    private fun cancelScrollTransition() {
        val a = transAnimator
        transAnimator = null
        if (a != null) {
            a.removeAllListeners()
            a.cancel()
        }
        transActive = false
        transOldPaginated = null
        transProgress = 1f
        invalidate()
    }

    private fun setScrollYFromUser(value: Float) {
        val clamped = value.coerceIn(minScroll.toFloat(), maxScroll.toFloat())
        if (clamped == scrollY) return
        scrollY = clamped
        scrollAnimTargetPage = null
        val page = pageForScroll(scrollY)
        if (page != currentScrollPage) {
            currentScrollPage = page
            onScrollPage?.invoke(page)
        }
        invalidate()
    }

    private fun startScrollToPage(targetPage: Int) {
        val slot = slotHeight()
        val from = scrollY.roundToInt().coerceIn(minScroll, maxScroll)
        val targetY = (targetPage * slot).coerceIn(minScroll, maxScroll)
        scrollAnimTargetPage = targetPage
        scroller.forceFinished(true)
        scroller.startScroll(0, from, 0, targetY - from, SCROLL_ANIM_MS)
        postInvalidateOnAnimation()
    }

    override fun computeScroll() {
        if (!scrollMode) return
        if (scroller.computeScrollOffset()) {
            val newY = scroller.currY.coerceIn(minScroll, maxScroll).toFloat()
            scrollY = newY
            if (scrollAnimTargetPage == null) {
                val page = pageForScroll(scrollY)
                if (page != currentScrollPage) {
                    currentScrollPage = page
                    onScrollPage?.invoke(page)
                }
            }
            postInvalidateOnAnimation()
            return
        }
        val target = scrollAnimTargetPage
        if (target != null) {
            scrollAnimTargetPage = null
            scrollY = (target * slotHeight()).toFloat().coerceIn(minScroll.toFloat(), maxScroll.toFloat())
            if (currentScrollPage != target) {
                currentScrollPage = target
                onScrollPage?.invoke(target)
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

    /** Continuous vertical reading: all pages of the chapter stacked into one scrollable column. */
    private fun drawScrollMode(canvas: Canvas, pg: PaginatedChapter, geo: PageGeometry, style: ReaderStyle, pal: ThemePalette) {
        if (pg.pages.isEmpty()) return
        val pageCount = pg.pages.size
        pageBgPaint.color = pal.bg.toArgb()
        canvas.drawRect(0f, 0f, geo.widthPx.toFloat(), geo.heightPx.toFloat(), pageBgPaint)
        val slot = geo.contentHeight.coerceAtLeast(1)
        val contentMax = contentMaxScroll
        val y = scrollY.coerceIn(minScroll.toFloat(), maxScroll.toFloat())
        val topPage = pageForScroll(y)
        val right = (geo.contentLeft + geo.contentWidth).toFloat()

        val save = canvas.save()
        canvas.clipRect(geo.contentLeft.toFloat(), geo.contentTop.toFloat(), right, (geo.contentTop + geo.contentHeight).toFloat())
        canvas.translate(geo.contentLeft.toFloat(), geo.contentTop.toFloat())
        val oldPg = transOldPaginated
        if (transActive && oldPg != null) {
            val p = transProgress.coerceIn(0f, 1f)
            if (transForward) {
                // Next chapter: the old chapter (including its "下一章" panel) slides up while the new chapter enters below.
                val oldOffset = -(transOldScrollY + p * slot)
                drawScrollColumn(canvas, oldPg, geo, pal, oldOffset, null)
                drawScrollPanels(canvas, geo, pal, oldPg, transOldContentMax, transOldTopPad, transOldBottomPad, oldOffset)
                val newOffset = (1f - p) * slot
                // Cover any old trailing panel that would otherwise bleed through behind the incoming chapter.
                pageBgPaint.color = pal.bg.toArgb()
                canvas.drawRect(0f, newOffset, geo.contentWidth.toFloat(), slot.toFloat(), pageBgPaint)
                drawScrollColumn(canvas, pg, geo, pal, newOffset, highlight)
            } else {
                // Previous chapter: its last page enters from above while the current chapter is pushed down.
                val newOffset = -(contentMax + (1f - p) * slot)
                drawScrollColumn(canvas, pg, geo, pal, newOffset, highlight)
                val oldOffset = -transOldScrollY + p * slot
                drawScrollColumn(canvas, oldPg, geo, pal, oldOffset, null)
                // Only keep the old "上一章" panel when it was fully revealed at the start; otherwise it would be
                // drawn over the incoming previous chapter.
                if (transOldTopPad == 0 || transOldScrollY <= -transOldTopPad + 0.5f) {
                    drawScrollPanels(canvas, geo, pal, oldPg, transOldContentMax, transOldTopPad, transOldBottomPad, oldOffset)
                }
            }
        } else {
            drawScrollColumn(canvas, pg, geo, pal, -y, highlight)
            drawScrollPanels(canvas, geo, pal, pg, contentMax, topPad, bottomPad, -y)
        }
        canvas.restoreToCount(save)

        drawHeader(canvas, geo, pal, headerTitle, clockText, isCurrentPage = true)
        drawFooter(canvas, pg, topPage, geo, pal, footerRight, bookmarked)
        drawAutoBar(canvas, geo, pal, isCurrentPage = true)

        // Slim scroll indicator along the right edge of the content area.
        if (maxScroll > minScroll && !transActive) {
            val contentTop = geo.contentTop.toFloat()
            val contentH = geo.contentHeight.toFloat()
            val total = (pageCount * slot + topPad + bottomPad).coerceAtLeast(1).toFloat()
            val thumbH = (contentH * contentH / total).coerceAtLeast(24f * density).coerceAtMost(contentH)
            val travel = (contentH - thumbH).coerceAtLeast(0f)
            val ratio = ((y - minScroll) / (maxScroll - minScroll).coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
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

    /** Draws the inline "上一章" (above the first page) and "下一章" (below the last page) panels. */
    private fun drawScrollPanels(
        canvas: Canvas,
        geo: PageGeometry,
        pal: ThemePalette,
        pg: PaginatedChapter,
        contentMax: Int,
        topPadPx: Int,
        bottomPadPx: Int,
        offsetY: Float,
    ) {
        val slot = geo.contentHeight.coerceAtLeast(1)
        if (topPadPx > 0) {
            val panelTop = -topPadPx + offsetY
            drawChapterPanel(canvas, geo, pal, panelTop, topPadPx.toFloat(), "上一章", separatorAtTop = false)
        }
        if (bottomPadPx > 0) {
            val panelTop = contentMax + slot + offsetY
            drawChapterPanel(canvas, geo, pal, panelTop, bottomPadPx.toFloat(), "下一章", separatorAtTop = true)
        }
    }

    private fun drawChapterPanel(
        canvas: Canvas,
        geo: PageGeometry,
        pal: ThemePalette,
        top: Float,
        height: Float,
        label: String,
        separatorAtTop: Boolean,
    ) {
        val w = geo.contentWidth.toFloat()
        pageBgPaint.color = pal.bg.toArgb()
        canvas.drawRect(0f, top, w, top + height, pageBgPaint)
        // Hairline separating the panel from the adjacent page.
        scrollBarPaint.color = pal.secondary.copy(alpha = 0.22f).toArgb()
        val lineY = if (separatorAtTop) top else top + height - 1f * density
        canvas.drawRect(0f, lineY, w, lineY + 1f * density, scrollBarPaint)

        val pillW = minOf(w - 32f * density, 164f * density).coerceAtLeast(96f * density)
        val pillH = 42f * density
        val cx = w / 2f
        val cy = top + height / 2f
        rect.set(cx - pillW / 2f, cy - pillH / 2f, cx + pillW / 2f, cy + pillH / 2f)
        placeholderPaint.color = pal.accent.copy(alpha = 0.10f).toArgb()
        canvas.drawRoundRect(rect, pillH / 2f, pillH / 2f, placeholderPaint)
        panelBorderPaint.color = pal.accent.copy(alpha = 0.50f).toArgb()
        panelBorderPaint.strokeWidth = 1.2f * density
        canvas.drawRoundRect(rect, pillH / 2f, pillH / 2f, panelBorderPaint)
        panelTextPaint.textSize = 14f * density
        panelTextPaint.color = pal.accent.toArgb()
        val fm = panelTextPaint.fontMetrics
        val baseline = cy - (fm.ascent + fm.descent) / 2f
        canvas.drawText(label, cx, baseline, panelTextPaint)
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
                // Touching during a chapter transition snaps it to the final position so the reader stays responsive.
                if (transActive) cancelScrollTransition()
                scroller.forceFinished(true)
                if (scrollAnimTargetPage != null) {
                    scrollAnimTargetPage = null
                    val page = pageForScroll(scrollY)
                    if (page != currentScrollPage) {
                        currentScrollPage = page
                        onScrollPage?.invoke(page)
                    }
                }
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
                if (paginated == null) return true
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
                if (paginated == null) return true
                if (dragging) {
                    if (abs(vy) > FLING_MIN_VELOCITY) {
                        scroller.fling(
                            0,
                            scrollY.roundToInt().coerceIn(minScroll, maxScroll),
                            0,
                            (-vy).roundToInt(),
                            0,
                            0,
                            minScroll,
                            maxScroll,
                        )
                        postInvalidateOnAnimation()
                    }
                    return true
                }
                // Tap zones and (at chapter boundaries) the inline "上一章" / "下一章" buttons.
                val dt = System.currentTimeMillis() - downTime
                val dx = event.x - downX[0]
                val dy = event.y - downY[0]
                if (abs(dx) < touchSlop && abs(dy) < touchSlop && dt < 400) {
                    val hit = panelButtonHit(event.x, event.y)
                    if (hit == 1) {
                        performClick()
                        onScrollStart?.invoke()
                        return true
                    }
                    if (hit == 2) {
                        performClick()
                        onScrollEnd?.invoke()
                        return true
                    }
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

    /** Screen-space rect of the inline "上一章" (top) or "下一章" (bottom) pill button at the current scroll position. */
    private fun panelButtonRect(geo: PageGeometry, isTop: Boolean, y: Float): RectF {
        val slot = geo.contentHeight.coerceAtLeast(1)
        val contentW = geo.contentWidth.toFloat()
        val pillW = minOf(contentW - 32f * density, 164f * density).coerceAtLeast(96f * density)
        val pillH = 42f * density
        val cx = geo.contentLeft + contentW / 2f
        val localCenterY = if (isTop) -topPad / 2f else contentMaxScroll + slot + bottomPad / 2f
        val cy = geo.contentTop + localCenterY - y
        return RectF(cx - pillW / 2f, cy - pillH / 2f, cx + pillW / 2f, cy + pillH / 2f)
    }

    /** 0 = none, 1 = "上一章" button, 2 = "下一章" button. Buttons only respond while fully inside the content viewport. */
    private fun panelButtonHit(x: Float, y: Float): Int {
        val geo = geometry ?: return 0
        val contentTop = geo.contentTop.toFloat()
        val contentBottom = contentTop + geo.contentHeight
        // Only taps inside the content area count, so a pill half-hidden behind the header / footer cannot be triggered.
        if (y < contentTop || y > contentBottom) return 0
        if (topPad > 0) {
            val r = panelButtonRect(geo, true, scrollY)
            if (r.contains(x, y)) return 1
        }
        if (bottomPad > 0) {
            val r = panelButtonRect(geo, false, scrollY)
            if (r.contains(x, y)) return 2
        }
        return 0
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
        if (scrollMode && autoTurnActive && autoTurnTotalMs > 0L && paginated != null && !autoScrollLoopRunning) {
            autoScrollLoopRunning = true
            autoScrollLastFrameMs = 0L
            removeCallbacks(autoScrollRunnable)
            postOnAnimation(autoScrollRunnable)
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        cancelScrollTransition()
        autoScrollLoopRunning = false
        autoScrollLastFrameMs = 0L
        removeCallbacks(autoScrollRunnable)
        velocityTracker?.recycle()
        velocityTracker = null
        scroller.forceFinished(true)
        super.onDetachedFromWindow()
    }

    companion object {
        private const val ANIM_DURATION_MS = 280L
        private const val SCROLL_ANIM_MS = 280
        /** Duration of the continuous slide when scrolling across a chapter boundary. */
        private const val CHAPTER_TURN_MS = 320L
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
