package com.readnovel.app.ui

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.readnovel.app.AppContainer
import com.readnovel.app.core.model.BookWithProgress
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

    val importState: StateFlow<ImportUiState> = importManager.state

    fun importUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch { importManager.importUris(uris) }
    }

    fun deleteBook(bookId: String) {
        viewModelScope.launch { repo.deleteBook(bookId) }
    }

    fun dismissImportMessage() = importManager.clearMessage()

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = LibraryViewModel(container) as T
        }
    }
}
