package com.readnovel.app.format

import com.readnovel.app.core.model.BlockStyle
import com.readnovel.app.core.model.BlockType
import com.readnovel.app.core.model.ChapterIr
import com.readnovel.app.core.model.IrBlock
import com.readnovel.app.core.model.IrSpan
import com.readnovel.app.core.util.TextUtil
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

class TxtParseException(message: String) : Exception(message)

object TxtParser {
    private val chapterPatterns = listOf(
        Regex("""^第[0-9０-９零〇一二三四五六七八九十百千万两]{1,10}[章回节卷部篇集][^\n]{0,30}$"""),
        Regex("""^(序章|序言|楔子|引子|前言|后记|尾声|终章|番外)[^\n]{0,20}$"""),
        Regex("""^(Chapter[ \t]+[0-9]+|CHAPTER[ \t]+[IVXLC]+)[^\n]{0,40}$"""),
    )

    data class ParsedTxt(
        val title: String,
        val encoding: String,
        val chapters: List<ChapterIr>,
        val chapterTitles: List<String>,
    )

    fun detectCharset(file: File): Charset {
        val size = minOf(file.length(), 64L * 1024L).toInt()
        val head = ByteArray(size)
        FileInputStream(file).use { input ->
            var read = 0
            while (read < size) {
                val n = input.read(head, read, size - read)
                if (n < 0) break
                read += n
            }
        }
        return detectCharset(head)
    }

    private fun detectCharset(bytes: ByteArray): Charset {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return Charsets.UTF_8
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return Charsets.UTF_16LE
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return Charsets.UTF_16BE
        }
        // Strict UTF-8 validation over the sample. endOfInput=false allows a truncated trailing character.
        return try {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            val out = java.nio.CharBuffer.allocate(bytes.size + 16)
            val result = decoder.decode(ByteBuffer.wrap(bytes), out, false)
            if (result.isError) Charset.forName("GB18030") else Charsets.UTF_8
        } catch (_: Exception) {
            Charset.forName("GB18030")
        }
    }

    fun parse(file: File, displayName: String): ParsedTxt {
        if (file.length() == 0L) throw TxtParseException("文件为空")
        val charset = detectCharset(file)
        val bookTitle = TextUtil.baseName(displayName)
        val rawChapters = ArrayList<RawChapter>()
        var current = RawChapter(null, ArrayList())
        var totalChars = 0L

        BufferedReader(InputStreamReader(FileInputStream(file), charset), 64 * 1024).use { reader ->
            var first = true
            while (true) {
                var line = reader.readLine() ?: break
                if (first) {
                    first = false
                    line = line.removePrefix("\uFEFF")
                }
                val text = line.trimEnd().trimStart(' ', '\t', '\u3000')
                if (text.isEmpty()) continue
                if (text.length <= 44 && chapterPatterns.any { it.matches(text) }) {
                    if (current.blocks.isNotEmpty()) rawChapters.add(current)
                    val blocks = ArrayList<IrBlock>()
                    blocks.add(headingBlock(text))
                    current = RawChapter(text, blocks)
                    continue
                }
                if (text.length > 2000) {
                    for (piece in splitLongLine(text)) {
                        current.blocks.add(paragraphBlock(piece))
                        totalChars += piece.length + 1
                    }
                } else {
                    current.blocks.add(paragraphBlock(text))
                    totalChars += text.length + 1
                }
                if (current.blocks.size > 5000 || totalChars > 200_000_000L) {
                    throw TxtParseException("文件内容过大或格式异常")
                }
            }
        }
        if (current.blocks.isNotEmpty()) rawChapters.add(current)
        if (rawChapters.isEmpty()) throw TxtParseException("没有可阅读的文本")

        val chapters = ArrayList<ChapterIr>()
        val titles = ArrayList<String>()
        if (rawChapters.size == 1 && rawChapters[0].title == null) {
            val chunks = splitByCharLimit(rawChapters[0].blocks, 16_000)
            if (chunks.size == 1) {
                chapters.add(TextUtil.chapter(chunks[0]))
                titles.add("正文")
            } else {
                chunks.forEachIndexed { idx, chunkBlocks ->
                    chapters.add(TextUtil.chapter(chunkBlocks))
                    titles.add("第 ${idx + 1} 节")
                }
            }
        } else {
            rawChapters.forEachIndexed { idx, raw ->
                if (raw.title == null) {
                    val label = if (idx == 0) "前言" else "未命名章节"
                    val blocks = ArrayList<IrBlock>()
                    blocks.add(headingBlock(label))
                    blocks.addAll(raw.blocks)
                    chapters.add(TextUtil.chapter(blocks))
                    titles.add(label)
                } else {
                    chapters.add(TextUtil.chapter(raw.blocks))
                    titles.add(raw.title)
                }
            }
        }
        return ParsedTxt(bookTitle, charset.name(), chapters, titles)
    }

    private data class RawChapter(val title: String?, val blocks: ArrayList<IrBlock>)

    private fun headingBlock(text: String): IrBlock = IrBlock(
        type = BlockType.HEADING,
        spans = listOf(IrSpan(text)),
        style = BlockStyle(headingLevel = 1, firstLineIndentEm = 0f, marginTopEm = 0.8f, marginBottomEm = 0.8f),
    )

    private fun paragraphBlock(text: String): IrBlock = IrBlock(
        type = BlockType.PARAGRAPH,
        spans = listOf(IrSpan(text)),
    )

    private fun splitLongLine(line: String): List<String> {
        if (line.length <= 2000) return listOf(line)
        val punct = "。！？!?；;…」』”\""
        val out = ArrayList<String>()
        var start = 0
        while (start < line.length) {
            var end = minOf(line.length, start + 1500)
            if (end < line.length) {
                var cut = -1
                for (i in end downTo start + 800) {
                    if (punct.indexOf(line[i]) >= 0) {
                        cut = i + 1
                        break
                    }
                }
                if (cut > start) end = cut
            }
            out.add(line.substring(start, end))
            start = end
        }
        return out
    }

    private fun splitByCharLimit(blocks: List<IrBlock>, limit: Int): List<List<IrBlock>> {
        val chunks = ArrayList<ArrayList<IrBlock>>()
        var chunk = ArrayList<IrBlock>()
        var len = 0
        for (b in blocks) {
            val l = b.spans.sumOf { it.text.length } + 1
            if (chunk.isNotEmpty() && len + l > limit) {
                chunks.add(chunk)
                chunk = ArrayList()
                len = 0
            }
            chunk.add(b)
            len += l
        }
        if (chunk.isNotEmpty()) chunks.add(chunk)
        return chunks
    }
}
