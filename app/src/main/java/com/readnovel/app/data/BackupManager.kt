package com.readnovel.app.data

import android.content.ContentResolver
import android.net.Uri
import com.readnovel.app.BuildConfig
import com.readnovel.app.core.model.ReadingSettings
import com.readnovel.app.data.db.BookEntity
import com.readnovel.app.data.db.BookmarkEntity
import com.readnovel.app.data.db.ProgressEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@Serializable
data class BackupManifest(
    val schemaVersion: Int = 2,
    val appVersion: String = "",
    val exportedAt: Long = 0,
    val bookCount: Int = 0,
    val progressCount: Int = 0,
    val bookmarkCount: Int = 0,
    val shelfCount: Int = 0,
    val membershipCount: Int = 0,
)

@Serializable
data class BackupBook(
    val id: String,
    val title: String,
    val author: String,
    val format: String,
    val sourceHash: String,
    val fileSize: Long = 0,
    val totalChars: Int = 0,
    val chapterCount: Int = 0,
    val addedAt: Long = 0,
    val lastOpenedAt: Long? = null,
    val sourceName: String = "",
    val isPlaceholder: Boolean = false,
)

@Serializable
data class BackupProgress(
    val bookId: String,
    val chapterIdx: Int,
    val charOffset: Int,
    val excerpt: String = "",
    val percent: Float = 0f,
    val updatedAt: Long = 0,
)

@Serializable
data class BackupBookmark(
    val id: String,
    val bookId: String,
    val chapterIdx: Int,
    val charOffset: Int,
    val excerpt: String = "",
    val chapterTitle: String = "",
    val createdAt: Long = 0,
)

@Serializable
data class BackupShelf(
    val id: String,
    val name: String,
    val createdAt: Long = 0,
    val bookIds: List<String> = emptyList(),
)

data class RestoreReport(
    val matchedBooks: Int,
    val placeholders: Int,
    val progressRestored: Int,
    val bookmarksRestored: Int,
    val settingsRestored: Boolean,
    val shelvesRestored: Int = 0,
    val membershipsRestored: Int = 0,
)

class BackupManager(
    private val repo: LibraryRepository,
    private val settingsRepo: SettingsRepository,
    private val filesDir: File,
) {
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true; prettyPrint = true }

    suspend fun export(resolver: ContentResolver, uri: Uri): Result<BackupManifest> = withContext(Dispatchers.IO) {
        try {
            val books = repo.getAllBooks()
            val progress = repo.getProgressAll()
            val bookmarks = repo.getBookmarksAll()
            val shelves = repo.getShelvesAll()
            val memberships = repo.getMembershipsAll()
            val settings = settingsRepo.current()
            val manifest = BackupManifest(
                schemaVersion = 2,
                appVersion = BuildConfig.VERSION_NAME,
                exportedAt = System.currentTimeMillis(),
                bookCount = books.size,
                progressCount = progress.size,
                bookmarkCount = bookmarks.size,
                shelfCount = shelves.size,
                membershipCount = memberships.size,
            )
            val out = resolver.openOutputStream(uri) ?: throw IllegalStateException("无法写入备份文件")
            ZipOutputStream(out).use { zip ->
                fun put(name: String, content: String) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(content.toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                }
                put("manifest.json", json.encodeToString(manifest))
                put(
                    "books.json",
                    json.encodeToString(
                        books.map {
                            BackupBook(
                                id = it.id, title = it.title, author = it.author, format = it.format,
                                sourceHash = it.sourceHash, fileSize = it.fileSize, totalChars = it.totalChars,
                                chapterCount = it.chapterCount, addedAt = it.addedAt, lastOpenedAt = it.lastOpenedAt,
                                sourceName = it.sourceName, isPlaceholder = it.isPlaceholder,
                            )
                        },
                    ),
                )
                put(
                    "progress.json",
                    json.encodeToString(
                        progress.map {
                            BackupProgress(it.bookId, it.chapterIdx, it.charOffset, it.excerpt, it.percent, it.updatedAt)
                        },
                    ),
                )
                put(
                    "bookmarks.json",
                    json.encodeToString(
                        bookmarks.map {
                            BackupBookmark(it.id, it.bookId, it.chapterIdx, it.charOffset, it.excerpt, it.chapterTitle, it.createdAt)
                        },
                    ),
                )
                put(
                    "shelves.json",
                    json.encodeToString(
                        shelves.map { shelf ->
                            BackupShelf(
                                id = shelf.id,
                                name = shelf.name,
                                createdAt = shelf.createdAt,
                                bookIds = memberships.filter { it.shelfId == shelf.id }.map { it.bookId },
                            )
                        },
                    ),
                )
                put("settings.json", json.encodeToString(settings))
            }
            Result.success(manifest)
        } catch (e: Exception) {
            Result.failure(IllegalStateException(e.message ?: "导出备份失败"))
        }
    }

    suspend fun restore(resolver: ContentResolver, uri: Uri): Result<RestoreReport> = withContext(Dispatchers.IO) {
        try {
            val entries = HashMap<String, String>()
            var totalBytes = 0
            resolver.openInputStream(uri)?.use { input ->
                ZipInputStream(input).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        if (entry.isDirectory) continue
                        val name = entry.name.substringAfterLast('/')
                        if (name !in setOf("manifest.json", "books.json", "progress.json", "bookmarks.json", "shelves.json", "settings.json")) continue
                        val bytes = zip.readBytes()
                        totalBytes += bytes.size
                        if (totalBytes > 32 * 1024 * 1024) throw IllegalStateException("备份文件过大")
                        entries[name] = String(bytes, Charsets.UTF_8)
                    }
                }
            } ?: throw IllegalStateException("无法读取备份文件")
            val manifestText = entries["manifest.json"] ?: throw IllegalStateException("不是有效的 ReadNovel 备份（缺少 manifest.json）")
            val manifest = json.decodeFromString<BackupManifest>(manifestText)
            if (manifest.schemaVersion > 2) throw IllegalStateException("备份来自更新版本的应用，当前版本无法恢复")
            val backupBooks = entries["books.json"]?.let { json.decodeFromString<List<BackupBook>>(it) } ?: emptyList()
            val backupProgress = entries["progress.json"]?.let { json.decodeFromString<List<BackupProgress>>(it) } ?: emptyList()
            val backupBookmarks = entries["bookmarks.json"]?.let { json.decodeFromString<List<BackupBookmark>>(it) } ?: emptyList()
            val backupShelves = entries["shelves.json"]?.let { raw ->
                try {
                    json.decodeFromString<List<BackupShelf>>(raw)
                } catch (_: Exception) {
                    emptyList()
                }
            } ?: emptyList()

            var matched = 0
            var placeholders = 0
            val idMap = HashMap<String, String>()

            for (bb in backupBooks) {
                val local = repo.findByHash(bb.sourceHash)
                if (local != null) {
                    idMap[bb.id] = local.id
                    matched++
                } else {
                    val newId = UUID.randomUUID().toString()
                    val placeholder = BookEntity(
                        id = newId,
                        title = bb.title.ifBlank { "未命名" },
                        author = bb.author.ifBlank { "未知作者" },
                        format = bb.format,
                        sourceHash = bb.sourceHash,
                        fileSize = bb.fileSize,
                        totalChars = bb.totalChars,
                        chapterCount = bb.chapterCount,
                        coverFile = null,
                        sourceName = bb.sourceName,
                        addedAt = if (bb.addedAt > 0) bb.addedAt else System.currentTimeMillis(),
                        lastOpenedAt = bb.lastOpenedAt,
                        isPlaceholder = true,
                    )
                    repo.upsertBook(placeholder)
                    idMap[bb.id] = newId
                    placeholders++
                }
            }

            var progressRestored = 0
            for (bp in backupProgress) {
                val target = idMap[bp.bookId] ?: continue
                val localProgress = repo.getProgress(target)
                if (localProgress == null || bp.updatedAt > localProgress.updatedAt) {
                    repo.upsertProgress(
                        ProgressEntity(
                            bookId = target,
                            chapterIdx = bp.chapterIdx.coerceAtLeast(0),
                            charOffset = bp.charOffset.coerceAtLeast(0),
                            excerpt = bp.excerpt,
                            percent = bp.percent.coerceIn(0f, 1f),
                            updatedAt = if (bp.updatedAt > 0) bp.updatedAt else System.currentTimeMillis(),
                        ),
                    )
                    progressRestored++
                }
            }

            var bookmarksRestored = 0
            for (bm in backupBookmarks) {
                val target = idMap[bm.bookId] ?: continue
                repo.upsertBookmark(
                    BookmarkEntity(
                        id = bm.id,
                        bookId = target,
                        chapterIdx = bm.chapterIdx.coerceAtLeast(0),
                        charOffset = bm.charOffset.coerceAtLeast(0),
                        excerpt = bm.excerpt,
                        chapterTitle = bm.chapterTitle,
                        createdAt = bm.createdAt,
                    ),
                )
                bookmarksRestored++
            }

            var shelvesRestored = 0
            var membershipsRestored = 0
            if (backupShelves.isNotEmpty()) {
                val localShelves = ArrayList(repo.getShelvesAll())
                val shelfById = HashMap<String, String>()
                val shelfByName = HashMap<String, String>()
                localShelves.forEach { shelfById[it.id] = it.id; shelfByName[it.name.lowercase()] = it.id }
                for (bs in backupShelves) {
                    val name = bs.name.trim()
                    if (name.isEmpty()) continue
                    val targetId = shelfById[bs.id] ?: shelfByName[name.lowercase()] ?: run {
                        val created = repo.createShelf(name).getOrNull() ?: return@run null
                        shelvesRestored++
                        shelfById[created.id] = created.id
                        shelfByName[created.name.lowercase()] = created.id
                        created.id
                    } ?: continue
                    for (backupBookId in bs.bookIds) {
                        val bookId = idMap[backupBookId] ?: continue
                        if (repo.addBookToShelf(bookId, targetId)) membershipsRestored++
                    }
                }
            }

            var settingsRestored = false
            entries["settings.json"]?.let { raw ->
                try {
                    var settings = json.decodeFromString<ReadingSettings>(raw)
                    if (settings.fontId.isNotBlank() && !File(File(filesDir, "fonts"), settings.fontId).isFile) {
                        settings = settings.copy(fontId = "")
                    }
                    settingsRepo.replace(settings)
                    settingsRestored = true
                } catch (_: Exception) {
                    // Ignore malformed settings, restore the rest.
                }
            }

            Result.success(
                RestoreReport(
                    matchedBooks = matched,
                    placeholders = placeholders,
                    progressRestored = progressRestored,
                    bookmarksRestored = bookmarksRestored,
                    settingsRestored = settingsRestored,
                    shelvesRestored = shelvesRestored,
                    membershipsRestored = membershipsRestored,
                ),
            )
        } catch (e: Exception) {
            Result.failure(IllegalStateException(e.message ?: "恢复备份失败"))
        }
    }
}
