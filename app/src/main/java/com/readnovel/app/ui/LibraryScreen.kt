package com.readnovel.app.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.readnovel.app.AppContainer
import com.readnovel.app.core.model.BookWithProgress
import com.readnovel.app.core.model.ReadingStatus
import com.readnovel.app.core.util.TextUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class SortMode(val label: String) { RECENT("最近阅读"), ADDED("导入时间"), TITLE("书名"), AUTHOR("作者") }
private enum class FilterMode(val label: String) { ALL("全部"), READING("在读"), UNREAD("未读"), FINISHED("已读完") }

@Composable
fun LibraryScreen(
    container: AppContainer,
    onOpenBook: (String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val vm: LibraryViewModel = viewModel(factory = LibraryViewModel.factory(container))
    val books by vm.books.collectAsStateWithLifecycle()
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
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding(),
    ) {
        SimpleTopBar(
            title = "ReadNovel",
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
                // filters + sort row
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
                    Text("这个分类下还没有书", color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                                onDelete = { pendingDelete = book },
                            )
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { book ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除《${book.title}》？") },
            text = { Text("将同时删除本书的阅读进度与书签，且无法恢复。原文件不受影响。") },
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
private fun PillChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClick),
        color = bg,
        contentColor = fg,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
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
        Text("v1.0 不申请任何权限 · 不读取书架以外的文件", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun GridBookCard(book: BookWithProgress, container: AppContainer, onClick: () -> Unit, onDelete: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.68f)) {
            BookCover(book, container, Modifier.fillMaxSize())
            Box(Modifier.align(Alignment.TopEnd)) {
                BookMenu(onDelete)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(book.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground)
        Text(
            book.author,
            style = MaterialTheme.typography.bodyMedium,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(3.dp))
        if (book.isPlaceholder) {
            Text("待导入原书", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
        } else {
            val p = book.progress?.percent ?: 0f
            LinearProgressIndicator(
                progress = { p.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(2.dp).clip(RoundedCornerShape(2.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                if (book.progress == null) "未读" else "${TextUtil.formatPercent(p)} · ${statusLabel(book.status)}",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ListBookRow(book: BookWithProgress, container: AppContainer, onClick: () -> Unit, onDelete: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            BookCover(book, container, Modifier.width(58.dp).height(84.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text(book.author, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                if (book.isPlaceholder) {
                    Text("待导入原书 · 导入同一文件后恢复进度", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                } else {
                    val p = book.progress?.percent ?: 0f
                    LinearProgressIndicator(
                        progress = { p.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (book.progress == null) "未读" else "${TextUtil.formatPercent(p)} · ${statusLabel(book.status)} · ${book.chapterCount} 章",
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            BookMenu(onDelete)
        }
    }
}

@Composable
private fun BookMenu(onDelete: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.size(34.dp)) {
            Icon(Icons.Default.MoreVert, contentDescription = "更多操作", tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("删除书籍") }, onClick = { open = false; onDelete() })
        }
    }
}

private fun statusLabel(status: ReadingStatus): String = when (status) {
    ReadingStatus.UNREAD -> "未读"
    ReadingStatus.READING -> "在读"
    ReadingStatus.FINISHED -> "已读完"
}
