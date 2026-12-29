package com.readnovel.app.format

import com.readnovel.app.core.model.BlockType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.charset.Charset

class TxtParserTest {
    private fun tempFile(name: String, bytes: ByteArray): File {
        val dir = File(System.getProperty("java.io.tmpdir"), "readnovel-test-${System.nanoTime()}")
        dir.mkdirs()
        val f = File(dir, name)
        f.writeBytes(bytes)
        f.deleteOnExit()
        dir.deleteOnExit()
        return f
    }

    @Test
    fun utf8TextWithHeadingsIsSplit() {
        val content = buildString {
            append("第一章 初见\n")
            append("　　这是第一段。\n")
            append("　　这是第二段。\n")
            append("\n")
            append("第二章 再见\n")
            append("最后一段。\n")
        }
        val f = tempFile("sample.txt", content.toByteArray(Charsets.UTF_8))
        val parsed = TxtParser.parse(f, "我的书名.txt")
        assertEquals("我的书名", parsed.title)
        assertEquals("UTF-8", parsed.encoding)
        assertEquals(2, parsed.chapters.size)
        assertEquals(listOf("第一章 初见", "第二章 再见"), parsed.chapterTitles)
        assertEquals(BlockType.HEADING, parsed.chapters[0].blocks.first().type)
        assertEquals("这是第一段。", parsed.chapters[0].blocks[1].spans.first().text)
        assertEquals(BlockType.PARAGRAPH, parsed.chapters[0].blocks[1].type)
        assertTrue(parsed.chapters[1].plainText.contains("最后一段。"))
    }

    @Test
    fun gb18030IsDetected() {
        val charset = Charset.forName("GB18030")
        val content = "第一章 开始\n这是一段中文内容，用于验证编码识别。\n"
        val f = tempFile("gbk.txt", content.toByteArray(charset))
        val parsed = TxtParser.parse(f, "gbk.txt")
        assertEquals("GB18030", parsed.encoding)
        assertEquals("第一章 开始", parsed.chapterTitles.first())
        assertTrue(parsed.chapters.first().plainText.contains("验证编码识别"))
    }

    @Test
    fun utf16LeWithBomIsDetected() {
        val text = "第一章 开始\r\n你好，世界。\r\n"
        val body = text.toByteArray(Charsets.UTF_16LE)
        val bytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + body
        val f = tempFile("utf16.txt", bytes)
        val parsed = TxtParser.parse(f, "utf16.txt")
        assertEquals("UTF-16LE", parsed.encoding)
        assertEquals("第一章 开始", parsed.chapterTitles.first())
        assertTrue(parsed.chapters.first().plainText.contains("你好，世界。"))
    }

    @Test
    fun noHeadingsFallsBackToSyntheticSections() {
        val paragraph = "这是一个没有任何章节标题的长文本段落，用来测试自动分节功能是否可靠。".repeat(3)
        val content = (1..260).joinToString("\n") { paragraph }
        val f = tempFile("long.txt", content.toByteArray(Charsets.UTF_8))
        val parsed = TxtParser.parse(f, "长文.txt")
        assertTrue("应拆成多个合成章节", parsed.chapters.size >= 2)
        assertEquals("第 1 节", parsed.chapterTitles.first())
        assertTrue(parsed.chapters.all { it.charLen <= 16_400 })
        val total = parsed.chapters.sumOf { it.charLen }
        assertTrue(total > 20_000)
    }

    @Test
    fun untitledPrefaceBeforeFirstHeadingBecomesPrefaceChapter() {
        val content = "这是一段作者的话。\n\n第一章 开始\n正文。\n"
        val f = tempFile("preface.txt", content.toByteArray(Charsets.UTF_8))
        val parsed = TxtParser.parse(f, "preface.txt")
        assertEquals(2, parsed.chapters.size)
        assertEquals("前言", parsed.chapterTitles.first())
        assertEquals("第一章 开始", parsed.chapterTitles[1])
    }

    @Test
    fun longLineIsSplitAndBlankFileRejected() {
        val long = "长".repeat(2600)
        val f = tempFile("line.txt", "第一章\n$long\n".toByteArray(Charsets.UTF_8))
        val parsed = TxtParser.parse(f, "line.txt")
        assertEquals(3, parsed.chapters.first().blocks.size) // heading + two paragraph pieces (1500 + 1100)
        val pieces = parsed.chapters.first().blocks.drop(1)
        assertTrue(pieces.all { it.spans.sumOf { s -> s.text.length } <= 1500 })
        assertEquals(2600, pieces.sumOf { it.spans.sumOf { s -> s.text.length } })

        val empty = tempFile("empty.txt", ByteArray(0))
        var failed = false
        try {
            TxtParser.parse(empty, "empty.txt")
        } catch (e: TxtParseException) {
            failed = true
        }
        assertTrue(failed)
    }

    @Test
    fun canonicalTextMatchesBlocksAndPlaceholderConsistency() {
        val content = "第一章\n第一段。\n第二段。\n"
        val f = tempFile("canon.txt", content.toByteArray(Charsets.UTF_8))
        val parsed = TxtParser.parse(f, "canon.txt")
        val ch = parsed.chapters.first()
        assertEquals("第一章\n第一段。\n第二段。\n", ch.plainText)
        assertEquals(ch.plainText.length, ch.charLen)
        assertFalse(ch.blocks.any { it.type == BlockType.IMAGE })
    }
}
