package com.readnovel.app.data

import android.content.Context
import androidx.room.withTransaction
import com.readnovel.app.core.model.BookFormat
import com.readnovel.app.core.model.BookWithProgress
import com.readnovel.app.core.model.ChapterIr
import com.readnovel.app.core.model.ReadingProgress
import com.readnovel.app.core.model.SearchHit
import com.readnovel.app.core.model.Shelf
import com.readnovel.app.core.util.TextUtil
import com.readnovel.app.data.db.AppDatabase
import com.readnovel.app.data.db.BookEntity
import com.readnovel.app.data.db.BookRow
import com.readnovel.app.data.db.BookShelfEntity
import com.readnovel.app.data.db.BookmarkDao
import com.readnovel.app.data.db.BookmarkEntity
import com.readnovel.app.data.db.ChapterDao
import com.readnovel.app.data.db.ChapterEntity
import com.readnovel.app.data.db.ProgressDao
import com.readnovel.app.data.db.ProgressEntity
import com.readnovel.app.data.db.ShelfEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

class LibraryRepository(
    context: Context,
    private val db: AppDatabase,
) {
    private val appContext = context.applicationContext
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val bookDao = db.bookDao()
    private val chapterDao = db.chapterDao()
    private val progressDao = db.progressDao()
    private val bookmarkDao = db.bookmarkDao()
    private val shelfDao = db.shelfDao()

    val libraryDir: File = File(appContext.filesDir, "library").apply { mkdirs() }

    private val chapterCache = object : LinkedHashMap<Pair<String, Int>, ChapterIr>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<String, Int>, ChapterIr>?): Boolean = size > 4
    }

    fun bookDir(bookId: String): File = File(libraryDir, bookId)
    fun chaptersDir(bookId: String): File = File(bookDir(bookId), "chapters")
    fun assetsDir(bookId: String): File = File(bookDir(bookId), "assets")
    fun irFile(bookId: String, idx: Int): File = File(chaptersDir(bookId), "%05d.json.gz".format(idx))

    fun observeLibrary(): Flow<List<BookWithProgress>> =
        combine(bookDao.observeLibrary(), shelfDao.observeMemberships()) { rows, memberships ->
            val byBook = memberships.groupBy({ it.bookId }, { it.shelfId })
            rows.map { row -> row.toModel(byBook[row.book.id]?.toSet().orEmpty()) }
        }

    private fun BookRow.toModel(shelfIds: Set<String>): BookWithProgress {
        val p = if (pChapter != null && pOffset != null && pPercent != null && pUpdatedAt != null) {
            ReadingProgress(pChapter, pOffset, pExcerpt.orEmpty(), pPercent, pUpdatedAt)
        } else null
        return BookWithProgress(
            id = book.id,
            title = book.title,
            author = book.author,
            format = if (book.format == BookFormat.EPUB.name) BookFormat.EPUB else BookFormat.TXT,
            coverFile = book.coverFile,
            totalChars = book.totalChars,
            chapterCount = book.chapterCount,
            addedAt = book.addedAt,
            lastOpenedAt = book.lastOpenedAt,
            isPlaceholder = book.isPlaceholder,
            progress = p,
            shelfIds = shelfIds,
        )
    }

    suspend fun getBook(bookId: String): BookEntity? = withContext(Dispatchers.IO) { bookDao.getBook(bookId) }
    suspend fun findByHash(hash: String): BookEntity? = withContext(Dispatchers.IO) { bookDao.findByHash(hash) }
    suspend fun getChapters(bookId: String): List<ChapterEntity> = withContext(Dispatchers.IO) { chapterDao.getChapters(bookId) }
    suspend fun getProgress(bookId: String): ProgressEntity? = withContext(Dispatchers.IO) { progressDao.get(bookId) }
    suspend fun getProgressAll(): List<ProgressEntity> = withContext(Dispatchers.IO) { progressDao.getAll() }
    suspend fun getBookmarksAll(): List<BookmarkEntity> = withContext(Dispatchers.IO) { bookmarkDao.getAll() }
    suspend fun getAllBooks(): List<BookEntity> = withContext(Dispatchers.IO) { bookDao.getAll() }
    suspend fun getAllChapters(bookId: String): List<ChapterEntity> = withContext(Dispatchers.IO) { chapterDao.getChapters(bookId) }

    fun observeBookmarks(bookId: String): Flow<List<BookmarkEntity>> = bookmarkDao.observe(bookId)

    suspend fun saveProgress(
        bookId: String,
        chapterIdx: Int,
        offset: Int,
        excerpt: String,
        percent: Float,
        updatedAt: Long = System.currentTimeMillis(),
    ) = withContext(Dispatchers.IO) {
        progressDao.upsert(
            ProgressEntity(
                bookId = bookId,
                chapterIdx = chapterIdx,
                charOffset = offset,
                excerpt = excerpt,
                percent = percent.coerceIn(0f, 1f),
                updatedAt = updatedAt,
            ),
        )
    }

    suspend fun touchOpened(bookId: String, ts: Long = System.currentTimeMillis()) =
        withContext(Dispatchers.IO) { bookDao.touch(bookId, ts) }

    suspend fun addBookmark(book: BookEntity, chapterIdx: Int, chapterTitle: String, offset: Int, excerpt: String): BookmarkEntity =
        withContext(Dispatchers.IO) {
            val entity = BookmarkEntity(
                id = java.util.UUID.randomUUID().toString(),
                bookId = book.id,
                chapterIdx = chapterIdx,
                charOffset = offset,
                excerpt = excerpt,
                chapterTitle = chapterTitle,
                createdAt = System.currentTimeMillis(),
            )
            bookmarkDao.upsert(entity)
            entity
        }

    suspend fun removeBookmark(id: String) = withContext(Dispatchers.IO) { bookmarkDao.delete(id) }

    suspend fun deleteBook(bookId: String) = withContext(Dispatchers.IO) {
        bookDao.deleteBook(bookId) // chapters/progress/bookmarks cascade
        bookDir(bookId).deleteRecursively()
        synchronized(chapterCache) { chapterCache.keys.removeAll { it.first == bookId } }
    }

    // ----- chapter content (gzip JSON IR) -----

    suspend fun writeChapter(bookId: String, idx: Int, chapter: ChapterIr) = withContext(Dispatchers.IO) {
        val dir = chaptersDir(bookId).apply { mkdirs() }
        val tmp = File(dir, "%05d.tmp".format(idx))
        GZIPOutputStream(FileOutputStream(tmp)).use { out ->
            out.write(json.encodeToString(chapter).toByteArray(Charsets.UTF_8))
        }
        if (!tmp.renameTo(irFile(bookId, idx))) {
            tmp.delete()
            throw java.io.IOException("无法写入章节缓存")
        }
    }

    suspend fun loadChapter(bookId: String, idx: Int): ChapterIr = withContext(Dispatchers.IO) {
        val key = bookId to idx
        synchronized(chapterCache) { chapterCache[key] }?.let { return@withContext it }
        val file = irFile(bookId, idx)
        if (!file.isFile) throw java.io.IOException("章节文件缺失：$idx")
        val text = GZIPInputStream(FileInputStream(file)).bufferedReader(Charsets.UTF_8).use { it.readText() }
        val chapter = json.decodeFromString<ChapterIr>(text)
        synchronized(chapterCache) { chapterCache[key] = chapter }
        chapter
    }

    // ----- persistence used by importer / backup -----

    /**
     * Atomically commits an imported book. When [replacePlaceholder] is true the existing row (same id) is updated
     * in place so restored progress and bookmarks survive, and any old chapter rows are replaced.
     */
    suspend fun commitImportedBook(book: BookEntity, chapters: List<ChapterEntity>, replacePlaceholder: Boolean) =
        withContext(Dispatchers.IO) {
            db.withTransaction {
                if (replacePlaceholder) {
                    chapterDao.deleteForBook(book.id)
                    bookDao.fillPlaceholder(
                        id = book.id,
                        title = book.title,
                        author = book.author,
                        format = book.format,
                        hash = book.sourceHash,
                        size = book.fileSize,
                        chars = book.totalChars,
                        count = book.chapterCount,
                        cover = book.coverFile,
                        sourceName = book.sourceName,
                        lastOpened = book.lastOpenedAt,
                    )
                } else {
                    bookDao.upsert(book)
                }
                chapterDao.insertAll(chapters)
            }
        }

    suspend fun upsertBook(book: BookEntity) = withContext(Dispatchers.IO) { bookDao.upsert(book) }
    suspend fun fillPlaceholder(book: BookEntity) = withContext(Dispatchers.IO) {
        bookDao.fillPlaceholder(
            id = book.id,
            title = book.title,
            author = book.author,
            format = book.format,
            hash = book.sourceHash,
            size = book.fileSize,
            chars = book.totalChars,
            count = book.chapterCount,
            cover = book.coverFile,
            sourceName = book.sourceName,
            lastOpened = book.lastOpenedAt,
        )
    }
    suspend fun insertChapters(chapters: List<ChapterEntity>) = withContext(Dispatchers.IO) { chapterDao.insertAll(chapters) }
    suspend fun deleteChapters(bookId: String) = withContext(Dispatchers.IO) { chapterDao.deleteForBook(bookId) }
    suspend fun upsertProgress(entity: ProgressEntity) = withContext(Dispatchers.IO) { progressDao.upsert(entity) }
    suspend fun upsertBookmark(entity: BookmarkEntity) = withContext(Dispatchers.IO) { bookmarkDao.upsert(entity) }

    // ----- bookshelves (书柜) -----

    fun observeShelves(): Flow<List<Shelf>> =
        shelfDao.observeShelves().map { rows -> rows.map { Shelf(it.id, it.name, it.createdAt, it.bookCount) } }

    suspend fun getShelvesAll(): List<ShelfEntity> = withContext(Dispatchers.IO) { shelfDao.getAll() }

    suspend fun getShelf(id: String): ShelfEntity? = withContext(Dispatchers.IO) { shelfDao.get(id) }

    suspend fun getMembershipsAll(): List<BookShelfEntity> = withContext(Dispatchers.IO) { shelfDao.getMemberships() }

    suspend fun shelfIdsForBook(bookId: String): List<String> = withContext(Dispatchers.IO) { shelfDao.shelfIdsForBook(bookId) }

    /** Creates a shelf after validating its name. Names are unique (case-insensitive) and at most 20 characters. */
    suspend fun createShelf(rawName: String): Result<Shelf> = withContext(Dispatchers.IO) {
        val name = rawName.trim()
        validateShelfName(name)?.let { return@withContext Result.failure(IllegalArgumentException(it)) }
        val existing = shelfDao.getAll()
        if (existing.any { it.name.equals(name, ignoreCase = true) }) {
            return@withContext Result.failure(IllegalArgumentException("已经有同名书柜了"))
        }
        val entity = ShelfEntity(id = UUID.randomUUID().toString(), name = name, createdAt = System.currentTimeMillis())
        shelfDao.upsert(entity)
        Result.success(Shelf(entity.id, entity.name, entity.createdAt, 0))
    }

    suspend fun renameShelf(id: String, rawName: String): Result<Unit> = withContext(Dispatchers.IO) {
        val name = rawName.trim()
        validateShelfName(name)?.let { return@withContext Result.failure(IllegalArgumentException(it)) }
        val shelf = shelfDao.get(id) ?: return@withContext Result.failure(IllegalStateException("书柜不存在"))
        val duplicate = shelfDao.getAll().any { it.id != id && it.name.equals(name, ignoreCase = true) }
        if (duplicate) return@withContext Result.failure(IllegalArgumentException("已经有同名书柜了"))
        shelfDao.upsert(shelf.copy(name = name))
        Result.success(Unit)
    }

    suspend fun deleteShelf(id: String) = withContext(Dispatchers.IO) { shelfDao.delete(id) }

    /** Replaces the full set of shelves a single book belongs to. */
    suspend fun setBookShelves(bookId: String, shelfIds: Set<String>) = withContext(Dispatchers.IO) {
        db.withTransaction {
            shelfDao.deleteMembershipsForBook(bookId)
            if (shelfIds.isNotEmpty()) {
                shelfDao.insertMemberships(shelfIds.map { BookShelfEntity(bookId = bookId, shelfId = it) })
            }
        }
    }

    suspend fun addBookToShelf(bookId: String, shelfId: String): Boolean = withContext(Dispatchers.IO) {
        shelfDao.insertMemberships(listOf(BookShelfEntity(bookId = bookId, shelfId = shelfId))).firstOrNull()?.let { it != -1L } ?: false
    }

    suspend fun removeBookFromShelf(bookId: String, shelfId: String) = withContext(Dispatchers.IO) {
        shelfDao.deleteMembership(bookId, shelfId)
    }

    /** Replaces the set of books on one shelf with [bookIds]. */
    suspend fun setShelfBooks(shelfId: String, bookIds: Set<String>) = withContext(Dispatchers.IO) {
        db.withTransaction {
            shelfDao.deleteMembershipsForShelf(shelfId)
            if (bookIds.isNotEmpty()) {
                shelfDao.insertMemberships(bookIds.map { BookShelfEntity(bookId = it, shelfId = shelfId) })
            }
        }
    }

    private fun validateShelfName(name: String): String? = when {
        name.isEmpty() -> "请输入书柜名称"
        name.length > 20 -> "书柜名称不能超过 20 个字"
        else -> null
    }

    // ----- search -----

    suspend fun searchBook(bookId: String, rawQuery: String, limit: Int = 100): List<SearchHit> = withContext(Dispatchers.IO) {
        val query = rawQuery.trim()
        if (query.isEmpty()) return@withContext emptyList()
        val chapters = chapterDao.getChapters(bookId)
        val hits = ArrayList<SearchHit>()
        for (ch in chapters) {
            if (hits.size >= limit) break
            val ir = try {
                loadChapter(bookId, ch.idx)
            } catch (_: Exception) {
                continue
            }
            val text = ir.plainText
            var from = 0
            var perChapter = 0
            while (hits.size < limit && perChapter < 20) {
                val idx = text.indexOf(query, from, ignoreCase = true)
                if (idx < 0) break
                val rawStart = (idx - 26).coerceAtLeast(0)
                val rawEnd = (idx + query.length + 50).coerceAtMost(text.length)
                val raw = text.substring(rawStart, rawEnd)
                val snippet = (if (rawStart > 0) "…" else "") + TextUtil.cleanSnippet(raw, 96) + (if (rawEnd < text.length) "…" else "")
                hits.add(SearchHit(ch.idx, ch.title, idx, snippet))
                perChapter++
                from = idx + maxOf(1, query.length)
            }
        }
        hits
    }
}
