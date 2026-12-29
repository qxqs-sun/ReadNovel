package com.readnovel.app.data

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class ImportUiState(
    val active: Boolean = false,
    val index: Int = 0,
    val total: Int = 0,
    val currentName: String = "",
    val message: String? = null,
)

class ImportManager(private val importer: BookImporter) {
    private val _state = MutableStateFlow(ImportUiState())
    val state: StateFlow<ImportUiState> = _state.asStateFlow()
    private val queueMutex = Mutex()

    suspend fun importUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        queueMutex.withLock {
            var imported = 0
            var duplicates = 0
            var restored = 0
            val failures = ArrayList<String>()
            uris.forEachIndexed { i, uri ->
                _state.value = ImportUiState(active = true, index = i + 1, total = uris.size, currentName = "正在导入 ${i + 1}/${uris.size}", message = null)
                val outcome = withContext(Dispatchers.Default) { importer.importUri(uri) }
                when (outcome) {
                    is ImportOutcome.Imported -> {
                        imported++
                        if (outcome.mergedPlaceholder) restored++
                    }
                    is ImportOutcome.Duplicate -> duplicates++
                    is ImportOutcome.Failed -> failures.add("《${outcome.name}》：${outcome.message}")
                }
            }
            val parts = ArrayList<String>()
            parts.add("导入完成：新增 $imported 本")
            if (restored > 0) parts.add("其中恢复待导入书籍 $restored 本")
            if (duplicates > 0) parts.add("已在书架 $duplicates 本")
            if (failures.isNotEmpty()) parts.add("失败 ${failures.size} 个")
            var message = parts.joinToString("，")
            if (failures.isNotEmpty()) {
                message += "\n" + failures.take(5).joinToString("\n") + (if (failures.size > 5) "\n…" else "")
            }
            _state.value = ImportUiState(active = false, message = message)
        }
    }

    fun clearMessage() {
        _state.value = _state.value.copy(message = null)
    }
}
