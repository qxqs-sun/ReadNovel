package com.readnovel.app.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import com.readnovel.app.core.model.BookFormat
import com.readnovel.app.core.model.ChapterIr
import com.readnovel.app.core.util.TextUtil
import com.readnovel.app.data.db.BookEntity
import com.readnovel.app.data.db.ChapterEntity
import com.readnovel.app.format.EpubParser
import com.readnovel.app.format.TxtParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import java.util.zip.GZIPOutputStream

sealed interface ImportOutcome {
    data class Imported(val bookId: String, val title: String, val mergedPlaceholder: Boolean) : ImportOutcome
    data class Duplicate(val bookId: String, val title: String) : ImportOutcome
    data class Failed(val name: String, val message: String) : ImportOutcome
}

class BookImporter(
    private val repo: LibraryRepository,
    private val resolver: ContentResolver,
) {
    private val importMutex = Mutex()
    private val json = Json { encodeDefaults = false; ignoreUnknownKeys = true }

    private data class ParsedBook(
        val title: String,
        val author: String,
        val format: BookFormat,
        val chapters: List<ChapterIr>,
        val chapterTitles: List<String>,
        val coverBytes: ByteArray?,
        val assets: Map<String, ByteArray>,
    )

    suspend fun importUri(uri: Uri): ImportOutcome = importMutex.withLock {
        withContext(Dispatchers.IO) {
            var displayName = "未命名"
            try {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) displayName = c.getString(idx) ?: displayName
                    }
                }
            } catch (_: Exception) {
                // Fall back to a generic name; content sniffing still decides the format.
            }
            displayName = TextUtil.sanitizeFileName(displayName, "book.txt")

            val tmpId = UUID.randomUUID().toString()
            val tmpDir = File(repo.libraryDir, ".tmp-$tmpId")
            try {
                if (!tmpDir.mkdirs()) throw IOException("无法创建临时目录")
                val source = File(tmpDir, "source.bin")
                var size = 0L
                val digest = java.security.MessageDigest.getInstance("SHA-256")
                resolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(source).use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            size += n
                            if (size > 1024L * 1024 * 1024) throw IOException("文件超过 1 GB，暂不支持")
                            digest.update(buf, 0, n)
                            out.write(buf, 0, n)
                        }
                    }
                } ?: throw IOException("无法读取文件")
                if (size == 0L) throw IOException("文件为空")
                val hash = digest.digest().joinToString("") { "%02x".format(it) }

                val magic = ByteArray(4)
                source.inputStream().use { it.read(magic) }
                val isZip = magic[0] == 0x50.toByte() && magic[1] == 0x4B.toByte() && (magic[2] == 0x03.toByte() || magic[2] == 0x05.toByte() || magic[2] == 0x07.toByte())
                val lowerName = displayName.lowercase()
                if (!isZip && (magic[0] == '%'.code.toByte() && magic[1] == 'P'.code.toByte() && magic[2] == 'D'.code.toByte() && magic[3] == 'F'.code.toByte())) {
                    throw IOException("暂不支持 PDF（计划在后续版本提供）")
                }
                if (!isZip) {
                    val sample = ByteArray(minOf(size, 8192L).toInt())
                    source.inputStream().use { it.read(sample) }
                    if (sample.any { it == 0.toByte() } && !(sample.size >= 2 && ((sample[0] == 0xFF.toByte() && sample[1] == 0xFE.toByte()) || (sample[0] == 0xFE.toByte() && sample[1] == 0xFF.toByte())))) {
                        throw IOException("不是可识别的文本或 EPUB 文件")
                    }
                }

                val existing = repo.findByHash(hash)
                if (existing != null && !existing.isPlaceholder) {
                    tmpDir.deleteRecursively()
                    return@withContext ImportOutcome.Duplicate(existing.id, existing.title)
                }
                val placeholder = existing?.takeIf { it.isPlaceholder }
                val bookId = placeholder?.id ?: UUID.randomUUID().toString()

                val parsed: ParsedBook = if (isZip || lowerName.endsWith(".epub")) {
                    try {
                        val p = EpubParser.parse(source, TextUtil.baseName(displayName))
                        ParsedBook(p.title, p.author, BookFormat.EPUB, p.chapters, p.chapterTitles, p.coverBytes, p.assets)
                    } catch (e: Exception) {
                        throw IOException(e.message ?: "EPUB 解析失败")
                    }
                } else {
                    try {
                        val p = TxtParser.parse(source, displayName)
                        ParsedBook(p.title, "未知作者", BookFormat.TXT, p.chapters, p.chapterTitles, null, emptyMap())
                    } catch (e: Exception) {
                        throw IOException(e.message ?: "TXT 解析失败")
                    }
                }
                if (parsed.chapters.isEmpty()) throw IOException("没有可阅读的章节")

                // Write normalized chapters, assets and cover inside the temp directory first.
                val chaptersDir = File(tmpDir, "chapters").apply { mkdirs() }
                parsed.chapters.forEachIndexed { idx, chapter ->
                    GZIPOutputStream(FileOutputStream(File(chaptersDir, "%05d.json.gz".format(idx)))).use { out ->
                        out.write(json.encodeToString(chapter).toByteArray(Charsets.UTF_8))
                    }
                }
                if (parsed.assets.isNotEmpty()) {
                    val assetsDir = File(tmpDir, "assets").apply { mkdirs() }
                    for ((name, bytes) in parsed.assets) {
                        File(assetsDir, name).writeBytes(bytes)
                    }
                }
                val coverRel = parsed.coverBytes?.takeIf { it.isNotEmpty() }?.let { bytes ->
                    File(tmpDir, "cover.img").writeBytes(bytes)
                    "cover.img"
                }

                val now = System.currentTimeMillis()
                val chapterEntities = ArrayList<ChapterEntity>(parsed.chapters.size)
                var charStart = 0
                parsed.chapters.forEachIndexed { idx, ch ->
                    chapterEntities.add(
                        ChapterEntity(
                            bookId = bookId,
                            idx = idx,
                            title = parsed.chapterTitles.getOrElse(idx) { "第 ${idx + 1} 章" },
                            charStart = charStart,
                            charLen = ch.charLen,
                        ),
                    )
                    charStart += ch.charLen
                }
                val book = BookEntity(
                    id = bookId,
                    title = parsed.title.ifBlank { TextUtil.baseName(displayName) },
                    author = parsed.author,
                    format = parsed.format.name,
                    sourceHash = hash,
                    fileSize = size,
                    totalChars = charStart,
                    chapterCount = parsed.chapters.size,
                    coverFile = coverRel,
                    sourceName = displayName,
                    addedAt = placeholder?.addedAt ?: now,
                    lastOpenedAt = placeholder?.lastOpenedAt,
                    isPlaceholder = false,
                )

                val finalDir = repo.bookDir(bookId)
                if (finalDir.exists()) finalDir.deleteRecursively()
                if (!tmpDir.renameTo(finalDir)) {
                    throw IOException("无法保存书籍文件")
                }
                try {
                    repo.commitImportedBook(book, chapterEntities, replacePlaceholder = placeholder != null)
                } catch (e: Exception) {
                    finalDir.deleteRecursively()
                    throw IOException("保存书籍信息失败", e)
                }
                ImportOutcome.Imported(bookId, book.title, placeholder != null)
            } catch (e: Exception) {
                tmpDir.deleteRecursively()
                ImportOutcome.Failed(displayName, friendlyMessage(e))
            }
        }
    }

    private fun friendlyMessage(e: Exception): String {
        val msg = e.message?.takeIf { it.isNotBlank() } ?: "导入失败"
        return when {
            e is java.io.FileNotFoundException || e is SecurityException -> "无法访问该文件"
            msg.contains("ENOSPC", true) || msg.contains("space", true) -> "存储空间不足"
            else -> msg
        }
    }
}
