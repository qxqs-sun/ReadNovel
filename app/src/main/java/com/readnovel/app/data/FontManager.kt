package com.readnovel.app.data

import android.content.ContentResolver
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import com.readnovel.app.core.util.TextUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class FontItem(val id: String, val name: String)

class FontManager(private val filesDir: File) {
    private val fontsDir = File(filesDir, "fonts").apply { mkdirs() }

    fun listFonts(): List<FontItem> =
        fontsDir.listFiles()
            ?.filter { it.isFile && it.length() > 0 }
            ?.sortedBy { it.name.lowercase() }
            ?.map { FontItem(it.name, it.nameWithoutExtension) }
            ?: emptyList()

    fun typeface(fontId: String): Typeface? {
        if (fontId.isBlank()) return null
        val file = File(fontsDir, fontId)
        if (!file.isFile) return null
        return try {
            Typeface.createFromFile(file)
        } catch (_: Exception) {
            null
        }
    }

    fun deleteFont(fontId: String): Boolean {
        if (fontId.isBlank()) return false
        val file = File(fontsDir, fontId)
        return file.isFile && file.delete()
    }

    suspend fun importFont(resolver: ContentResolver, uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        try {
            var displayName = "font.ttf"
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) displayName = c.getString(0) ?: displayName
            }
            val bytes = resolver.openInputStream(uri)?.use { input ->
                val buf = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(32 * 1024)
                var total = 0
                while (true) {
                    val n = input.read(chunk)
                    if (n < 0) break
                    total += n
                    if (total > 20 * 1024 * 1024) throw IllegalStateException("字体文件超过 20 MB")
                    buf.write(chunk, 0, n)
                }
                buf.toByteArray()
            } ?: throw IllegalStateException("无法读取字体文件")
            if (bytes.isEmpty()) throw IllegalStateException("字体文件为空")
            val lower = displayName.lowercase()
            val ext = when {
                lower.endsWith(".otf") -> "otf"
                lower.endsWith(".ttc") -> "ttc"
                else -> "ttf"
            }
            var base = TextUtil.sanitizeFileName(displayName.substringBeforeLast('.'), "font")
            if (base.length > 40) base = base.take(40)
            var target = File(fontsDir, "$base.$ext")
            var n = 2
            while (target.exists()) {
                target = File(fontsDir, "$base-$n.$ext")
                n++
            }
            val tmp = File(fontsDir, ".tmp-${System.nanoTime()}.$ext")
            tmp.writeBytes(bytes)
            try {
                Typeface.createFromFile(tmp)
            } catch (e: Exception) {
                tmp.delete()
                throw IllegalStateException("无法解析该字体文件")
            }
            if (!tmp.renameTo(target)) {
                tmp.delete()
                throw IllegalStateException("保存字体失败")
            }
            Result.success(target.name)
        } catch (e: Exception) {
            Result.failure(IllegalStateException(e.message ?: "导入字体失败"))
        }
    }
}
