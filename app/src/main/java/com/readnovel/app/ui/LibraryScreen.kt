package com.readnovel.app.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.readnovel.app.AppContainer
import com.readnovel.app.core.model.BookWithProgress
import com.readnovel.app.core.model.ReadingStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class SortMode(val label: String) { RECENT("最近阅读"), ADDED("导入时间"), TITLE("书名"), AUTHOR("作者") }
private enum class FilterMode(val label: String) { ALL("全部"), READING("在读"), UNREAD("未读"), FINISHED("已读完") }

/** 书房：全部藏书。筛选、排序、导入与删除都在这里。 */
@Composable
fun LibraryScreen(
    container: AppContainer,
    onOpenBook: (String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val vm: LibraryViewModel = viewModel(factory = LibraryViewModel.factory(container))
    val books by vm.books.collectAsStateWithLifecycle()
    val shelves by vm.shelves.collectAsStateWithLifecycle()
    val importState by vm.importState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var sortMode by rememberSaveable { mutableStateOf(SortMode.RECENT) }
    var filterMode by rememberSaveable { mutableStateOf(FilterMode.ALL) }
    var gridView by rememberSaveable { mutableStateOf(true) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var addMenuOpen by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<BookWithProgress?>(null) }
    var placeholderTip by remember { mutableStateOf<BookWithProgress?>(null) }
    var classifyBook by remember { mutableStateOf<BookWithProgress?>(null) }
    var localNotice by remember { mutableStateOf<String?>(null) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.importUris(uris)
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            scope.launch {
                val files = withContext(Dispatchers.IO) {
                    val out = ArrayList<android.net.Uri>()
                    fun walk(dir: DocumentFile, depth: Int) {
                        if (depth > 6 || out.size >= 300) return
                        val children = try { dir.listFiles() } catch (_: Exception) { return }
                        for (child in children) {
                            if (out.size >= 300) return
                            if (child.isDirectory) {
                                walk(child, depth + 1)
                            } else {
                                val n = child.name?.lowercase() ?: continue
                                if (n.endsWith(".txt") || n.endsWith(".epub")) out.add(child.uri)
                            }
                        }
                    }
                    DocumentFile.fromTreeUri(context, uri)?.let { walk(it, 0) }
                    out
                }
                if (files.isEmpty()) localNotice = "所选文件夹中没有找到 TXT / EPUB 文件"
                else vm.importUris(files)
            }
        }
    }
    val openFiles = { filePicker.launch(arrayOf("*/*")) }

    val filtered = remember(books, filterMode, sortMode) {
        val collator = java.text.Collator.getInstance(java.util.Locale.CHINA)
        books.asSequence()
            .filter {
                when (filterMode) {
                    FilterMode.ALL -> true
                    FilterMode.READING -> it.status == ReadingStatus.READING
                    FilterMode.UNREAD -> it.status == ReadingStatus.UNREAD
                    FilterMode.FINISHED -> it.status == ReadingStatus.FINISHED
                }
            }
            .sortedWith(
                when (sortMode) {
                    SortMode.RECENT -> compareByDescending<BookWithProgress> { it.lastOpenedAt ?: 0L }.thenByDescending { it.addedAt }
                    SortMode.ADDED -> compareByDescending { it.addedAt }
                    SortMode.TITLE -> Comparator { a, b -> collator.compare(a.title, b.title) }
                    SortMode.AUTHOR -> Comparator { a, b -> collator.compare(a.author, b.author).let { c -> if (c != 0) c else collator.compare(a.title, b.title) } }
                },
            )
            .toList()
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        SimpleTopBar(
            title = "书房",
            actions = {
                Box {
                    IconButton(onClick = { addMenuOpen = true }) { Icon(Icons.Default.Add, contentDescription = "导入书籍") }
                    DropdownMenu(expanded = addMenuOpen, onDismissRequest = { addMenuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("选择文件") },
                            onClick = {
                                addMenuOpen = false
                                openFiles()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("导入文件夹") },
                            onClick = {
                                addMenuOpen = false
                                folderPicker.launch(null)
                            },
                        )
                    }
                }
                IconButton(onClick = onOpenSettings) { Icon(Icons.Default.Settings, contentDescription = "设置") }
            },
        )
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 2.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("只读，不打扰", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
                    Text(
                        text = if (books.isEmpty()) "本地阅读 · 无广告 · 不联网" else "${books.size} 本 · 全部保存在本机",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (!importState.active && importState.message == null && localNotice == null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterMode.entries.forEach { mode ->
                            PillChip(mode.label, filterMode == mode) { filterMode = mode }
                        }
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box {
                        TextButton(onClick = { sortMenuOpen = true }) { Text("排序：${sortMode.label}") }
                        DropdownMenu(expanded = sortMenuOpen, onDismissRequest = { sortMenuOpen = false }) {
                            SortMode.entries.forEach { mode ->
                                DropdownMenuItem(
                                    text = { Text(if (mode == sortMode) "✓ ${mode.label}" else mode.label) },
                                    onClick = { sortMode = mode; sortMenuOpen = false },
                                )
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { gridView = !gridView }) { Text(if (gridView) "列表视图" else "网格视图") }
                }
            }

            if (importState.active) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text(
                            "正在导入 ${importState.index}/${importState.total} · 解析与整理中，请稍候",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { if (importState.total > 0) importState.index.toFloat() / importState.total else 0f },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            val notice = localNotice ?: importState.message
            if (!importState.active && notice != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Row(Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp), verticalAlignment = Alignment.Top) {
                        Text(
                            notice,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f).padding(top = 2.dp),
                        )
                        IconButton(onClick = {
                            localNotice = null
                            vm.dismissImportMessage()
                        }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "关闭提示", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            if (books.isEmpty() && !importState.active) {
                EmptyLibrary(onPickFiles = openFiles, onPickFolder = { folderPicker.launch(null) })
            } else if (filtered.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("没有符合条件的书", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                if (gridView) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(filtered, key = { it.id }) { book ->
                            GridBookCard(
                                book = book,
                                container = container,
                                onClick = {
                                    if (book.isPlaceholder) placeholderTip = book else onOpenBook(book.id)
                                },
                                onClassify = { classifyBook = book },
                                onDelete = { pendingDelete = book },
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 12.dp, top = 4.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(filtered, key = { it.id }) { book ->
                            ListBookRow(
                                book = book,
                                container = container,
                                onClick = {
                                    if (book.isPlaceholder) placeholderTip = book else onOpenBook(book.id)
                                },
                                onClassify = { classifyBook = book },
                                onDelete = { pendingDelete = book },
                            )
                        }
                    }
                }
            }
        }
    }

    classifyBook?.let { selected ->
        val live = books.firstOrNull { it.id == selected.id } ?: selected
        ShelfPickerDialog(
            book = live,
            shelves = shelves,
            onDismiss = { classifyBook = null },
            onConfirm = { ids ->
                vm.setBookShelves(live.id, ids)
                classifyBook = null
                Toast.makeText(
                    context,
                    if (ids.isEmpty()) "已移出全部书柜" else "已加入 ${ids.size} 个书柜",
                    Toast.LENGTH_SHORT,
                ).show()
            },
            onCreateShelf = { name, onResult -> vm.createShelf(name, onResult) },
        )
    }

    pendingDelete?.let { book ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除《${book.title}》？") },
            text = { Text("将同时删除本书的阅读进度、书签与书柜归类，且无法恢复。原文件不受影响。") },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteBook(book.id)
                    pendingDelete = null
                    Toast.makeText(context, "已删除", Toast.LENGTH_SHORT).show()
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } },
        )
    }

    placeholderTip?.let { book ->
        AlertDialog(
            onDismissRequest = { placeholderTip = null },
            title = { Text("待重新导入原书") },
            text = { Text("《${book.title}》来自备份，阅读进度和书签已经保留。请重新导入同一本书的 TXT / EPUB 文件，导入后会自动合并，无需重新阅读。") },
            confirmButton = {
                TextButton(onClick = {
                    placeholderTip = null
                    openFiles()
                }) { Text("选择文件导入") }
            },
            dismissButton = { TextButton(onClick = { placeholderTip = null }) { Text("稍后") } },
        )
    }
}

@Composable
private fun EmptyLibrary(onPickFiles: () -> Unit, onPickFolder: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("从一本自己的书开始", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground, textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.dp))
        Text(
            "支持 TXT 与 EPUB。导入后书籍保存在应用私有目录，离线可读；没有广告、没有账号，也不需要联网。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onPickFiles, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("选择文件导入") }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = onPickFolder, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("导入文件夹") }
        Spacer(Modifier.height(18.dp))
        Text("不申请任何权限 · 只读取你主动选择或分享的文件", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, textAlign = TextAlign.Center)
    }
}
