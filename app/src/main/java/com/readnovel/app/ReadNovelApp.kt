package com.readnovel.app

import android.app.Application
import android.content.Context
import com.readnovel.app.data.BackupManager
import com.readnovel.app.data.BookImporter
import com.readnovel.app.data.FontManager
import com.readnovel.app.data.ImportManager
import com.readnovel.app.data.LibraryRepository
import com.readnovel.app.data.SettingsRepository
import com.readnovel.app.data.db.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val database: AppDatabase = AppDatabase.build(appContext)
    val libraryRepository = LibraryRepository(appContext, database)

    init {
        // Remove half-finished imports left behind if the process was killed mid-import.
        libraryRepository.libraryDir.listFiles()
            ?.filter { it.isDirectory && it.name.startsWith(".tmp-") }
            ?.forEach { runCatching { it.deleteRecursively() } }
    }
    val settingsRepository = SettingsRepository(appContext)
    val fontManager = FontManager(appContext.filesDir)
    val backupManager = BackupManager(libraryRepository, settingsRepository, appContext.filesDir)
    val importManager = ImportManager(BookImporter(libraryRepository, appContext.contentResolver))
}

class ReadNovelApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
