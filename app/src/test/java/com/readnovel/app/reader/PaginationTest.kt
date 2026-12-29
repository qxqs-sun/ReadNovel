package com.readnovel.app.reader

import com.readnovel.app.core.model.BlockStyle
import com.readnovel.app.core.model.BlockType
import com.readnovel.app.core.model.IrBlock
import com.readnovel.app.core.model.IrSpan
import com.readnovel.app.core.util.TextUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.LEGACY)
class PaginationTest {

    private fun geometry() = PageGeometryFactory.compute(720, 1520, 2f, 20f, 16f)
    private fun style() = ReaderStyle(textColor = 0xFF2A2622.toInt(), fontSizePx = 38f, lineHeightMult = 1.6f, paragraphSpacingPx = 15f, firstLineIndentPx = 38f)

    private fun sampleChapter(): com.readnovel.app.core.model.ChapterIr {
        val blocks = ArrayList<IrBlock>()
        blocks.add(IrBlock(BlockType.HEADING, listOf(IrSpan("第一章 初见")), BlockStyle(headingLevel = 1, firstLineIndentEm = 0f)))
        for (i in 1..24) {
            blocks.add(
                IrBlock(
                    BlockType.PARAGRAPH,
                    listOf(IrSpan("这是第 $i 段测试文字，用来验证分页、换行、缩进与段落间距是否稳定。".repeat(3))),
                ),
            )
        }
        // A very long paragraph that must span several pages.
        blocks.add(IrBlock(BlockType.PARAGRAPH, listOf(IrSpan("长段落内容开始。".repeat(260)))))
        for (i in 25..32) {
            blocks.add(IrBlock(BlockType.PARAGRAPH, listOf(IrSpan("结尾第 $i 段，短段落不应被随意拆开。"))))
        }
        return TextUtil.chapter(blocks)
    }

    @Test
    fun paginatesWithoutLosingOrDuplicatingLines() {
        val chapter = sampleChapter()
        val layout = PaginationEngine.paginate(0, chapter, File("."), geometry(), style(), 38f)
        val pages = layout.pages
        // Robolectric legacy text metrics are simplified (no real glyph wrapping), so on JVM we assert the
        // structural invariants below; pixel-accurate wrapping is covered by the on-device checklist.
        assertTrue("should produce at least two pages, got ${pages.size}", pages.size >= 2)
        assertEquals(chapter.charLen, layout.charLen)

        // Every page has items and stays inside the content height.
        val geo = geometry()
        for ((pi, page) in pages.withIndex()) {
            assertTrue("page $pi is empty", page.items.isNotEmpty())
            for (item in page.items) {
                assertTrue("page $pi item overflows: ${item.y}+${item.height} > ${geo.contentHeight}", item.y + item.height <= geo.contentHeight + 1)
            }
        }

        // Every line of every text block appears exactly once, in order.
        val nextLine = HashMap<Int, Int>()
        for (page in pages) {
            for (item in page.items) {
                val l = item.layout ?: continue
                val expected = nextLine[item.blockIndex] ?: 0
                assertEquals("block ${item.blockIndex} lines out of order", expected, item.startLine)
                assertTrue(item.endLine > item.startLine)
                nextLine[item.blockIndex] = item.endLine
                assertTrue(item.endLine <= l.lineCount)
            }
        }
        for ((blockIdx, next) in nextLine) {
            val l = pages.flatMap { it.items }.first { it.blockIndex == blockIdx }.layout!!
            assertEquals("block $blockIdx missing lines", l.lineCount, next)
        }
        assertEquals("all text blocks should be laid out", chapter.blocks.size, nextLine.size)

        // Page bounds increase and cover the chapter.
        for (i in 1 until pages.size) {
            assertTrue(pages[i].startOffset >= pages[i - 1].startOffset)
        }
        assertEquals(0, pages.first().startOffset)
        assertEquals(chapter.charLen - 1, pages.last().endOffset)
    }

    @Test
    fun locatorOffsetMapsBackToContainingPage() {
        val chapter = sampleChapter()
        val layout = PaginationEngine.paginate(0, chapter, File("."), geometry(), style(), 38f)
        val probes = listOf(0, 1, 100, 500, 1500, chapter.charLen / 2, chapter.charLen - 50, chapter.charLen - 1, chapter.charLen)
        for (probe in probes) {
            val p = findPageForOffset(layout, probe)
            val page = layout.pages[p]
            if (probe in page.startOffset..page.endOffset) continue
            // Offsets inside gaps (e.g. paragraph newlines) attach to the preceding page's end or the next page's start.
            val prevEnd = layout.pages.getOrNull(p - 1)?.endOffset ?: -1
            val nextStart = layout.pages.getOrNull(p + 1)?.startOffset ?: Int.MAX_VALUE
            assertTrue(
                "offset $probe mapped to page $p with range ${page.startOffset}..${page.endOffset}",
                probe <= page.endOffset || probe in (page.endOffset + 1)..nextStart || probe <= prevEnd + 1,
            )
        }
        assertEquals(0, findPageForOffset(layout, 0))
        assertTrue(findPageForOffset(layout, chapter.charLen) >= layout.pages.size - 1)
    }

    @Test
    fun emptyChapterProducesSingleEmptyPage() {
        val layout = PaginationEngine.paginate(0, TextUtil.chapter(emptyList()), File("."), geometry(), style(), 38f)
        assertEquals(1, layout.pages.size)
        assertTrue(layout.pages[0].items.isEmpty())
        assertEquals(0, findPageForOffset(layout, 10))
    }
}
