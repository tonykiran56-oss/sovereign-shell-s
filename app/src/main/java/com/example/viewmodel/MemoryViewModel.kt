package com.example.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.MemoryDatabaseHelper
import com.example.data.ReadmeRagIndexer
import com.example.model.ConflictResolutionMode
import com.example.model.MemoryConflict
import com.example.model.MemoryEntry
import com.example.model.RagDocumentSummary
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ConflictChoice {
    KEEP_PHONE,
    TAKE_PC,
    KEEP_BOTH
}

data class MemoryUiState(
    val memoryEntries: List<MemoryEntry> = emptyList(),
    val displayedEntries: List<MemoryEntry> = emptyList(),
    val searchQuery: String = "",
    val searchUsedFts5: Boolean = false,
    val ragDocuments: List<RagDocumentSummary> = emptyList(),
    val ragChunkCount: Int = 0,
    val pendingMemoryConflicts: List<MemoryConflict> = emptyList(),
    val memoryConflictMode: ConflictResolutionMode = ConflictResolutionMode.LAST_WRITE_WINS,
    val isSyncingMemory: Boolean = false,
    val lastSyncTime: Long = 0L,
    val memorySyncStatus: String? = null,
    val fts5Ready: Boolean = false,
    val message: String? = null
)

class MemoryViewModel(application: Application) : AndroidViewModel(application) {

    private val dbHelper = MemoryDatabaseHelper(application.applicationContext)

    private val _uiState = MutableStateFlow(MemoryUiState())
    val uiState: StateFlow<MemoryUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null

    init {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                dbHelper.runGarbageCollection()
                dbHelper.seedDefaultHelpIfEmpty()
            }
            reloadEntries()
        }
    }

    fun reloadEntries() {
        val currentQuery = _uiState.value.searchQuery
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                val entries = dbHelper.getAllEntries()
                val searchRes = if (currentQuery.isBlank()) {
                    MemoryDatabaseHelper.MemorySearchResult(entries = entries, usedFts5 = false)
                } else {
                    dbHelper.searchEntries(query = currentQuery, includeStaging = true)
                }
                val ragDocs = dbHelper.getRagDocumentSummaries()
                val ragCount = dbHelper.countRagChunks()
                val ftsReady = dbHelper.isFts5Ready()
                ReloadSnapshot(entries, searchRes, ragDocs, ragCount, ftsReady)
            }
            _uiState.update { state ->
                val keepSearchResults = state.searchQuery == currentQuery
                state.copy(
                    memoryEntries = snapshot.entries,
                    displayedEntries = if (keepSearchResults) snapshot.searchResult.entries else state.displayedEntries,
                    searchUsedFts5 = if (keepSearchResults) snapshot.searchResult.usedFts5 else state.searchUsedFts5,
                    ragDocuments = snapshot.ragDocs,
                    ragChunkCount = snapshot.ragCount,
                    fts5Ready = snapshot.ftsReady
                )
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                dbHelper.searchEntries(query = query, includeStaging = true)
            }
            _uiState.update { state ->
                if (state.searchQuery == query) {
                    state.copy(
                        displayedEntries = res.entries,
                        searchUsedFts5 = res.usedFts5
                    )
                } else {
                    state
                }
            }
        }
    }

    fun onSyncMemory() {
        _uiState.update {
            it.copy(
                memorySyncStatus = "Синхронизация с ПК пока не подключена (этап памяти офлайн).",
                message = "Синхронизация с ПК пока не подключена"
            )
        }
    }

    fun reindexDefaultHelp() {
        viewModelScope.launch {
            val count = withContext(Dispatchers.IO) {
                val chunks = ReadmeRagIndexer.buildDefaultHelpChunks()
                dbHelper.replaceReadmeChunks(chunks)
                chunks.size
            }
            reloadEntries()
            _uiState.update {
                it.copy(
                    memorySyncStatus = "Справка Sovereign Shell S переиндексирована: $count блоков.",
                    message = "Справка обновлена ($count)"
                )
            }
        }
    }

    fun selectConflictMode(mode: ConflictResolutionMode) {
        _uiState.update { it.copy(memoryConflictMode = mode) }
    }

    fun resolveConflict(conflictId: String, choice: ConflictChoice) {
        viewModelScope.launch {
            val conflict = _uiState.value.pendingMemoryConflicts.firstOrNull { it.id == conflictId }
                ?: return@launch
            withContext(Dispatchers.IO) {
                when (choice) {
                    ConflictChoice.KEEP_PHONE -> dbHelper.upsertEntry(conflict.localEntry)
                    ConflictChoice.TAKE_PC -> dbHelper.upsertEntry(conflict.remoteEntry)
                    ConflictChoice.KEEP_BOTH -> {
                        dbHelper.upsertEntry(conflict.localEntry)
                        dbHelper.upsertEntry(
                            conflict.remoteEntry.copy(
                                id = "${conflict.remoteEntry.id}_pc_${System.currentTimeMillis()}"
                            )
                        )
                    }
                }
            }
            _uiState.update { state ->
                state.copy(
                    pendingMemoryConflicts = state.pendingMemoryConflicts.filterNot { it.id == conflictId }
                )
            }
            reloadEntries()
        }
    }

    fun addMemoryNote(title: String, content: String, asStaging: Boolean = false) {
        val cleanContent = content.trim()
        if (cleanContent.isBlank()) return
        val now = System.currentTimeMillis()
        val entry = MemoryEntry(
            id = "note_${UUID.randomUUID().toString().take(8)}",
            title = title.trim().ifBlank { cleanContent.take(40) },
            content = cleanContent,
            source = if (asStaging) MemoryEntry.SOURCE_AFTERTHOUGHT else "note",
            timestamp = now,
            updatedAt = now,
            status = if (asStaging) MemoryEntry.STATUS_STAGING else MemoryEntry.STATUS_VERIFIED,
            confidence = if (asStaging) {
                MemoryEntry.DEFAULT_STAGING_CONFIDENCE
            } else {
                MemoryEntry.DEFAULT_VERIFIED_CONFIDENCE
            },
            expiresAt = if (asStaging) now + MemoryEntry.STAGING_TTL_MS else 0L
        )
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                dbHelper.upsertEntry(entry)
            }
            reloadEntries()
            _uiState.update {
                it.copy(
                    message = if (asStaging) {
                        "Добавлен черновик STAGING (вне RAG)"
                    } else {
                        "Сохранено в VERIFIED"
                    }
                )
            }
        }
    }

    fun confirmStagingEntry(id: String) {
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) {
                dbHelper.confirmStagingEntry(id)
            }
            reloadEntries()
            if (updated > 0) {
                _uiState.update { it.copy(message = "Черновик подтверждён в VERIFIED") }
            }
        }
    }

    fun deleteStagingEntry(id: String) {
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) {
                dbHelper.deleteStagingEntry(id)
            }
            reloadEntries()
            if (deleted > 0) {
                _uiState.update { it.copy(message = "Черновик STAGING удалён") }
            }
        }
    }

    fun deleteMemoryEntry(id: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                dbHelper.deleteByRemoteId(id)
            }
            reloadEntries()
            _uiState.update { it.copy(message = "Запись удалена") }
        }
    }

    fun notifyMessage(text: String) {
        _uiState.update { it.copy(message = text) }
    }

    fun consumeMessage() {
        _uiState.update { it.copy(message = null) }
    }

    override fun onCleared() {
        searchJob?.cancel()
        dbHelper.close()
        super.onCleared()
    }

    private data class ReloadSnapshot(
        val entries: List<MemoryEntry>,
        val searchResult: MemoryDatabaseHelper.MemorySearchResult,
        val ragDocs: List<RagDocumentSummary>,
        val ragCount: Int,
        val ftsReady: Boolean
    )
}
