package com.readnovel.app.reader

import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.LeadingMarginSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import com.readnovel.app.core.model.BlockType
import com.readnovel.app.core.model.ChapterIr
import com.readnovel.app.core.model.IrBlock
import com.readnovel.app.core.model.IrSpan
import java.io.File
import kotlin.math.roundToInt

data class PageGeometry(
    val widthPx: Int,
    val heightPx: Int,
    val density: Float,
    val sideMarginPx: Int,
    val topMarginPx: Int,
    val bottomMarginPx: Int,
    val headerTopPx: Int,
    val headerBaselinePx: Float,
    val footerBaselinePx: Float,
    val contentLeft: Int,
    val contentTop: Int,
    val contentWidth: Int,
    val contentHeight: Int,
)

data class ReaderStyle(
    val textColor: Int = 0xFF2A2622.toInt(),
    val fontSizePx: Float = 38f,
    val lineHeightMult: Float = 1.6f,
    val paragraphSpacingPx: Float = 15f,
    val firstLineIndentPx: Float = 38f,
    val typeface: Typeface? = null,
)

data class PageImage(
    val file: File,
    val dstWidth: Int,
    val dstHeight: Int,
    val align: Int,
)

data class PageItem(
    val blockIndex: Int,
    val layout: StaticLayout? = null,
    val startLine: Int = 0,
    val endLine: Int = 0,
    val image: PageImage? = null,
    val y: Int,
    val height: Int,
    val charStart: Int,
    val charEnd: Int,
)

data class PageSlice(
    val items: List<PageItem>,
    val startOffset: Int,
    val endOffset: Int,
)

data class PaginatedChapter(
    val chapterIdx: Int,
    val pages: List<PageSlice>,
    val charLen: Int,
) {
    val pageCount: Int get() = pages.size
}

object PageGeometryFactory {
    fun compute(widthPx: Int, heightPx: Int, density: Float, marginHorizontalDp: Float, marginVerticalDp: Float): PageGeometry {
        val side = (marginHorizontalDp * density).roundToInt()
        val top = (marginVerticalDp * density).roundToInt()
        val bottom = (marginVerticalDp * density).roundToInt()
        val headerH = (26f * density).roundToInt()
        val footerH = (26f * density).roundToInt()
        val gap = (6f * density).roundToInt()
        val contentLeft = side.coerceIn(0, (widthPx / 3).coerceAtLeast(0))
        val contentWidth = (widthPx - contentLeft * 2).coerceAtLeast(80)
        val headerTop = top
        val contentTop = top + headerH + gap
        val footerTop = heightPx - bottom - footerH
        val contentHeight = (footerTop - gap - contentTop).coerceAtLeast(120)
        return PageGeometry(
            widthPx = widthPx,
            heightPx = heightPx,
            density = density,
            sideMarginPx = side,
            topMarginPx = top,
            bottomMarginPx = bottom,
            headerTopPx = headerTop,
            headerBaselinePx = headerTop + 16f * density,
            footerBaselinePx = footerTop + 16f * density,
            contentLeft = contentLeft,
            contentTop = contentTop,
            contentWidth = contentWidth,
            contentHeight = contentHeight,
        )
    }
}

object PaginationEngine {
    private data class LaidBlock(
        val blockIndex: Int,
        val block: IrBlock,
        val kind: BlockType,
        val layout: StaticLayout?,
        val image: PageImage?,
        val topMargin: Int,
        val bottomMargin: Int,
        val textHeight: Int,
        val charStart: Int,
        val charEnd: Int,
    )

    fun paginate(
        chapterIdx: Int,
        chapter: ChapterIr,
        assetsDir: File,
        geometry: PageGeometry,
        style: ReaderStyle,
        defaultIndentPx: Float,
    ): PaginatedChapter {
        val width = geometry.contentWidth
        val pageHeight = geometry.contentHeight
        val bodyPaint = newPaint(style, style.fontSizePx, Typeface.NORMAL)
        val bodyLineHeight = style.fontSizePx * style.lineHeightMult

        val laidBlocks = ArrayList<LaidBlock>()
        var offset = 0
        var index = 0
        for (block in chapter.blocks) {
            val blockStart = offset
            when (block.type) {
                BlockType.PARAGRAPH, BlockType.HEADING -> {
                    val text = block.spans.joinToString("") { it.text }
                    val textLen = text.length
                    offset += textLen + 1
                    if (text.isEmpty()) {
                        index++
                        continue
                    }
                    val isHeading = block.type == BlockType.HEADING
                    val level = block.style.headingLevel.coerceIn(1, 6)
                    val headingScale = when (level) { 1 -> 1.35f; 2 -> 1.24f; 3 -> 1.14f; else -> 1.06f }
                    val headingSize = style.fontSizePx * headingScale
                    val paint = if (isHeading) newPaint(style, headingSize, Typeface.BOLD) else bodyPaint
                    val lineMult = if (isHeading) 1.35f else style.lineHeightMult
                    val spannable = buildSpannable(text, block.spans, paint, block.style, style, defaultIndentPx, isHeading)
                    val alignment = when (block.style.align) {
                        1 -> Layout.Alignment.ALIGN_CENTER
                        2 -> Layout.Alignment.ALIGN_OPPOSITE
                        else -> Layout.Alignment.ALIGN_NORMAL
                    }
                    val builder = StaticLayout.Builder.obtain(spannable, 0, spannable.length, paint, width)
                        .setAlignment(alignment)
                        .setIncludePad(false)
                        .setLineSpacing(0f, lineMult)
                        .setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY)
                        .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
                        .setJustificationMode(Layout.JUSTIFICATION_MODE_NONE)
                    val layout = try {
                        builder.build()
                    } catch (_: Exception) {
                        null
                    }
                    if (layout == null || layout.lineCount == 0) {
                        index++
                        continue
                    }
                    val topEm = when {
                        block.style.marginTopEm > 0f -> block.style.marginTopEm
                        isHeading -> 0.8f
                        else -> 0f
                    }
                    val bottomEm = when {
                        block.style.marginBottomEm != null -> block.style.marginBottomEm
                        isHeading -> 0.6f
                        else -> 0f
                    }
                    val topPx = (topEm * style.fontSizePx).roundToInt()
                    val bottomPx = if (bottomEm > 0f) (bottomEm * style.fontSizePx).roundToInt() else style.paragraphSpacingPx.roundToInt()
                    laidBlocks.add(
                        LaidBlock(
                            blockIndex = index,
                            block = block,
                            kind = block.type,
                            layout = layout,
                            image = null,
                            topMargin = topPx,
                            bottomMargin = if (bottomEm == 0f && block.style.marginBottomEm != null) 0 else bottomPx,
                            textHeight = layout.height,
                            charStart = blockStart,
                            charEnd = blockStart + textLen,
                        ),
                    )
                }
                BlockType.IMAGE -> {
                    offset += 2
                    val img = block.image
                    if (img != null) {
                        val file = File(assetsDir, img.asset)
                        val pageImage = sizeImage(file, block.style.align, width, pageHeight)
                        if (pageImage != null) {
                            val topPx = ((block.style.marginTopEm.takeIf { it > 0f } ?: 0.5f) * style.fontSizePx).roundToInt()
                            val bottomPx = ((block.style.marginBottomEm ?: 0.5f) * style.fontSizePx).roundToInt()
                            laidBlocks.add(
                                LaidBlock(
                                    blockIndex = index,
                                    block = block,
                                    kind = BlockType.IMAGE,
                                    layout = null,
                                    image = pageImage,
                                    topMargin = topPx,
                                    bottomMargin = bottomPx,
                                    textHeight = pageImage.dstHeight,
                                    charStart = blockStart,
                                    charEnd = blockStart + 2,
                                ),
                            )
                        }
                    }
                }
                BlockType.DIVIDER -> {
                    offset += 1
                }
            }
            index++
        }

        if (laidBlocks.isEmpty()) {
            return PaginatedChapter(chapterIdx, listOf(PageSlice(emptyList(), 0, 0)), chapter.charLen)
        }

        val pages = ArrayList<PageSlice>()
        var items = ArrayList<PageItem>()
        var used = 0

        fun finishPage() {
            if (items.isEmpty()) return
            val start = items.first().charStart
            val end = items.last().charEnd
            pages.add(PageSlice(items, start, end))
            items = ArrayList()
            used = 0
        }

        for (lb in laidBlocks) {
            if (lb.kind == BlockType.IMAGE) {
                val img = lb.image ?: continue
                if (used > 0 && used + lb.topMargin + img.dstHeight + lb.bottomMargin > pageHeight) finishPage()
                val y = used + lb.topMargin
                items.add(
                    PageItem(
                        blockIndex = lb.blockIndex,
                        image = img,
                        y = y,
                        height = img.dstHeight,
                        charStart = lb.charStart,
                        charEnd = lb.charEnd,
                    ),
                )
                used = y + img.dstHeight + lb.bottomMargin
                continue
            }
            val layout = lb.layout ?: continue
            val isHeading = lb.kind == BlockType.HEADING
            val lineCount = layout.lineCount

            // Keep headings with the next two lines, and keep short paragraphs together when possible.
            if (used > 0) {
                if (isHeading && used + lb.topMargin + lb.textHeight + lb.bottomMargin + 2f * bodyLineHeight > pageHeight) {
                    finishPage()
                } else if (!isHeading && lineCount <= 4 && used + lb.topMargin + lb.textHeight + lb.bottomMargin > pageHeight) {
                    finishPage()
                }
            }

            var line = 0
            while (line < lineCount) {
                if (used > 0 && used + lb.topMargin + (layout.getLineBottom(line) - layout.getLineTop(line)) > pageHeight) {
                    finishPage()
                }
                val available = (pageHeight - used - lb.topMargin).coerceAtLeast(1)
                val lineTopStart = layout.getLineTop(line)
                var end = line + 1
                while (end < lineCount) {
                    val candidateHeight = layout.getLineBottom(end) - lineTopStart
                    if (candidateHeight > available) break
                    end++
                }
                val segHeight = layout.getLineBottom(end - 1) - lineTopStart
                val isLastSegment = end == lineCount
                val itemCharStart = lb.charStart + layout.getLineStart(line).coerceAtMost(lb.charEnd - lb.charStart)
                val itemCharEnd = lb.charStart + layout.getLineEnd(end - 1).coerceAtMost(lb.charEnd - lb.charStart)
                items.add(
                    PageItem(
                        blockIndex = lb.blockIndex,
                        layout = layout,
                        startLine = line,
                        endLine = end,
                        y = used + lb.topMargin,
                        height = segHeight,
                        charStart = itemCharStart,
                        charEnd = itemCharEnd,
                    ),
                )
                used = used + lb.topMargin + segHeight + if (isLastSegment) lb.bottomMargin else 0
                line = end
                if (line < lineCount) finishPage()
            }
            // Guard against a page that exceeded height only through margins: leave it to the next block's checks.
            if (used >= pageHeight) finishPage()
        }
        finishPage()
        if (pages.isEmpty()) pages.add(PageSlice(emptyList(), 0, 0))
        return PaginatedChapter(chapterIdx, pages, chapter.charLen)
    }

    private fun newPaint(style: ReaderStyle, sizePx: Float, headingStyle: Int): TextPaint {
        val base = style.typeface ?: Typeface.create("sans-serif", Typeface.NORMAL)
        val tf = if (headingStyle == Typeface.BOLD) Typeface.create(base, Typeface.BOLD) else base
        return TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = tf
            textSize = sizePx
            color = style.textColor
        }
    }

    private fun buildSpannable(
        text: String,
        spans: List<IrSpan>,
        paint: TextPaint,
        blockStyle: com.readnovel.app.core.model.BlockStyle,
        style: ReaderStyle,
        defaultIndentPx: Float,
        isHeading: Boolean,
    ): Spanned {
        val ssb = SpannableStringBuilder()
        for (span in spans) {
            val start = ssb.length
            ssb.append(span.text)
            val end = ssb.length
            if (end <= start) continue
            if (span.bold || span.italic) {
                val s = (if (span.bold) Typeface.BOLD else 0) or (if (span.italic) Typeface.ITALIC else 0)
                if (s != 0) ssb.setSpan(StyleSpan(s), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (span.underline) ssb.setSpan(UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (span.strike) ssb.setSpan(StrikethroughSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (span.scale != 1f) ssb.setSpan(RelativeSizeSpan(span.scale.coerceIn(0.6f, 2f)), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (!isHeading) {
            val indent = when {
                blockStyle.align == 1 -> 0f
                blockStyle.firstLineIndentEm != null -> blockStyle.firstLineIndentEm * style.fontSizePx
                else -> defaultIndentPx
            }.roundToInt()
            if (indent > 0) ssb.setSpan(LeadingMarginSpan.Standard(indent, 0), 0, ssb.length, Spanned.SPAN_PARAGRAPH)
        }
        return ssb
    }

    private fun sizeImage(file: File, align: Int, maxWidth: Int, maxHeight: Int): PageImage? {
        if (!file.isFile) return null
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        try {
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } catch (_: Exception) {
            return null
        }
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
        val capHeight = (maxHeight * 0.92f).roundToInt().coerceAtLeast(1)
        // Do not stretch small inline icons to full page width; large illustrations fill the text column.
        var dstW = if (opts.outWidth * 2 < maxWidth) (opts.outWidth * 2).coerceAtLeast(24) else maxWidth
        var dstH = (dstW.toFloat() * opts.outHeight / opts.outWidth).roundToInt().coerceAtLeast(1)
        if (dstH > capHeight) {
            dstH = capHeight
            dstW = (dstH.toFloat() * opts.outWidth / opts.outHeight).roundToInt().coerceAtLeast(1)
        }
        return PageImage(file, dstW, dstH, align)
    }
}

fun findPageForOffset(paginated: PaginatedChapter, offset: Int): Int {
    val pages = paginated.pages
    if (pages.isEmpty()) return 0
    var lo = 0
    var hi = pages.size - 1
    var ans = 0
    val target = offset.coerceAtLeast(0)
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (pages[mid].startOffset <= target) {
            ans = mid
            lo = mid + 1
        } else {
            hi = mid - 1
        }
    }
    return ans.coerceIn(0, pages.size - 1)
}
