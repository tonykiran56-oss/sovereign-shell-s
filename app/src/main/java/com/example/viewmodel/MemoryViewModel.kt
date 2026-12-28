package com.example.viewmodel

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.MemoryDatabaseHelper
import com.example.data.MemorySyncEngine
import com.example.data.MemorySyncOutcome
import com.example.data.MemorySyncSummary
import com.example.data.NetworkPcMemorySyncClient
import com.example.data.PcMemorySyncClient
import com.example.data.PendingSyncContext
import com.example.data.ReadmeRagIndexer
import com.example.model.ConflictResolutionMode
import com.example.model.MemoryConflict
import com.example.model.MemoryEntry
import com.example.model.PcAgentUiState
import com.example.model.RagDocumentSummary
import com.example.security.SecureTokenStore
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
    val lastSyncSummary: MemorySyncSummary? = null,
    val memorySyncStatus: String? = null,
    val fts5Ready: Boolean = false,
    val message: String? = null
)

class MemoryViewModel(application: Application) : AndroidViewModel(application) {

    private val dbHelper = MemoryDatabaseHelper(application.applicationContext)
    private val modePrefs = application.applicationContext.getSharedPreferences(MODE_PREFS_NAME, Context.MODE_PRIVATE)
    private val tokenStore = SecureTokenStore(application.applicationContext)
    private var syncEngine: MemorySyncEngine = MemorySyncEngine(dbHelper, NetworkPcMemorySyncClient())
    private var pendingSyncContext: PendingSyncContext? = null

    private val _uiState = MutableStateFlow(
        MemoryUiState(
            lastSyncTime = modePrefs.getLong(KEY_LAST_SYNC_TIME, 0L)
        )
    )
    val uiState: StateFlow<MemoryUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null
    private var syncJob: Job? = null

    init {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                dbHelper.runGarbageCollection()
                dbHelper.seedDefaultHelpIfEmpty()
            }
            reloadEntries()
        }
    }

    internal fun setSyncClientForTest(client: PcMemorySyncClient) {
        syncEngine = MemorySyncEngine(dbHelper, client)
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

    /**
     * Manual-only memory sync with PC Agent (never invoked automatically).
     */
    fun onSyncMemory() {
        if (_uiState.value.isSyncingMemory) return
        val pcHost = modePrefs.getString(KEY_PC_HOST, PcAgentUiState.DEFAULT_HOST)
            ?.ifBlank { PcAgentUiState.DEFAULT_HOST }
            ?: PcAgentUiState.DEFAULT_HOST
        val authToken = tokenStore.loadToken()
        val conflictMode = _uiState.value.memoryConflictMode

        _uiState.update {
            it.copy(
                isSyncingMemory = true,
                memorySyncStatus = "Синхронизация с $pcHost..."
            )
        }

        syncJob?.cancel()
        syncJob = viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                syncEngine.performSync(
                    pcHost = pcHost,
                    authToken = authToken,
                    conflictMode = conflictMode
                )
            }
            applySyncOutcome(outcome)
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
        val pending = pendingSyncContext ?: return
        val pcHost = modePrefs.getString(KEY_PC_HOST, PcAgentUiState.DEFAULT_HOST)
            ?.ifBlank { PcAgentUiState.DEFAULT_HOST }
            ?: PcAgentUiState.DEFAULT_HOST
        val authToken = tokenStore.loadToken()

        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                syncEngine.resolveConflict(
                    pending = pending,
                    conflictId = conflictId,
                    choice = choice,
                    pcHost = pcHost,
                    authToken = authToken
                )
            }
            applySyncOutcome(outcome)
        }
    }

    private fun applySyncOutcome(outcome: MemorySyncOutcome) {
        when (outcome) {
            is MemorySyncOutcome.Completed -> {
                pendingSyncContext = null
                val syncTime = System.currentTimeMillis()
                modePrefs.edit().putLong(KEY_LAST_SYNC_TIME, syncTime).apply()
                val statusText = outcome.summary.formatStatus()
                _uiState.update {
                    it.copy(
                        isSyncingMemory = false,
                        pendingMemoryConflicts = emptyList(),
                        lastSyncTime = syncTime,
                        lastSyncSummary = outcome.summary,
                        memorySyncStatus = statusText,
                        message = statusText
                    )
                }
                reloadEntries()
            }
            is MemorySyncOutcome.NeedsResolution -> {
                pendingSyncContext = outcome.pending
                val remaining = outcome.pending.remainingConflicts
                val statusText = "Обнаружено конфликтов: ${remaining.size} — требуется выбор"
                _uiState.update {
                    it.copy(
                        isSyncingMemory = false,
                        pendingMemoryConflicts = remaining,
                        memorySyncStatus = statusText
                    )
                }
            }
            is MemorySyncOutcome.Failed -> {
                _uiState.update {
                    it.copy(
                        isSyncingMemory = false,
                        memorySyncStatus = outcome.message,
                        message = outcome.message
                    )
                }
            }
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

    /**
     * Indexes a user-selected plain text, Markdown, or code file into local `memory.db`
     * under source `file:<fileName>` via ReadmeRagIndexer (no camera/photo input).
     */
    fun indexFileDocument(fileName: String, content: String) {
        val cleanName = fileName.trim().ifBlank { "document.txt" }
        val cleanContent = content.trim()
        if (cleanContent.isBlank()) {
            _uiState.update { it.copy(message = "Файл пустой или не содержит текста.") }
            return
        }
        val source = "${ReadmeRagIndexer.FILE_SOURCE_PREFIX}$cleanName"
        val lowerName = cleanName.lowercase()
        val isCodeFile = lowerName.endsWith(".kt") ||
            lowerName.endsWith(".java") ||
            lowerName.endsWith(".py") ||
            lowerName.endsWith(".js") ||
            lowerName.endsWith(".ts") ||
            lowerName.endsWith(".cpp") ||
            lowerName.endsWith(".c") ||
            lowerName.endsWith(".h") ||
            lowerName.endsWith(".xml") ||
            lowerName.endsWith(".json") ||
            lowerName.endsWith(".gradle") ||
            lowerName.endsWith(".kts")
        viewModelScope.launch {
            val count = withContext(Dispatchers.IO) {
                val chunks = if (isCodeFile) {
                    ReadmeRagIndexer.chunkCodeFile(
                        code = cleanContent,
                        fileName = cleanName,
                        source = source,
                    )
                } else {
                    ReadmeRagIndexer.chunkMarkdown(
                        markdown = cleanContent,
                        source = source,
                    )
                }
                if (chunks.isNotEmpty()) {
                    dbHelper.replaceChunksForSource(source = source, chunks = chunks)
                }
                chunks.size
            }
            reloadEntries()
            _uiState.update {
                it.copy(
                    message = if (count > 0) {
                        "Проиндексировано: $cleanName ($count блоков)"
                    } else {
                        "В файле $cleanName не найдено блоков для индексации."
                    },
                )
            }
        }
    }

    /**
     * Removes expired STAGING quarantine drafts from `memory.db`.
     */
    fun runGarbageCollection() {
        viewModelScope.launch {
            val removed = withContext(Dispatchers.IO) {
                dbHelper.runGarbageCollection()
            }
            reloadEntries()
            _uiState.update {
                it.copy(
                    message = if (removed > 0) {
                        "Очищено истекших черновиков STAGING: $removed"
                    } else {
                        "Истекших черновиков STAGING нет"
                    },
                )
            }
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
        syncJob?.cancel()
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

    companion object {
        private const val MODE_PREFS_NAME = "sovereign_shell_s_mode_prefs"
        private const val KEY_PC_HOST = "pc_host"
        private const val KEY_LAST_SYNC_TIME = "memory_last_sync_time"
    }
}
