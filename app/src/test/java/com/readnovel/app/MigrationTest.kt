package com.readnovel.app

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.readnovel.app.data.db.AppDatabase
import com.readnovel.app.data.db.BookShelfEntity
import com.readnovel.app.data.db.ShelfEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

/**
 * v1.0.0 shipped with database version 1. Upgrading to v1.1.0 must keep every book / progress /
 * bookmark row and add the two bookshelf tables via [AppDatabase.MIGRATION_1_2].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class MigrationTest {
    @Test
    fun migrate1To2KeepsExistingDataAndAddsShelfTables() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath("migration-v1.db")
        dbFile.parentFile?.mkdirs()
        dbFile.delete()
        val legacy = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        legacy.use { db ->
            // Schema exactly as exported in app/schemas/.../1.json (version 1).
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `books` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `author` TEXT NOT NULL, " +
                    "`format` TEXT NOT NULL, `sourceHash` TEXT NOT NULL, `fileSize` INTEGER NOT NULL, `totalChars` INTEGER NOT NULL, " +
                    "`chapterCount` INTEGER NOT NULL, `coverFile` TEXT, `sourceName` TEXT NOT NULL, `addedAt` INTEGER NOT NULL, " +
                    "`lastOpenedAt` INTEGER, `isPlaceholder` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_books_sourceHash` ON `books` (`sourceHash`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `chapters` (`bookId` TEXT NOT NULL, `idx` INTEGER NOT NULL, `title` TEXT NOT NULL, " +
                    "`charStart` INTEGER NOT NULL, `charLen` INTEGER NOT NULL, `level` INTEGER NOT NULL, PRIMARY KEY(`bookId`, `idx`), " +
                    "FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_chapters_bookId` ON `chapters` (`bookId`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `progress` (`bookId` TEXT NOT NULL, `chapterIdx` INTEGER NOT NULL, `charOffset` INTEGER NOT NULL, " +
                    "`excerpt` TEXT NOT NULL, `percent` REAL NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`bookId`), " +
                    "FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `bookmarks` (`id` TEXT NOT NULL, `bookId` TEXT NOT NULL, `chapterIdx` INTEGER NOT NULL, " +
                    "`charOffset` INTEGER NOT NULL, `excerpt` TEXT NOT NULL, `chapterTitle` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`id`), FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_bookmarks_bookId` ON `bookmarks` (`bookId`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '7571b5a51fd3ea3e874fa87c93f4f395')")

            db.execSQL(
                "INSERT INTO books (id,title,author,format,sourceHash,fileSize,totalChars,chapterCount,coverFile,sourceName,addedAt,lastOpenedAt,isPlaceholder) " +
                    "VALUES ('old-book','旧书','旧作者','TXT','old-hash',10,100,1,NULL,'old.txt',1000,2000,0)",
            )
            db.execSQL("INSERT INTO chapters (bookId,idx,title,charStart,charLen,level) VALUES ('old-book',0,'第一章',0,100,0)")
            db.execSQL("INSERT INTO progress (bookId,chapterIdx,charOffset,excerpt,percent,updatedAt) VALUES ('old-book',0,42,'旧摘录',0.4,3000)")
            db.execSQL("INSERT INTO bookmarks (id,bookId,chapterIdx,charOffset,excerpt,chapterTitle,createdAt) VALUES ('bm-1','old-book',0,10,'书签摘录','第一章',2500)")
            db.version = 1
        }

        val db = Room.databaseBuilder(context, AppDatabase::class.java, "migration-v1.db")
            .addMigrations(AppDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()
        try {
            runBlocking {
                val book = db.bookDao().getBook("old-book")
                assertNotNull(book)
                assertEquals("旧书", book!!.title)
                assertEquals(42, db.progressDao().get("old-book")?.charOffset)
                assertEquals(1, db.bookmarkDao().getAll().size)

                // New shelf tables work against migrated data.
                db.shelfDao().upsert(ShelfEntity("shelf-1", "玄幻", 1L))
                db.shelfDao().insertMemberships(listOf(BookShelfEntity("old-book", "shelf-1")))
                assertEquals(listOf("shelf-1"), db.shelfDao().shelfIdsForBook("old-book"))
                assertEquals(1, db.shelfDao().getAll().size)
            }
        } finally {
            db.close()
        }
    }
}
