package com.readnovel.app.reader

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.util.LruCache
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.compose.ui.graphics.toArgb
import com.readnovel.app.core.model.ThemePalette
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class ReaderPageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var onPrev: (() -> Unit)? = null
    var onNext: (() -> Unit)? = null
    var onCenterTap: (() -> Unit)? = null

    private var paginated: PaginatedChapter? = null
    private var pageIndex: Int = 0
    private var geometry: PageGeometry? = null
    private var style: ReaderStyle = ReaderStyle()
    private var palette: ThemePalette? = null
    private var headerTitle: String = ""
    private var headerShown: String = ""
    private var footerLeft: String = ""
    private var footerRight: String = ""
    private var clockText: String = ""
    private var bookmarked: Boolean = false
    private var warmth: Float = 0f
    private var highlight: TextHighlight? = null
    private var autoTurnActive: Boolean = false
    private var autoTurnRemainingMs: Long = 0L
    private var autoTurnTotalMs: Long = 0L

    // Cover animation state.
    private var animOld: PaginatedChapter? = null
    private var animOldPage: Int = 0
    private var animOldHeader: String = ""
    private var animOldFooterRight: String = ""
    private var animOldGeometry: PageGeometry? = null
    private var animProgress: Float = 1f
    private var animForward: Boolean = true
    private var animator: ValueAnimator? = null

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
    private val rect = RectF()
    private val path = Path()
    private var density = resources.displayMetrics.density

    private val downX = FloatArray(1)
    private val downY = FloatArray(1)
    private var downTime = 0L
    private val touchSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop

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
    ) {
        density = geometry.density
        this.warmth = warmth.coerceIn(0f, 0.3f)
        this.highlight = highlight
        this.autoTurnActive = autoTurnActive && autoTurnTotalMs > 0L
        this.autoTurnRemainingMs = autoTurnRemainingMs.coerceAtLeast(0L)
        this.autoTurnTotalMs = autoTurnTotalMs.coerceAtLeast(0L)
        highlightPaint.color = palette.accent.copy(alpha = 0.30f).toArgb()
        val oldPaginated = this.paginated
        val oldIndex = this.pageIndex
        val oldGeometry = this.geometry
        val indexChanged = oldPaginated !== paginated || oldIndex != pageIndex
        val sameChapter = oldPaginated != null && paginated != null && oldPaginated === paginated
        val canAnimate = animate && indexChanged && sameChapter && oldGeometry == geometry && kotlin.math.abs(pageIndex - oldIndex) == 1

        if (canAnimate) {
            animator?.cancel()
            animOld = oldPaginated
            animOldPage = oldIndex
            animOldHeader = headerShown
            animOldFooterRight = footerRight
            animOldGeometry = oldGeometry
            animForward = pageIndex > oldIndex
            animProgress = 0f
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 160L
                interpolator = DecelerateInterpolator()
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
        } else if (indexChanged || oldGeometry != geometry) {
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
        this.footerLeft = if (paginated != null && pageCount > 0) "第 ${pageIndex.coerceIn(0, pageCount - 1) + 1} / $pageCount 页" else ""

        headerPaint.textSize = 12f * density
        headerPaint.color = palette.secondary.toArgb()
        footerPaint.textSize = 11.5f * density
        footerPaint.color = palette.secondary.toArgb()
        placeholderPaint.color = palette.text.copy(alpha = 0.08f).toArgb()
        val availableHeader = geometry.contentWidth * 0.68f
        headerShown = if (headerTitle.isBlank()) "" else TextUtils.ellipsize(headerTitle, headerPaint, availableHeader, TextUtils.TruncateAt.END).toString()
        contentDescription = if (paginated != null && pageCount > 0) {
            "第 ${pageIndex + 1} 页，共 $pageCount 页。" + (if (this.autoTurnActive) "自动翻页中。" else "") + accessibilityPageText.take(1800)
        } else ""
        if (indexChanged || oldGeometry != geometry || canAnimate) {
            invalidate()
        } else {
            invalidate()
        }
    }

    fun clearPage() {
        animator?.cancel()
        animOld = null
        paginated = null
        pageIndex = 0
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val pal = palette ?: return
        canvas.drawColor(pal.bg.toArgb())
        val geo = geometry ?: return
        val pg = paginated
        if (pg == null || pg.pages.isEmpty()) return

        val old = animOld
        val oldGeo = animOldGeometry
        if (old != null && oldGeo != null && animProgress < 1f) {
            if (animForward) {
                drawPage(canvas, old, animOldPage, oldGeo, style, pal, animOldHeader, animOldFooterRight, clockText, false, null, false)
                canvas.save()
                canvas.translate(geo.widthPx * (1f - animProgress), 0f)
                drawPage(canvas, pg, pageIndex, geo, style, pal, headerShown, footerRight, clockText, bookmarked, highlight, true)
                canvas.restore()
            } else {
                drawPage(canvas, pg, pageIndex, geo, style, pal, headerShown, footerRight, clockText, bookmarked, highlight, true)
                canvas.save()
                canvas.translate(geo.widthPx * animProgress, 0f)
                drawPage(canvas, old, animOldPage, oldGeo, style, pal, animOldHeader, animOldFooterRight, clockText, false, null, false)
                canvas.restore()
            }
        } else {
            drawPage(canvas, pg, pageIndex, geo, style, pal, headerShown, footerRight, clockText, bookmarked, highlight, true)
        }
        if (warmth > 0f) {
            canvas.drawColor(android.graphics.Color.argb((warmth * 255f).roundToInt(), 255, 171, 64))
        }
    }

    private fun drawPage(
        canvas: Canvas,
        pg: PaginatedChapter,
        index: Int,
        geo: PageGeometry,
        style: ReaderStyle,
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
        // Background first so sliding pages cover what is underneath.
        canvas.drawColor(pal.bg.toArgb())
        val right = (geo.contentLeft + geo.contentWidth).toFloat()
        val autoActive = isCurrentPage && autoTurnActive && autoTurnTotalMs > 0L
        // Header
        headerPaint.color = pal.secondary.toArgb()
        canvas.drawText(header, geo.contentLeft.toFloat(), geo.headerBaselinePx, headerPaint)
        val headerRight = if (autoActive) "自动翻页 ${((autoTurnRemainingMs + 999L) / 1000L)}s" else clock
        if (autoActive) headerPaint.color = pal.accent.toArgb()
        val clockWidth = headerPaint.measureText(headerRight)
        canvas.drawText(headerRight, right - clockWidth, geo.headerBaselinePx, headerPaint)
        headerPaint.color = pal.secondary.toArgb()
        // Footer
        var leftTextX = geo.contentLeft.toFloat()
        if (marked) {
            val r = 2.6f * density
            val cy = geo.footerBaselinePx - 3.6f * density
            canvas.drawCircle(leftTextX + r, cy, r, markerPaint.apply { color = pal.accent.toArgb() })
            leftTextX += 9f * density
        }
        canvas.drawText("第 ${index.coerceIn(0, pg.pages.size - 1) + 1} / ${pg.pages.size} 页", leftTextX, geo.footerBaselinePx, footerPaint)
        val rightText = percentText
        canvas.drawText(rightText, right - footerPaint.measureText(rightText), geo.footerBaselinePx, footerPaint)

        // Body
        val save = canvas.save()
        canvas.clipRect(geo.contentLeft.toFloat(), geo.contentTop.toFloat(), right, (geo.contentTop + geo.contentHeight).toFloat())
        canvas.translate(geo.contentLeft.toFloat(), geo.contentTop.toFloat())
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
        canvas.restoreToCount(save)

        // Thin countdown bar along the very bottom edge while automatic page turning is active.
        if (autoActive) {
            val barH = 2.5f * density
            val top = geo.heightPx - barH
            autoTrackPaint.color = pal.secondary.copy(alpha = 0.18f).toArgb()
            autoBarPaint.color = pal.accent.toArgb()
            canvas.drawRect(0f, top, geo.widthPx.toFloat(), geo.heightPx.toFloat(), autoTrackPaint)
            val fraction = (autoTurnRemainingMs.toFloat() / autoTurnTotalMs.toFloat()).coerceIn(0f, 1f)
            canvas.drawRect(0f, top, geo.widthPx * fraction, geo.heightPx.toFloat(), autoBarPaint)
        }
    }

    override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
        when (event.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                downX[0] = event.x
                downY[0] = event.y
                downTime = System.currentTimeMillis()
                return true
            }
            android.view.MotionEvent.ACTION_UP -> {
                if (paginated == null) return true
                val dx = event.x - downX[0]
                val dy = event.y - downY[0]
                val dt = System.currentTimeMillis() - downTime
                if (kotlin.math.abs(dx) > touchSlop * 2 && kotlin.math.abs(dx) > kotlin.math.abs(dy)) {
                    if (dx < 0) onNext?.invoke() else onPrev?.invoke()
                    performClick()
                    return true
                }
                if (kotlin.math.abs(dx) < touchSlop && kotlin.math.abs(dy) < touchSlop && dt < 400) {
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
        }
        return super.onTouchEvent(event)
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

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }

    companion object {
        private val imageExecutor = Executors.newFixedThreadPool(2) { r ->
            Thread(r, "readnovel-image").apply { isDaemon = true }
        }

        private val pendingImages = HashSet<String>()

        private val imageCache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
            override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount.coerceAtLeast(1)
        }
    }
}
