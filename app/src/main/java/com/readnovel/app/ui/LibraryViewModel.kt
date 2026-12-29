package com.readnovel.app.ui

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.readnovel.app.AppContainer
import com.readnovel.app.core.model.BookWithProgress
import com.readnovel.app.core.model.Shelf
import com.readnovel.app.data.ImportUiState
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class LibraryViewModel(private val container: AppContainer) : ViewModel() {
    private val repo = container.libraryRepository
    private val importManager = container.importManager

    val books: StateFlow<List<BookWithProgress>> = repo.observeLibrary()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val shelves: StateFlow<List<Shelf>> = repo.observeShelves()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val importState: StateFlow<ImportUiState> = importManager.state

    fun importUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch { importManager.importUris(uris) }
    }

    fun deleteBook(bookId: String) {
        viewModelScope.launch { repo.deleteBook(bookId) }
    }

    fun dismissImportMessage() = importManager.clearMessage()

    // ----- bookshelves (书柜) -----

    /** Creates a shelf; [onResult] runs on the main thread with either the new shelf or a readable error. */
    fun createShelf(name: String, onResult: (Result<Shelf>) -> Unit = {}) {
        viewModelScope.launch { onResult(repo.createShelf(name)) }
    }

    fun renameShelf(id: String, name: String, onResult: (Result<Unit>) -> Unit = {}) {
        viewModelScope.launch { onResult(repo.renameShelf(id, name)) }
    }

    fun deleteShelf(id: String) {
        viewModelScope.launch { repo.deleteShelf(id) }
    }

    fun setBookShelves(bookId: String, shelfIds: Set<String>) {
        viewModelScope.launch { repo.setBookShelves(bookId, shelfIds) }
    }

    fun removeBookFromShelf(bookId: String, shelfId: String) {
        viewModelScope.launch { repo.removeBookFromShelf(bookId, shelfId) }
    }

    fun setShelfBooks(shelfId: String, bookIds: Set<String>) {
        viewModelScope.launch { repo.setShelfBooks(shelfId, bookIds) }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = LibraryViewModel(container) as T
        }
    }
}
