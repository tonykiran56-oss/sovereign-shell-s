package com.example.viewmodel

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.EmbeddingIndexState
import com.example.data.EmbeddingIndexer
import com.example.data.MemoryDatabaseHelper
import com.example.data.MemorySyncEngine
import com.example.data.MemorySyncOutcome
import com.example.data.MemorySyncSummary
import com.example.data.ModelManager
import com.example.data.NetworkPcMemorySyncClient
import com.example.data.PcMemorySyncClient
import com.example.data.PendingSyncContext
import com.example.data.ReadmeRagIndexer
import com.example.data.TransferEvent
import com.example.engine.EmbeddingGemmaPrompts
import com.example.engine.SharedEmbeddingEngine
import com.example.model.ConflictResolutionMode
import com.example.model.MemoryConflict
import com.example.model.MemoryEntry
import com.example.model.ModelTransferState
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
    val message: String? = null,
    val embeddingModelDownloaded: Boolean = false,
    val embeddingModelSizeBytes: Long = 0L,
    val embeddingTransferState: ModelTransferState = ModelTransferState.Idle,
    val embeddingIndexState: EmbeddingIndexState = EmbeddingIndexState(
        modelVersion = EmbeddingGemmaPrompts.MODEL_VERSION
    ),
)

class MemoryViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val dbHelper = MemoryDatabaseHelper(appContext)
    private val modePrefs = appContext.getSharedPreferences(MODE_PREFS_NAME, Context.MODE_PRIVATE)
    private val tokenStore = SecureTokenStore(appContext)
    private val embeddingManager = ModelManager(appContext, EmbeddingGemmaPrompts.MODEL_SPEC)
    private val embeddingEngine = SharedEmbeddingEngine.get(appContext)
    private val embeddingIndexer = EmbeddingIndexer(dbHelper, embeddingEngine)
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
    private var embeddingDownloadJob: Job? = null
    private var embeddingIndexJob: Job? = null

    init {
        viewModelScope.launch {
            embeddingIndexer.state.collect { idxState ->
                _uiState.update { it.copy(embeddingIndexState = idxState) }
            }
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                dbHelper.runGarbageCollection()
                if (modePrefs.getBoolean(KEY_README_INDEXING_ENABLED, true)) {
                    dbHelper.ensureReadmeUpToDate()
                }
                refreshEmbeddingModelState()
                embeddingIndexer.refreshStats()
            }
            reloadEntries()
        }
    }

    private fun refreshEmbeddingModelState() {
        val info = embeddingManager.inspectLocalModel()
        val downloaded = !info.absolutePath.isNullOrBlank() && info.sizeBytes > 0L
        _uiState.update {
            it.copy(
                embeddingModelDownloaded = downloaded,
                embeddingModelSizeBytes = info.sizeBytes,
            )
        }
    }

    fun downloadEmbeddingModel() {
        if (embeddingDownloadJob?.isActive == true) return
        embeddingDownloadJob = viewModelScope.launch {
            embeddingManager.downloadModel().collect { event ->
                when (event) {
                    is TransferEvent.StateChanged -> {
                        _uiState.update { it.copy(embeddingTransferState = event.state) }
                    }
                    is TransferEvent.Completed -> {
                        _uiState.update {
                            it.copy(
                                embeddingTransferState = ModelTransferState.Idle,
                                embeddingModelDownloaded = true,
                                embeddingModelSizeBytes = event.info.sizeBytes,
                                message = "EmbeddingGemma 2 Text 270M скачана",
                            )
                        }
                        withContext(Dispatchers.IO) { embeddingIndexer.refreshStats() }
                    }
                }
            }
        }
    }

    fun cancelEmbeddingDownload() {
        embeddingDownloadJob?.cancel()
        embeddingDownloadJob = null
        _uiState.update { it.copy(embeddingTransferState = ModelTransferState.Idle) }
    }

    fun deleteEmbeddingModel() {
        embeddingIndexJob?.cancel()
        embeddingDownloadJob?.cancel()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                embeddingEngine.close()
                embeddingManager.deleteActiveModel()
                dbHelper.clearEmbeddingsForModel(embeddingEngine.modelId)
                refreshEmbeddingModelState()
                embeddingIndexer.refreshStats()
            }
            _uiState.update {
                it.copy(
                    embeddingTransferState = ModelTransferState.Idle,
                    message = "Модель эмбеддингов и векторы удалены (BM25 продолжает работать)",
                )
            }
        }
    }

    fun startEmbeddingIndexing(forceRebuild: Boolean = false) {
        if (embeddingIndexJob?.isActive == true) return
        val includeReadme = modePrefs.getBoolean(KEY_README_INDEXING_ENABLED, true)
        embeddingIndexJob = viewModelScope.launch {
            val modelPath = withContext(Dispatchers.IO) {
                SharedEmbeddingEngine.getInstalledModelPath(appContext)
            }
            val result = embeddingIndexer.indexAllVerified(
                modelPath = modelPath,
                includeReadme = includeReadme,
                forceRebuild = forceRebuild,
            )
            result.statusMessage?.let { msg ->
                _uiState.update { it.copy(message = msg) }
            }
        }
    }

    fun cancelEmbeddingIndexing() {
        embeddingIndexJob?.cancel()
        embeddingIndexJob = null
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
                embeddingIndexer.refreshStats()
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

    fun notifyMessage(text: String) {
        _uiState.update { it.copy(message = text) }
    }

    fun consumeMessage() {
        _uiState.update { it.copy(message = null) }
    }

    override fun onCleared() {
        searchJob?.cancel()
        syncJob?.cancel()
        embeddingDownloadJob?.cancel()
        embeddingIndexJob?.cancel()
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
        private const val KEY_README_INDEXING_ENABLED = "readme_indexing_enabled"
    }
}
