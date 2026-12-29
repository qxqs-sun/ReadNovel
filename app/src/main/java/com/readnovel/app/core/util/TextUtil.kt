package com.readnovel.app.core.util

import com.readnovel.app.core.model.BlockType
import com.readnovel.app.core.model.ChapterIr
import com.readnovel.app.core.model.IrBlock
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

object TextUtil {
    const val IMAGE_PLACEHOLDER = '\uFFFC'

    /** Canonical plain text of a chapter. Offsets used by locators, search and layout all refer to this string. */
    fun plainText(blocks: List<IrBlock>): String = buildString {
        for (block in blocks) {
            when (block.type) {
                BlockType.PARAGRAPH, BlockType.HEADING -> {
                    for (span in block.spans) append(span.text)
                    append('\n')
                }
                BlockType.IMAGE -> {
                    append(IMAGE_PLACEHOLDER)
                    append('\n')
                }
                BlockType.DIVIDER -> append('\n')
            }
        }
    }

    fun chapter(blocks: List<IrBlock>): ChapterIr = ChapterIr(blocks = blocks, plainText = plainText(blocks))

    fun excerptBefore(text: String, offset: Int, max: Int = 32): String {
        val end = offset.coerceIn(0, text.length)
        val start = (end - max).coerceAtLeast(0)
        return text.substring(start, end)
            .replace(IMAGE_PLACEHOLDER, ' ')
            .replace('\n', ' ')
            .replace('\r', ' ')
            .trim()
    }

    fun cleanSnippet(text: String, max: Int = 70): String {
        val s = text.replace(IMAGE_PLACEHOLDER, ' ').replace('\n', ' ').replace('\r', ' ')
            .replace(Regex("\\s+"), " ").trim()
        return if (s.length <= max) s else s.take(max) + "…"
    }

    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun formatPercent(percent: Float): String {
        val p = (percent.coerceIn(0f, 1f) * 1000f).toInt() / 10f
        return if (p >= 100f) "100%" else "%.1f%%".format(p)
    }

    fun sanitizeFileName(name: String, fallback: String): String {
        val base = name.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[\\\\:*?\"<>|\\u0000-\\u001F]"), "_").trim().trim('.')
            .take(80)
        return base.ifBlank { fallback }
    }

    fun baseName(name: String): String {
        val f = name.substringAfterLast('/').substringAfterLast('\\')
        val dot = f.lastIndexOf('.')
        return (if (dot > 0) f.substring(0, dot) else f).trim().ifBlank { "未命名" }
    }
}
