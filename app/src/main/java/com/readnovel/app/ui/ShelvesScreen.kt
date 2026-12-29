package com.readnovel.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.readnovel.app.AppContainer
import com.readnovel.app.core.model.BookWithProgress
import com.readnovel.app.core.model.Shelf
import com.readnovel.app.core.model.UNSORTED_SHELF_ID

/** 书柜：把书按自己的方式分类。一个书柜可以放多本书，一本书也可以放进多个书柜。 */
@Composable
fun ShelvesScreen(
    container: AppContainer,
    onOpenShelf: (String) -> Unit,
    onGoStudy: () -> Unit,
) {
    val vm: LibraryViewModel = viewModel(factory = LibraryViewModel.factory(container))
    val books by vm.books.collectAsStateWithLifecycle()
    val shelves by vm.shelves.collectAsStateWithLifecycle()

    var showCreate by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<Shelf?>(null) }
    var deleteTarget by remember { mutableStateOf<Shelf?>(null) }

    val unsorted = remember(books) { books.filter { it.shelfIds.isEmpty() } }
    val existingNames = remember(shelves) { shelves.map { it.name }.toSet() }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        SimpleTopBar(
            title = "书柜",
            actions = {
                IconButton(onClick = { showCreate = true }) { Icon(Icons.Default.Add, contentDescription = "新建书柜") }
            },
        )
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    Text("把书按自己的方式分类", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if (books.isEmpty()) "先到书房导入书籍，再回来建立你的书柜。"
                        else "一本书可以放进多个书柜；书柜只是归类，不会复制或移动原书。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                }
            }
            if (shelves.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    ShelvesEmptyCard(
                        hasBooks = books.isNotEmpty(),
                        onCreate = { showCreate = true },
                        onGoStudy = onGoStudy,
                    )
                }
            } else {
                items(shelves, key = { it.id }) { shelf ->
                    val covers = remember(books, shelf.id) { books.filter { shelf.id in it.shelfIds }.take(3) }
                    ShelfCard(
                        shelf = shelf,
                        covers = covers,
                        container = container,
                        onOpen = { onOpenShelf(shelf.id) },
                        onRename = { renameTarget = shelf },
                        onDelete = { deleteTarget = shelf },
                    )
                }
            }
            if (books.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    UnsortedCard(
                        books = unsorted,
                        container = container,
                        onOpen = { onOpenShelf(UNSORTED_SHELF_ID) },
                    )
                }
            }
        }
    }

    if (showCreate) {
        ShelfNameDialog(
            title = "新建书柜",
            confirmLabel = "创建",
            existingNames = existingNames,
            onDismiss = { showCreate = false },
            onConfirm = { name ->
                vm.createShelf(name)
                showCreate = false
            },
        )
    }

    renameTarget?.let { shelf ->
        ShelfNameDialog(
            title = "重命名书柜",
            confirmLabel = "保存",
            initialName = shelf.name,
            existingNames = existingNames,
            onDismiss = { renameTarget = null },
            onConfirm = { name ->
                vm.renameShelf(shelf.id, name)
                renameTarget = null
            },
        )
    }

    deleteTarget?.let { shelf ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除书柜《${shelf.name}》？") },
            text = { Text("只会删除这个书柜及其归类；书柜里的书仍保留在书房，不会被删除。") },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteShelf(shelf.id)
                    deleteTarget = null
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun ShelvesEmptyCard(hasBooks: Boolean, onCreate: () -> Unit, onGoStudy: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("还没有书柜", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(6.dp))
            Text(
                "建一个书柜，比如“玄幻”“待读”“专业书”，再把书放进去。一本书可以属于多个书柜。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(16.dp))
            Button(onClick = onCreate, modifier = Modifier.fillMaxWidth().height(46.dp)) { Text("新建书柜") }
            if (!hasBooks) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onGoStudy, modifier = Modifier.fillMaxWidth().height(46.dp)) { Text("去书房导入") }
            }
        }
    }
}

@Composable
private fun ShelfCard(
    shelf: Shelf,
    covers: List<BookWithProgress>,
    container: AppContainer,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onOpen),
    ) {
        Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f).padding(top = 4.dp)) {
                    Text(shelf.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(2.dp))
                    Text("${shelf.bookCount} 本书", style = MaterialTheme.typography.bodyMedium, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Box {
                    IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.MoreVert, contentDescription = "书柜操作", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(text = { Text("重命名") }, onClick = { menuOpen = false; onRename() })
                        DropdownMenuItem(text = { Text("删除书柜") }, onClick = { menuOpen = false; onDelete() })
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            if (covers.isEmpty()) {
                Box(Modifier.height(44.dp), contentAlignment = Alignment.CenterStart) {
                    Text("空书柜", style = MaterialTheme.typography.bodyMedium, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    covers.forEach { b -> BookCover(b, container, Modifier.width(30.dp).height(44.dp)) }
                    if (shelf.bookCount > covers.size) {
                        Text("+${shelf.bookCount - covers.size}", style = MaterialTheme.typography.bodyMedium, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun UnsortedCard(books: List<BookWithProgress>, container: AppContainer, onOpen: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onOpen),
    ) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("未分类", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(2.dp))
                Text(
                    if (books.isEmpty()) "所有书都已经放进书柜了"
                    else "还有 ${books.size} 本书没有放进书柜 · 点此查看",
                    style = MaterialTheme.typography.bodyMedium,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (books.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    books.take(4).forEach { b -> BookCover(b, container, Modifier.width(28.dp).height(40.dp)) }
                }
            }
        }
    }
}
