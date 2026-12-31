package com.example.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.R
import com.example.actions.DeviceToolAllowlist
import com.example.actions.InterceptedVoiceCommand
import com.example.actions.PendingToolConfirmation
import com.example.actions.QuickActionsHelper
import com.example.actions.ToolInputSource
import com.example.actions.ToolValidationResult
import com.example.actions.ValidatedDeviceTool
import com.example.actions.VoiceCommandInterceptor
import com.example.actions.VolumeAction
import com.example.audio.StreamSentenceBuffer
import com.example.audio.StreamingTtsManager
import com.example.audio.SttPolicy
import com.example.audio.SttUiState
import com.example.audio.TtsUiState
import com.example.audio.TtsVoiceMode
import com.example.audio.VoiceSessionController
import com.example.data.AgentsMdLoadResult
import com.example.data.AgentsMdLoader
import com.example.data.AttachmentLoader
import com.example.data.ChatHistoryDatabaseHelper
import com.example.data.MemoryDatabaseHelper
import com.example.data.ModelCatalog
import com.example.data.ModelManager
import com.example.data.ModelsFolderScanner
import com.example.data.ReadmeRagIndexer
import com.example.data.TransferEvent
import com.example.engine.EngineLoadException
import com.example.engine.LiteRtEngine
import com.example.engine.LlmEngine
import com.example.engine.SharedEmbeddingEngine
import com.example.engine.ThinkTagFilter
import com.example.model.AboutReportFormatter
import com.example.model.BackendPolicy
import com.example.model.BenchmarkMetrics
import com.example.model.BenchmarkReportFormatter
import com.example.model.ChatContextBudgetHelper
import com.example.model.ChatMessageSource
import com.example.model.ChatMode
import com.example.model.ChatSessionTurn
import com.example.model.ChatTarget
import com.example.model.ChatThreadSummary
import com.example.model.ComputeBackend
import com.example.model.ContextUsageSnapshot
import com.example.model.DeviceInfo
import com.example.model.DeviceRamHelper
import com.example.model.DownloadProgressState
import com.example.model.EngineState
import com.example.model.FolderModelEntry
import com.example.model.GenerationParamsSettings
import com.example.model.LocalModelInfo
import com.example.model.MemoryEntry
import com.example.model.ModelSpec
import com.example.model.ModelTransferState
import com.example.model.ModelsFolderState
import com.example.model.ModelVerificationStatus
import com.example.model.BatteryStatusSnapshot
import com.example.model.PcAgentUiState
import com.example.model.PendingAttachment
import com.example.model.ProactiveAlert
import com.example.model.ProactiveMonitor
import com.example.model.ProactiveRulesEngine
import com.example.model.ProactiveSettings
import com.example.model.ProactiveTriggerType
import com.example.model.ReturnSummaryContext
import com.example.model.SessionChatHistory
import com.example.model.SttEngine
import com.example.model.VisionCapabilityHelper
import com.example.nativebridge.VoskSttEngine
import com.example.network.LlmNetworkClient
import com.example.network.PcAddressValidator
import com.example.security.SecureTokenStore
import com.example.storage.VoskModelManager
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class BenchmarkUiState(
  val modelCatalog: List<ModelSpec> = ModelSpec.DEFAULT_CATALOG,
  val activeMode: ChatMode = ChatMode.CHAT,
  val modeModelAssignments: Map<ChatMode, String> = ChatMode.defaultAssignments(),
  val modelSpec: ModelSpec = ModelSpec.QWEN_3_5_0_8B,
  val localModel: LocalModelInfo = LocalModelInfo(fileName = ModelSpec.QWEN_3_5_0_8B.fileName),
  val localModelsById: Map<String, LocalModelInfo> = emptyMap(),
  val loadedModelId: String? = null,
  val availableStorageBytes: Long = 0L,
  val transferState: ModelTransferState = ModelTransferState.Idle,
  val selectedBackend: ComputeBackend = ComputeBackend.CPU,
  val allowedBackends: List<ComputeBackend> = listOf(ComputeBackend.CPU),
  val backendRestrictionNote: String? = null,
  val folderState: ModelsFolderState = ModelsFolderState(),
  val engineState: EngineState = EngineState.Unloaded,
  val promptText: String = "",
  val lastSentPrompt: String = "",
  val responseText: String = "",
  val activeChatId: String = "",
  val sessionHistory: List<ChatSessionTurn> = emptyList(),
  val chatThreads: List<ChatThreadSummary> = emptyList(),
  val ctxUsage: ContextUsageSnapshot = ContextUsageSnapshot(usedTokens = 0, maxTokens = 2048),
  val ctxIsApproximate: Boolean = true,
  val injectRagContext: Boolean = true,
  val readmeIndexingEnabled: Boolean = true,
  val lastRagChunkCount: Int = 0,
  val systemPrompt: String = "",
  val agentsMdEnabled: Boolean = false,
  val agentsMdFolderUri: String? = null,
  val agentsMdFolderName: String? = null,
  val agentsMdContent: String = "",
  val agentsMdTruncated: Boolean = false,
  val agentsMdStatusMessage: String? = null,
  val autoCompressEnabled: Boolean = true,
  val lastContextCompressed: Boolean = false,
  val proactiveSettings: ProactiveSettings = ProactiveSettings(),
  val generationParams: GenerationParamsSettings = GenerationParamsSettings(),
  val totalRamGb: Int = 0,
  val missingModelNoticeSpec: ModelSpec? = null,
  val ttsState: TtsUiState = TtsUiState(),
  val showOnlineTtsConsentDialog: Boolean = false,
  val sttState: SttUiState = SttUiState(),
  val chatTarget: ChatTarget = ChatTarget.PHONE,
  val pendingAttachment: PendingAttachment? = null,
  val pendingToolConfirmation: PendingToolConfirmation? = null,
  val pcState: PcAgentUiState = PcAgentUiState(),
  val isFlashlightOn: Boolean = false,
  val lastResponseFromQuickAction: Boolean = false,
  val lastResponseBadge: String? = null,
  val metrics: BenchmarkMetrics = BenchmarkMetrics(),
  val lastErrorText: String? = null,
  val transientMessage: String? = null,
) {
  val isGenerating: Boolean
    get() = engineState is EngineState.Generating || pcState.isStreaming

  val isTransferring: Boolean
    get() = transferState is ModelTransferState.CheckingSpace ||
      transferState is ModelTransferState.Downloading ||
      transferState is ModelTransferState.Verifying ||
      transferState is ModelTransferState.Importing

  val isEngineLoaded: Boolean
    get() = engineState is EngineState.Ready || engineState is EngineState.Generating

  val isAgentsMdActive: Boolean
    get() = agentsMdEnabled && agentsMdContent.isNotBlank()

  val canAttachPhoto: Boolean
    get() = chatTarget == ChatTarget.PHONE && VisionCapabilityHelper.supportsVision(modelSpec)

  val photoUnavailableReason: String?
    get() = VisionCapabilityHelper.unavailableReason(modelSpec, chatTarget)
}

class BenchmarkViewModel(
  application: Application,
) : AndroidViewModel(application) {

  private val modelCatalog: List<ModelSpec> = ModelCatalog.loadFromAssets(application.applicationContext)
  private val modelManagers: Map<String, ModelManager> = modelCatalog.associate { spec ->
    spec.id to ModelManager(application.applicationContext, spec)
  }
  private val modePrefs = application.applicationContext.getSharedPreferences(MODE_PREFS_NAME, Context.MODE_PRIVATE)
  private val memoryDb = MemoryDatabaseHelper(application.applicationContext)
  private val chatHistoryDb = ChatHistoryDatabaseHelper(application.applicationContext)
  @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
  private val chatDbDispatcher = Dispatchers.IO.limitedParallelism(1)
  private val totalRamGb: Int = DeviceRamHelper.getTotalRamGb(application.applicationContext)
  private var llmEngine: LlmEngine = LiteRtEngine(application.applicationContext)
  private val pcClient = LlmNetworkClient()
  private var pcCommandSender: (
    pcHost: String,
    command: String,
    authToken: String,
    extraArgs: org.json.JSONObject?,
  ) -> kotlinx.coroutines.flow.Flow<com.example.network.PcCommandResponse> = pcClient::sendPcCommandStream
  private val tokenStore = SecureTokenStore(application.applicationContext)
  private val ttsManager = StreamingTtsManager(application.applicationContext, viewModelScope)
  private val voiceSession = VoiceSessionController()
  private val historySeq = AtomicLong(System.currentTimeMillis() * 1000L)
  @Volatile
  private var needsHistoryReplay: Boolean = false
  @Volatile
  private var activeCompressedSummary: String = ""
  @Volatile
  private var activeCompressedMessageCount: Int = 0
  @Volatile
  private var isAppInForeground: Boolean = false
  private val lastProactiveAlertAt = mutableMapOf<ProactiveTriggerType, Long>()
  private val proactiveMonitor = ProactiveMonitor(
    context = application.applicationContext,
    scope = viewModelScope,
    onSnapshot = { snapshot -> handleProactiveBatterySnapshot(snapshot) },
  )
  private var pendingQuickTurnId: Long? = null
  private val sttPrefs = application.applicationContext.getSharedPreferences(STT_PREFS_NAME, Context.MODE_PRIVATE)

  internal fun setLlmEngineForTest(engine: LlmEngine) {
    llmEngine = engine
  }

  internal fun setPcCommandSenderForTest(
    sender: (
      pcHost: String,
      command: String,
      authToken: String,
      extraArgs: org.json.JSONObject?,
    ) -> kotlinx.coroutines.flow.Flow<com.example.network.PcCommandResponse>,
  ) {
    pcCommandSender = sender
  }

  internal fun setPendingAttachmentForTest(attachment: PendingAttachment?) {
    _uiState.update { it.copy(pendingAttachment = attachment) }
  }

  private val deviceInfo = DeviceInfo(
    manufacturer = Build.MANUFACTURER.orEmpty(),
    model = Build.MODEL.orEmpty(),
    androidRelease = Build.VERSION.RELEASE.orEmpty(),
    sdkInt = Build.VERSION.SDK_INT,
    supportedAbis = Build.SUPPORTED_ABIS.joinToString(", ").ifBlank { "unknown" },
    appVersion = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
  )

  private val initialMode = readInitialActiveMode()
  private val initialChatTarget = readInitialChatTarget()
  private val initialPcHost = modePrefs.getString(KEY_PC_HOST, PcAgentUiState.DEFAULT_HOST)
    ?.ifBlank { PcAgentUiState.DEFAULT_HOST }
    ?: PcAgentUiState.DEFAULT_HOST
  private val initialAssignments = readInitialModeAssignments()
  private val initialSpec = resolveModelSpec(initialMode, initialAssignments)
  private val initialLocalModels = inspectAllModels()
  private val initialLocalModel = initialLocalModels[initialSpec.id] ?: LocalModelInfo(
    fileName = initialSpec.fileName,
    sizeBytes = initialSpec.expectedSizeBytes,
  )
  private val initialAllowedBackends = BackendPolicy.allowedBackends(initialSpec, initialLocalModel)
  private val initialRestrictionNote = BackendPolicy.restrictionReason(initialSpec, initialLocalModel)
  private val initialBackendResolution = resolveInitialBackend(
    spec = initialSpec,
    localModel = initialLocalModel,
    allowedBackends = initialAllowedBackends,
  )
  private val savedFolderUriString = modePrefs.getString(KEY_MODELS_FOLDER_URI, null)
  private val savedAgentsEnabled = modePrefs.getBoolean(KEY_AGENTS_ENABLED, false)
  private val savedAgentsFolderUri = modePrefs.getString(KEY_AGENTS_FOLDER_URI, null)
  private val savedReadmeIndexingEnabled = modePrefs.getBoolean(KEY_README_INDEXING_ENABLED, true)
  private val savedAutoCompressEnabled = modePrefs.getBoolean(KEY_AUTO_COMPRESS_75, true)

  private val _uiState = MutableStateFlow(
    BenchmarkUiState(
      modelCatalog = modelCatalog,
      activeMode = initialMode,
      modeModelAssignments = initialAssignments,
      modelSpec = initialSpec,
      localModel = initialLocalModel,
      localModelsById = initialLocalModels,
      availableStorageBytes = activeModelManager(initialSpec.id).getAvailableStorageBytes(),
      selectedBackend = initialBackendResolution.first,
      allowedBackends = initialAllowedBackends,
      backendRestrictionNote = initialRestrictionNote,
      folderState = ModelsFolderState(
        folderUriString = savedFolderUriString,
        folderDisplayName = savedFolderUriString?.let {
          runCatching { ModelsFolderScanner.getFolderDisplayName(application.applicationContext, Uri.parse(it)) }.getOrNull()
        },
      ),
      readmeIndexingEnabled = savedReadmeIndexingEnabled,
      systemPrompt = modePrefs.getString(KEY_SYSTEM_PROMPT, "").orEmpty(),
      agentsMdEnabled = savedAgentsEnabled,
      agentsMdFolderUri = savedAgentsFolderUri,
      agentsMdFolderName = savedAgentsFolderUri?.let {
        runCatching { ModelsFolderScanner.getFolderDisplayName(application.applicationContext, Uri.parse(it)) }.getOrNull()
      },
      autoCompressEnabled = savedAutoCompressEnabled,
      proactiveSettings = readInitialProactiveSettings(),
      generationParams = readInitialGenerationParams(),
      totalRamGb = totalRamGb,
      activeChatId = newChatId(),
      ctxUsage = ChatContextBudgetHelper.estimateUsage(
        nCtx = DeviceRamHelper.autoContextSizeForModel(
          totalRamGb = totalRamGb,
          modelFileName = initialSpec.fileName,
          modelSizeBytes = initialSpec.expectedSizeBytes,
        ),
        systemPrompt = modePrefs.getString(KEY_SYSTEM_PROMPT, "").orEmpty(),
        turns = emptyList(),
        currentPrompt = "",
        injectRagContext = true,
      ),
      ttsState = ttsManager.state.value,
      sttState = readInitialSttState(application),
      chatTarget = initialChatTarget,
      pcState = PcAgentUiState(
        host = initialPcHost,
        hasSavedToken = tokenStore.hasStoredToken(),
      ),
      transientMessage = initialBackendResolution.second,
    ),
  )
  val uiState: StateFlow<BenchmarkUiState> = _uiState.asStateFlow()

  private var transferJob: Job? = null
  private var engineLoadJob: Job? = null
  private var generationJob: Job? = null
  private var voskDownloadJob: Job? = null
  private var pcCheckJob: Job? = null
  private var lastForwardedTtsErrorId: Long = 0L

  init {
    viewModelScope.launch {
      ttsManager.state.collect { ttsSnapshot ->
        val newError = if (
          ttsSnapshot.errorEventId > lastForwardedTtsErrorId &&
          !ttsSnapshot.lastErrorMessage.isNullOrBlank()
        ) {
          lastForwardedTtsErrorId = ttsSnapshot.errorEventId
          ttsSnapshot.lastErrorMessage
        } else {
          null
        }
        _uiState.update { state ->
          state.copy(
            ttsState = ttsSnapshot,
            metrics = state.metrics.copy(
              ttsVoiceName = ttsSnapshot.selectedVoiceName,
              ttsRequiresNetwork = ttsSnapshot.selectedVoiceRequiresNetwork,
              ttsTimeToFirstAudioMs = ttsSnapshot.lastFirstAudioMs,
            ),
            transientMessage = newError ?: state.transientMessage,
          )
        }
      }
    }
    viewModelScope.launch {
      refreshVoskStateAndPreload()
    }
    refreshChatThreads()
    if (!savedFolderUriString.isNullOrBlank()) {
      viewModelScope.launch {
        restoreSavedModelsFolder(savedFolderUriString)
      }
    }
    if (savedAgentsEnabled && !savedAgentsFolderUri.isNullOrBlank()) {
      viewModelScope.launch {
        reloadAgentsMdInternal(savedAgentsFolderUri, notifyOnIssue = false)
      }
    }
    if (savedReadmeIndexingEnabled) {
      viewModelScope.launch(Dispatchers.IO) {
        runCatching { memoryDb.ensureReadmeUpToDate() }
      }
    }
    loadProactiveCooldowns()
  }

  private fun resolveInitialBackend(
    spec: ModelSpec,
    localModel: LocalModelInfo,
    allowedBackends: List<ComputeBackend>,
  ): Pair<ComputeBackend, String?> {
    val savedName = modePrefs.getString(KEY_SELECTED_BACKEND, ComputeBackend.CPU.name)
    val saved = runCatching { ComputeBackend.valueOf(savedName.orEmpty()) }.getOrDefault(ComputeBackend.CPU)
    return if (saved in allowedBackends) {
      saved to null
    } else {
      modePrefs.edit().putString(KEY_SELECTED_BACKEND, ComputeBackend.CPU.name).apply()
      val notice = if (saved == ComputeBackend.GPU) {
        BackendPolicy.switchedFromGpuMessage(spec, localModel)
      } else {
        null
      }
      ComputeBackend.CPU to notice
    }
  }

  private fun readInitialSttState(app: Application): SttUiState {
    val savedEngineName = sttPrefs.getString(KEY_STT_ENGINE, SttEngine.ANDROID_SPEECH.name)
    val savedEngine = runCatching { SttEngine.valueOf(savedEngineName ?: "") }
      .getOrDefault(SttEngine.ANDROID_SPEECH)
    val savedSha = sttPrefs.getString(KEY_VOSK_SHA256, null)
    val autoSendVoice = sttPrefs.getBoolean(KEY_AUTO_SEND_VOICE, true)
    val installDir = VoskModelManager.getInstallDir(app)
    val installed = VoskModelManager.isModelInstalled(installDir)
    return SttUiState(
      selectedEngine = savedEngine,
      voskModelInstalled = installed,
      voskModelInstallPath = installDir.absolutePath,
      voskVerifiedSha256 = savedSha,
      autoSendVoice = autoSendVoice,
    )
  }

  private suspend fun refreshVoskStateAndPreload() = withContext(Dispatchers.IO) {
    val app = getApplication<Application>()
    val dir = VoskModelManager.getInstallDir(app)
    val installed = VoskModelManager.isModelInstalled(dir)
    val caps = VoskSttEngine.getCapabilities()
    val updatedCaps = if (installed && caps.jniLoaded && caps.voskLinked && !caps.modelLoaded) {
      VoskSttEngine.loadModel(dir.absolutePath, 16000f)
      VoskSttEngine.getCapabilities()
    } else {
      caps
    }
    _uiState.update { state ->
      state.copy(
        sttState = state.sttState.copy(
          voskModelInstalled = installed,
          voskModelInstallPath = dir.absolutePath,
          voskCapabilities = updatedCaps,
        ),
      )
    }
  }

  private fun readInitialActiveMode(): ChatMode {
    val saved = modePrefs.getString(KEY_ACTIVE_MODE, ChatMode.CHAT.name)
    return runCatching { ChatMode.valueOf(saved.orEmpty()) }.getOrDefault(ChatMode.CHAT)
  }

  private fun readInitialChatTarget(): ChatTarget {
    val saved = modePrefs.getString(KEY_CHAT_TARGET, ChatTarget.PHONE.name)
    return runCatching { ChatTarget.valueOf(saved.orEmpty()) }.getOrDefault(ChatTarget.PHONE)
  }

  fun selectChatTarget(target: ChatTarget) {
    if (_uiState.value.isGenerating) {
      _uiState.update { it.copy(transientMessage = "Сначала остановите генерацию.") }
      return
    }
    modePrefs.edit().putString(KEY_CHAT_TARGET, target.name).apply()
    _uiState.update { state ->
      val droppedAttachment = target == ChatTarget.PC && state.pendingAttachment != null
      state.copy(
        chatTarget = target,
        pendingAttachment = if (target == ChatTarget.PC) null else state.pendingAttachment,
        pendingToolConfirmation = if (target == ChatTarget.PC) null else state.pendingToolConfirmation,
        missingModelNoticeSpec = if (target == ChatTarget.PC) null else state.missingModelNoticeSpec,
        pcState = state.pcState.copy(errorMessage = null),
        transientMessage = if (droppedAttachment) {
          "Вложение снято: в режиме ПК вложения недоступны."
        } else {
          state.transientMessage
        },
      )
    }
  }

  fun clearPendingAttachment() {
    _uiState.update { it.copy(pendingAttachment = null) }
  }

  fun attachTextFile(uri: Uri) {
    if (_uiState.value.chatTarget == ChatTarget.PC) {
      _uiState.update { it.copy(transientMessage = "Вложения недоступны в режиме ПК.") }
      return
    }
    if (_uiState.value.isGenerating) {
      _uiState.update { it.copy(transientMessage = "Сначала остановите генерацию.") }
      return
    }
    val maxChars = AttachmentLoader.maxCharsForContext(currentModelContextLimit(_uiState.value.modelSpec))
    viewModelScope.launch {
      val result = withContext(Dispatchers.IO) {
        AttachmentLoader.loadTextFile(getApplication(), uri, maxChars)
      }
      result
        .onSuccess { attachment ->
          val notice = if (attachment.truncated) {
            "Файл «${attachment.displayName}» обрезан до ${attachment.content.length} из ${attachment.originalLength} симв. (лимит контекста)."
          } else {
            null
          }
          _uiState.update { state ->
            if (state.chatTarget == ChatTarget.PC) {
              state.copy(transientMessage = "Вложения недоступны в режиме ПК.")
            } else {
              state.copy(
                pendingAttachment = attachment,
                transientMessage = notice ?: state.transientMessage,
              )
            }
          }
        }
        .onFailure { err ->
          val msg = err.message?.takeIf { it.isNotBlank() } ?: "Не удалось прочитать файл."
          _uiState.update { it.copy(transientMessage = msg) }
        }
    }
  }

  fun attachPhoto(uri: Uri) {
    val current = _uiState.value
    if (current.chatTarget == ChatTarget.PC) {
      _uiState.update { it.copy(transientMessage = "Вложения недоступны в режиме ПК.") }
      return
    }
    if (!VisionCapabilityHelper.supportsVision(current.modelSpec)) {
      val reason = VisionCapabilityHelper.unavailableReason(current.modelSpec, current.chatTarget)
      _uiState.update { it.copy(transientMessage = reason) }
      return
    }
    if (current.isGenerating) {
      _uiState.update { it.copy(transientMessage = "Сначала остановите генерацию.") }
      return
    }
    viewModelScope.launch {
      val result = withContext(Dispatchers.IO) {
        AttachmentLoader.loadPhoto(getApplication(), uri)
      }
      result
        .onSuccess { attachment ->
          _uiState.update { state ->
            if (state.chatTarget == ChatTarget.PC || !VisionCapabilityHelper.supportsVision(state.modelSpec)) {
              state.copy(
                pendingAttachment = null,
                transientMessage = VisionCapabilityHelper.unavailableReason(state.modelSpec, state.chatTarget),
              )
            } else {
              state.copy(pendingAttachment = attachment)
            }
          }
        }
        .onFailure { err ->
          val msg = err.message?.takeIf { it.isNotBlank() } ?: "Не удалось загрузить фото."
          _uiState.update { it.copy(transientMessage = msg) }
        }
    }
  }

  fun updatePcHost(host: String) {
    modePrefs.edit().putString(KEY_PC_HOST, host).apply()
    _uiState.update { state ->
      state.copy(
        pcState = state.pcState.copy(
          host = host,
          isReachable = false,
          connectionStatus = null,
          errorMessage = null,
        ),
      )
    }
  }

  fun updatePcTokenDraft(draft: String) {
    _uiState.update { state ->
      state.copy(pcState = state.pcState.copy(tokenDraft = draft))
    }
  }

  fun savePcToken() {
    val draft = _uiState.value.pcState.tokenDraft.trim()
    if (draft.isEmpty()) return
    val saved = tokenStore.saveToken(draft)
    _uiState.update { state ->
      if (saved) {
        state.copy(
          pcState = state.pcState.copy(
            tokenDraft = "",
            hasSavedToken = true,
            errorMessage = null,
          ),
          transientMessage = "Токен сохранён в Android Keystore.",
        )
      } else {
        state.copy(
          pcState = state.pcState.copy(
            errorMessage = "Не удалось зашифровать токен через Android Keystore. Открытый текст не сохранён.",
          ),
          transientMessage = "Android Keystore недоступен — токен не сохранён.",
        )
      }
    }
  }

  fun clearPcToken() {
    tokenStore.clearToken()
    _uiState.update { state ->
      state.copy(
        pcState = state.pcState.copy(
          tokenDraft = "",
          hasSavedToken = false,
        ),
        transientMessage = "Токен удалён из Android Keystore.",
      )
    }
  }

  fun testPcConnection() {
    val host = _uiState.value.pcState.host
    val validation = PcAddressValidator.validateBaseUrl(host)
    if (validation.isFailure) {
      val reason = validation.exceptionOrNull()?.message ?: "Недопустимый адрес PC Agent."
      _uiState.update { state ->
        state.copy(
          pcState = state.pcState.copy(
            isChecking = false,
            isReachable = false,
            connectionStatus = null,
            errorMessage = reason,
          ),
          transientMessage = reason,
        )
      }
      return
    }
    pcCheckJob?.cancel()
    val effectiveToken = resolveActivePcToken()
    _uiState.update { state ->
      state.copy(
        pcState = state.pcState.copy(
          isChecking = true,
          connectionStatus = null,
          errorMessage = null,
        ),
      )
    }
    pcCheckJob = viewModelScope.launch {
      val result = pcClient.testPcConnection(host, effectiveToken)
      result.fold(
        onSuccess = { statusText ->
          _uiState.update { state ->
            state.copy(
              pcState = state.pcState.copy(
                isChecking = false,
                isReachable = true,
                connectionStatus = statusText,
                errorMessage = null,
              ),
              transientMessage = "PC Agent: $statusText",
            )
          }
        },
        onFailure = { err ->
          val msg = err.message?.takeIf { it.isNotBlank() } ?: err::class.java.simpleName
          _uiState.update { state ->
            state.copy(
              pcState = state.pcState.copy(
                isChecking = false,
                isReachable = false,
                connectionStatus = null,
                errorMessage = "Нет связи с PC Agent: $msg",
              ),
              transientMessage = "Нет связи с PC Agent: $msg",
            )
          }
        },
      )
    }
  }

  private fun resolveActivePcToken(): String {
    val draft = _uiState.value.pcState.tokenDraft.trim()
    return if (draft.isNotEmpty()) draft else tokenStore.loadToken()
  }

  private fun readInitialModeAssignments(): Map<ChatMode, String> {
    val validIds = modelCatalog.map { it.id }.toSet()
    return ChatMode.entries.associateWith { mode ->
      val savedId = modePrefs.getString(modeModelPrefKey(mode), null)
      when {
        savedId != null && savedId in validIds -> savedId
        mode.defaultModelId in validIds -> mode.defaultModelId
        else -> modelCatalog.first().id
      }
    }
  }

  private fun modeModelPrefKey(mode: ChatMode): String = "mode_${mode.name.lowercase()}_model_id"

  private fun resolveModelSpec(mode: ChatMode, assignments: Map<ChatMode, String>): ModelSpec {
    val id = assignments[mode] ?: mode.defaultModelId
    return modelCatalog.firstOrNull { it.id == id } ?: modelCatalog.first()
  }

  private fun activeModelManager(specId: String = _uiState.value.modelSpec.id): ModelManager {
    return modelManagers[specId] ?: modelManagers.values.first()
  }

  private fun inspectAllModels(): Map<String, LocalModelInfo> {
    return modelManagers.mapValues { (_, manager) -> manager.inspectLocalModel() }
  }

  /**
   * Switches between Chat / Reasoning / Code modes.
   * Locked during generation. Enforces a single loaded engine in memory.
   */
  fun selectChatMode(mode: ChatMode) {
    if (_uiState.value.isGenerating) {
      _uiState.update { it.copy(transientMessage = "Нельзя переключать режим во время генерации.") }
      return
    }
    modePrefs.edit().putString(KEY_ACTIVE_MODE, mode.name).apply()
    val targetSpec = resolveModelSpec(mode, _uiState.value.modeModelAssignments)
    val allLocal = inspectAllModels()
    val targetLocal = allLocal[targetSpec.id] ?: LocalModelInfo(
      fileName = targetSpec.fileName,
      sizeBytes = targetSpec.expectedSizeBytes,
    )
    val allowed = BackendPolicy.allowedBackends(targetSpec, targetLocal)
    val restrictionNote = BackendPolicy.restrictionReason(targetSpec, targetLocal)
    val currentBackend = _uiState.value.selectedBackend
    val switchedFromGpu = currentBackend == ComputeBackend.GPU && ComputeBackend.GPU !in allowed
    val resolvedBackend = if (currentBackend in allowed) currentBackend else ComputeBackend.CPU
    if (switchedFromGpu) {
      modePrefs.edit().putString(KEY_SELECTED_BACKEND, ComputeBackend.CPU.name).apply()
    }
    val isModelMissing = targetLocal.absolutePath.isNullOrBlank() && _uiState.value.chatTarget == ChatTarget.PHONE
    _uiState.update { state ->
      val dropPhoto = state.pendingAttachment is PendingAttachment.Photo &&
        !VisionCapabilityHelper.supportsVision(targetSpec)
      val nextAttachment = if (dropPhoto) null else state.pendingAttachment
      val dropPhotoNote = if (dropPhoto) {
        "Фото снято: ${targetSpec.displayName} не поддерживает изображения."
      } else {
        null
      }
      state.copy(
        activeMode = mode,
        modelSpec = targetSpec,
        localModelsById = allLocal,
        localModel = targetLocal,
        pendingAttachment = nextAttachment,
        availableStorageBytes = activeModelManager(targetSpec.id).getAvailableStorageBytes(),
        selectedBackend = resolvedBackend,
        allowedBackends = allowed,
        backendRestrictionNote = restrictionNote,
        missingModelNoticeSpec = if (isModelMissing) targetSpec else null,
        lastErrorText = null,
        transientMessage = when {
          dropPhotoNote != null -> dropPhotoNote
          switchedFromGpu && isModelMissing ->
            "${BackendPolicy.switchedFromGpuMessage(targetSpec, targetLocal)} Модель не скачана."
          switchedFromGpu ->
            BackendPolicy.switchedFromGpuMessage(targetSpec, targetLocal)
          isModelMissing ->
            "Модель ${targetSpec.displayName} не скачана. Откройте раздел «Модель»."
          else ->
            state.transientMessage
        },
      )
    }
    syncEngineForSelectedModel(targetSpec, targetLocal)
  }

  /**
   * Reassigns the catalog model used for the currently active mode and persists the choice.
   */
  fun assignModelToCurrentMode(modelId: String) {
    if (_uiState.value.isGenerating) {
      _uiState.update { it.copy(transientMessage = "Нельзя менять модель во время генерации.") }
      return
    }
    val targetSpec = modelCatalog.firstOrNull { it.id == modelId } ?: return
    val currentMode = _uiState.value.activeMode
    modePrefs.edit().putString(modeModelPrefKey(currentMode), modelId).apply()
    val updatedAssignments = _uiState.value.modeModelAssignments.toMutableMap().apply {
      put(currentMode, modelId)
    }
    val allLocal = inspectAllModels()
    val targetLocal = allLocal[targetSpec.id] ?: LocalModelInfo(
      fileName = targetSpec.fileName,
      sizeBytes = targetSpec.expectedSizeBytes,
    )
    val allowed = BackendPolicy.allowedBackends(targetSpec, targetLocal)
    val restrictionNote = BackendPolicy.restrictionReason(targetSpec, targetLocal)
    val currentBackend = _uiState.value.selectedBackend
    val switchedFromGpu = currentBackend == ComputeBackend.GPU && ComputeBackend.GPU !in allowed
    val resolvedBackend = if (currentBackend in allowed) currentBackend else ComputeBackend.CPU
    if (switchedFromGpu) {
      modePrefs.edit().putString(KEY_SELECTED_BACKEND, ComputeBackend.CPU.name).apply()
    }
    val isModelMissing = targetLocal.absolutePath.isNullOrBlank() && _uiState.value.chatTarget == ChatTarget.PHONE
    _uiState.update { state ->
      val dropPhoto = state.pendingAttachment is PendingAttachment.Photo &&
        !VisionCapabilityHelper.supportsVision(targetSpec)
      val nextAttachment = if (dropPhoto) null else state.pendingAttachment
      val dropPhotoNote = if (dropPhoto) {
        "Фото снято: ${targetSpec.displayName} не поддерживает изображения."
      } else {
        null
      }
      state.copy(
        modeModelAssignments = updatedAssignments,
        modelSpec = targetSpec,
        localModelsById = allLocal,
        localModel = targetLocal,
        pendingAttachment = nextAttachment,
        availableStorageBytes = activeModelManager(targetSpec.id).getAvailableStorageBytes(),
        selectedBackend = resolvedBackend,
        allowedBackends = allowed,
        backendRestrictionNote = restrictionNote,
        missingModelNoticeSpec = if (isModelMissing) targetSpec else null,
        lastErrorText = null,
        transientMessage = when {
          dropPhotoNote != null -> dropPhotoNote
          switchedFromGpu && isModelMissing ->
            "${BackendPolicy.switchedFromGpuMessage(targetSpec, targetLocal)} Модель не скачана."
          switchedFromGpu ->
            BackendPolicy.switchedFromGpuMessage(targetSpec, targetLocal)
          isModelMissing ->
            "Модель ${targetSpec.displayName} не скачана. Откройте раздел «Модель»."
          else ->
            state.transientMessage
        },
      )
    }
    syncEngineForSelectedModel(targetSpec, targetLocal)
  }

  private fun syncEngineForSelectedModel(targetSpec: ModelSpec, targetLocal: LocalModelInfo) {
    if (_uiState.value.isTransferring) return
    val hasModelFile = !targetLocal.absolutePath.isNullOrBlank()
    val targetBackend = _uiState.value.selectedBackend

    if (!hasModelFile) {
      // Single-engine rule: unload previous model when switching to a mode whose model isn't downloaded.
      if (llmEngine.isInitialized || engineLoadJob?.isActive == true) {
        engineLoadJob?.cancel()
        engineLoadJob = null
        viewModelScope.launch {
          stopGenerationAndWait()
          llmEngine.close()
          _uiState.update { state ->
            state.copy(
              engineState = EngineState.Unloaded,
              loadedModelId = null,
              metrics = state.metrics.copy(engineLoadMs = null, actualBackend = null),
            )
          }
        }
      } else {
        _uiState.update { state ->
          state.copy(
            engineState = EngineState.Unloaded,
            loadedModelId = null,
            metrics = state.metrics.copy(engineLoadMs = null, actualBackend = null),
          )
        }
      }
      return
    }

    if (
      llmEngine.isInitialized &&
      _uiState.value.loadedModelId == targetSpec.id &&
      llmEngine.activeBackend == targetBackend
    ) {
      return
    }

    engineLoadJob?.cancel()
    engineLoadJob = null
    loadEngine(targetBackend = targetBackend, targetSpec = targetSpec)
  }

  fun refreshStorageAndModel() {
    val allLocal = inspectAllModels()
    val currentSpec = _uiState.value.modelSpec
    _uiState.update { state ->
      state.copy(
        localModelsById = allLocal,
        localModel = allLocal[currentSpec.id] ?: state.localModel,
        availableStorageBytes = activeModelManager(currentSpec.id).getAvailableStorageBytes(),
      )
    }
  }

  fun startOrResumeDownload(forceRestart: Boolean = false) {
    if (transferJob?.isActive == true) return
    val spec = _uiState.value.modelSpec
    if (!spec.isDownloadMetadataComplete) {
      _uiState.update {
        it.copy(
          transientMessage = "Скачивание ${spec.displayName} недоступно: не зафиксирована ревизия/SHA-256 (TODO). Импортируйте файл вручную.",
        )
      }
      return
    }
    val manager = activeModelManager(spec.id)

    transferJob = viewModelScope.launch {
      if (_uiState.value.isEngineLoaded || _uiState.value.isGenerating) {
        stopGenerationAndWait()
        llmEngine.close()
        _uiState.update {
          it.copy(
            engineState = EngineState.Unloaded,
            loadedModelId = null,
            metrics = it.metrics.copy(actualBackend = null, engineLoadMs = null),
          )
        }
      }

      manager.downloadModel(forceRestart = forceRestart).collect { event ->
        when (event) {
          is TransferEvent.StateChanged -> {
            _uiState.update { state ->
              val updatedError = (event.state as? ModelTransferState.Error)?.message ?: state.lastErrorText
              state.copy(
                transferState = event.state,
                availableStorageBytes = manager.getAvailableStorageBytes(),
                lastErrorText = if (event.state is ModelTransferState.Downloading) null else updatedError,
              )
            }
          }
          is TransferEvent.Completed -> {
            val allLocal = inspectAllModels()
            _uiState.update { state ->
              state.copy(
                localModelsById = allLocal,
                localModel = if (state.modelSpec.id == spec.id) event.info else state.localModel,
                missingModelNoticeSpec = if (state.missingModelNoticeSpec?.id == spec.id) null else state.missingModelNoticeSpec,
                transferState = ModelTransferState.Idle,
                availableStorageBytes = manager.getAvailableStorageBytes(),
                lastErrorText = null,
                transientMessage = "Модель готова и проверена по SHA256: ${spec.displayName}",
              )
            }
          }
        }
      }

      // Refresh partial byte count if download stopped early.
      val refreshedAll = inspectAllModels()
      _uiState.update { state ->
        state.copy(
          localModelsById = refreshedAll,
          localModel = refreshedAll[state.modelSpec.id] ?: state.localModel,
          availableStorageBytes = activeModelManager(state.modelSpec.id).getAvailableStorageBytes(),
        )
      }
    }
  }

  fun pauseDownload() {
    transferJob?.cancel()
    transferJob = null
    val spec = _uiState.value.modelSpec
    val manager = activeModelManager(spec.id)
    val allLocal = inspectAllModels()
    val local = allLocal[spec.id] ?: manager.inspectLocalModel()
    _uiState.update { state ->
      state.copy(
        localModelsById = allLocal,
        localModel = local,
        transferState = if (local.partialBytes > 0L) {
          ModelTransferState.Paused(local.partialBytes, spec.expectedSizeBytes)
        } else {
          ModelTransferState.Idle
        },
        availableStorageBytes = manager.getAvailableStorageBytes(),
        transientMessage = "Скачивание приостановлено. Прогресс сохранён.",
      )
    }
  }

  fun onModelsFolderSelected(treeUri: Uri) {
    val app = getApplication<Application>()
    val permissionResult = runCatching {
      app.contentResolver.takePersistableUriPermission(
        treeUri,
        Intent.FLAG_GRANT_READ_URI_PERMISSION,
      )
    }
    val persisted = permissionResult.isSuccess || ModelsFolderScanner.hasPersistedReadPermission(app, treeUri)
    val uriString = treeUri.toString()
    if (persisted) {
      modePrefs.edit().putString(KEY_MODELS_FOLDER_URI, uriString).apply()
    }
    val folderName = ModelsFolderScanner.getFolderDisplayName(app, treeUri)
    _uiState.update { state ->
      state.copy(
        folderState = state.folderState.copy(
          folderUriString = uriString,
          folderDisplayName = folderName,
          isScanning = true,
          errorMessage = null,
        ),
        transientMessage = if (!persisted) {
          "Папка открыта, но система не разрешила сохранить доступ между запусками."
        } else {
          state.transientMessage
        },
      )
    }
    viewModelScope.launch {
      performFolderScan(treeUri, folderName)
    }
  }

  fun refreshModelsFolder() {
    val uriString = _uiState.value.folderState.folderUriString ?: return
    val uri = Uri.parse(uriString)
    viewModelScope.launch {
      restoreSavedModelsFolder(uriString, explicitRefresh = true)
    }
  }

  private suspend fun restoreSavedModelsFolder(uriString: String, explicitRefresh: Boolean = false) {
    val app = getApplication<Application>()
    val uri = Uri.parse(uriString)
    if (!ModelsFolderScanner.hasPersistedReadPermission(app, uri)) {
      _uiState.update { state ->
        state.copy(
          folderState = state.folderState.copy(
            folderUriString = uriString,
            isScanning = false,
            files = emptyList(),
            errorMessage = app.getString(R.string.folder_access_lost),
          ),
          transientMessage = if (explicitRefresh) app.getString(R.string.folder_access_lost) else state.transientMessage,
        )
      }
      return
    }
    val folderName = ModelsFolderScanner.getFolderDisplayName(app, uri)
    _uiState.update { state ->
      state.copy(
        folderState = state.folderState.copy(
          folderUriString = uriString,
          folderDisplayName = folderName,
          isScanning = true,
          errorMessage = null,
        ),
      )
    }
    performFolderScan(uri, folderName)
  }

  private suspend fun performFolderScan(treeUri: Uri, folderName: String) {
    val app = getApplication<Application>()
    val installedModels = withContext(Dispatchers.IO) { inspectAllModels().values }
    val scanResult = withContext(Dispatchers.IO) {
      ModelsFolderScanner.scanFolder(
        context = app,
        treeUri = treeUri,
        installedModels = installedModels,
        catalog = modelCatalog,
      )
    }
    scanResult
      .onSuccess { files ->
        _uiState.update { state ->
          state.copy(
            folderState = state.folderState.copy(
              folderUriString = treeUri.toString(),
              folderDisplayName = folderName,
              isScanning = false,
              files = files,
              errorMessage = null,
            ),
          )
        }
      }
      .onFailure { err ->
        val msg = err.message?.takeIf { it.isNotBlank() } ?: app.getString(R.string.folder_access_lost)
        _uiState.update { state ->
          state.copy(
            folderState = state.folderState.copy(
              folderUriString = treeUri.toString(),
              folderDisplayName = folderName,
              isScanning = false,
              files = emptyList(),
              errorMessage = msg,
            ),
          )
        }
      }
  }

  fun importModel(uri: Uri) {
    importFromUri(uri = uri, knownDisplayName = null, knownSizeBytes = -1L)
  }

  fun importFolderModel(entry: FolderModelEntry) {
    importFromUri(
      uri = Uri.parse(entry.uriString),
      knownDisplayName = entry.displayName,
      knownSizeBytes = entry.sizeBytes,
    )
  }

  fun cancelTransfer() {
    val activeJob = transferJob ?: return
    transferJob = null
    activeJob.cancel()
    val spec = _uiState.value.modelSpec
    val manager = activeModelManager(spec.id)
    val allLocal = inspectAllModels()
    val msg = getApplication<Application>().getString(R.string.msg_import_cancelled)
    _uiState.update { state ->
      state.copy(
        localModelsById = allLocal,
        localModel = allLocal[state.modelSpec.id] ?: manager.inspectLocalModel(),
        availableStorageBytes = manager.getAvailableStorageBytes(),
        transferState = ModelTransferState.Idle,
        folderState = state.folderState.copy(activeImportUriString = null),
        transientMessage = msg,
      )
    }
  }

  private fun importFromUri(
    uri: Uri,
    knownDisplayName: String?,
    knownSizeBytes: Long,
  ) {
    if (transferJob?.isActive == true) {
      _uiState.update { it.copy(transientMessage = "Дождитесь завершения текущей операции с файлом.") }
      return
    }
    val spec = _uiState.value.modelSpec
    val manager = activeModelManager(spec.id)

    _uiState.update { state ->
      state.copy(
        folderState = state.folderState.copy(activeImportUriString = uri.toString()),
      )
    }

    transferJob = viewModelScope.launch {
      try {
        if (_uiState.value.isEngineLoaded || _uiState.value.isGenerating) {
          stopGenerationAndWait()
          llmEngine.close()
          _uiState.update {
            it.copy(
              engineState = EngineState.Unloaded,
              loadedModelId = null,
              metrics = it.metrics.copy(actualBackend = null, engineLoadMs = null),
            )
          }
        }

        manager.importModelFromUri(
          uri = uri,
          catalogSpecs = modelCatalog,
          knownDisplayName = knownDisplayName,
          knownSizeBytes = knownSizeBytes,
        ).collect { event ->
          when (event) {
            is TransferEvent.StateChanged -> {
              _uiState.update { state ->
                val err = (event.state as? ModelTransferState.Error)?.message ?: state.lastErrorText
                state.copy(
                  transferState = event.state,
                  availableStorageBytes = manager.getAvailableStorageBytes(),
                  lastErrorText = if (event.state is ModelTransferState.Importing) null else err,
                )
              }
            }
            is TransferEvent.Completed -> {
              val allLocal = inspectAllModels()
              val activeSpec = _uiState.value.modelSpec
              val updatedActiveLocal = allLocal[activeSpec.id] ?: event.info
              val allowed = BackendPolicy.allowedBackends(activeSpec, updatedActiveLocal)
              val restrictionNote = BackendPolicy.restrictionReason(activeSpec, updatedActiveLocal)
              val currentBackend = _uiState.value.selectedBackend
              val switchedFromGpu = currentBackend == ComputeBackend.GPU && ComputeBackend.GPU !in allowed
              val resolvedBackend = if (currentBackend in allowed) currentBackend else ComputeBackend.CPU
              if (switchedFromGpu) {
                modePrefs.edit().putString(KEY_SELECTED_BACKEND, ComputeBackend.CPU.name).apply()
              }
              val message = when {
                event.matchedSpecId != null ->
                  "Проверена и импортирована: ${event.info.fileName}"
                switchedFromGpu ->
                  BackendPolicy.switchedFromGpuMessage(activeSpec, updatedActiveLocal)
                else ->
                  "Модель не из каталога (${event.info.fileName}): доступен только CPU."
              }
              _uiState.update { state ->
                state.copy(
                  localModelsById = allLocal,
                  localModel = updatedActiveLocal,
                  missingModelNoticeSpec = if (updatedActiveLocal.absolutePath.isNullOrBlank()) state.missingModelNoticeSpec else null,
                  selectedBackend = resolvedBackend,
                  allowedBackends = allowed,
                  backendRestrictionNote = restrictionNote,
                  transferState = ModelTransferState.Idle,
                  availableStorageBytes = manager.getAvailableStorageBytes(),
                  folderState = state.folderState.copy(activeImportUriString = null),
                  lastErrorText = null,
                  transientMessage = message,
                )
              }
              val savedFolder = _uiState.value.folderState.folderUriString
              if (!savedFolder.isNullOrBlank()) {
                restoreSavedModelsFolder(savedFolder)
              }
            }
          }
        }
      } catch (ce: CancellationException) {
        _uiState.update { state ->
          state.copy(
            transferState = ModelTransferState.Idle,
            folderState = state.folderState.copy(activeImportUriString = null),
          )
        }
        throw ce
      } finally {
        transferJob = null
        _uiState.update { state ->
          state.copy(folderState = state.folderState.copy(activeImportUriString = null))
        }
      }
    }
  }

  fun deleteModelFile() {
    val spec = _uiState.value.modelSpec
    val manager = activeModelManager(spec.id)
    viewModelScope.launch {
      transferJob?.cancel()
      transferJob?.join()
      stopGenerationAndWait()
      if (_uiState.value.loadedModelId == spec.id || llmEngine.isInitialized) {
        llmEngine.close()
      }
      manager.deleteActiveModel()
      manager.deletePartialFile()
      val allLocal = inspectAllModels()
      val updatedLocal = allLocal[spec.id] ?: manager.inspectLocalModel()
      val allowed = BackendPolicy.allowedBackends(spec, updatedLocal)
      val restrictionNote = BackendPolicy.restrictionReason(spec, updatedLocal)
      _uiState.update { state ->
        state.copy(
          localModelsById = allLocal,
          localModel = updatedLocal,
          allowedBackends = allowed,
          backendRestrictionNote = restrictionNote,
          availableStorageBytes = manager.getAvailableStorageBytes(),
          transferState = ModelTransferState.Idle,
          engineState = EngineState.Unloaded,
          loadedModelId = null,
          metrics = BenchmarkMetrics(),
          responseText = "",
          lastErrorText = null,
          transientMessage = "Файл модели удалён",
        )
      }
      val savedFolder = _uiState.value.folderState.folderUriString
      if (!savedFolder.isNullOrBlank()) {
        restoreSavedModelsFolder(savedFolder)
      }
    }
  }

  fun deletePartialFile() {
    transferJob?.cancel()
    val spec = _uiState.value.modelSpec
    val manager = activeModelManager(spec.id)
    manager.deletePartialFile()
    val allLocal = inspectAllModels()
    _uiState.update { state ->
      state.copy(
        localModelsById = allLocal,
        localModel = allLocal[state.modelSpec.id] ?: manager.inspectLocalModel(),
        availableStorageBytes = manager.getAvailableStorageBytes(),
        transferState = ModelTransferState.Idle,
        transientMessage = "Временный файл удалён",
      )
    }
  }

  fun selectBackend(backend: ComputeBackend) {
    val allowed = BackendPolicy.allowedBackends(_uiState.value.modelSpec, _uiState.value.localModel)
    if (backend !in allowed) {
      val reason = BackendPolicy.restrictionReason(_uiState.value.modelSpec, _uiState.value.localModel)
        ?: "Выбранный бэкенд недоступен для этой модели."
      _uiState.update { it.copy(transientMessage = reason) }
      return
    }
    if (_uiState.value.selectedBackend == backend && _uiState.value.engineState !is EngineState.Error) {
      return
    }
    if (_uiState.value.isGenerating) {
      _uiState.update { it.copy(transientMessage = "Сначала остановите генерацию.") }
      return
    }
    modePrefs.edit().putString(KEY_SELECTED_BACKEND, backend.name).apply()
    viewModelScope.launch {
      if (llmEngine.isInitialized && llmEngine.activeBackend != backend) {
        llmEngine.close()
      }
      _uiState.update { state ->
        state.copy(
          selectedBackend = backend,
          engineState = EngineState.Unloaded,
          loadedModelId = null,
          metrics = state.metrics.copy(
            engineLoadMs = null,
            actualBackend = null,
          ),
          lastErrorText = null,
        )
      }
    }
  }

  fun loadEngine(
    targetBackend: ComputeBackend = _uiState.value.selectedBackend,
    targetSpec: ModelSpec = _uiState.value.modelSpec,
  ) {
    if (engineLoadJob?.isActive == true) return
    val localInfo = _uiState.value.localModelsById[targetSpec.id]
      ?: activeModelManager(targetSpec.id).inspectLocalModel()
    val modelPath = localInfo.absolutePath
    if (modelPath.isNullOrBlank()) {
      _uiState.update {
        it.copy(transientMessage = "Сначала скачайте или импортируйте файл .litertlm для ${targetSpec.displayName}.")
      }
      return
    }
    if (_uiState.value.isTransferring) {
      _uiState.update {
        it.copy(transientMessage = "Дождитесь завершения операции с файлом модели.")
      }
      return
    }

    val allowed = BackendPolicy.allowedBackends(targetSpec, localInfo)
    val effectiveBackend = if (targetBackend in allowed) {
      targetBackend
    } else {
      modePrefs.edit().putString(KEY_SELECTED_BACKEND, ComputeBackend.CPU.name).apply()
      val msg = BackendPolicy.switchedFromGpuMessage(targetSpec, localInfo)
      _uiState.update { state ->
        state.copy(
          selectedBackend = ComputeBackend.CPU,
          allowedBackends = allowed,
          backendRestrictionNote = BackendPolicy.restrictionReason(targetSpec, localInfo),
          transientMessage = msg,
        )
      }
      ComputeBackend.CPU
    }

    engineLoadJob = viewModelScope.launch {
      stopGenerationAndWait()
      _uiState.update {
        it.copy(
          selectedBackend = effectiveBackend,
          engineState = EngineState.Loading(effectiveBackend),
          loadedModelId = null,
          lastErrorText = null,
        )
      }

      try {
        val loadDurationMs = llmEngine.load(
          modelPath = modelPath,
          backend = effectiveBackend,
          enableVision = VisionCapabilityHelper.supportsVision(targetSpec),
          maxNumTokens = _uiState.value.generationParams.contextWindowOverride,
        )
        val actualBackendLabel = llmEngine.activeBackend?.label ?: effectiveBackend.label
        _uiState.update { state ->
          state.copy(
            engineState = EngineState.Ready(effectiveBackend, loadDurationMs),
            loadedModelId = targetSpec.id,
            metrics = state.metrics.copy(
              engineLoadMs = loadDurationMs,
              actualBackend = actualBackendLabel,
            ),
            lastErrorText = null,
          )
        }
      } catch (ce: CancellationException) {
        _uiState.update { it.copy(engineState = EngineState.Unloaded, loadedModelId = null) }
        throw ce
      } catch (e: EngineLoadException) {
        // Explicit error reporting: NEVER switch GPU -> CPU silently.
        _uiState.update { state ->
          state.copy(
            engineState = EngineState.Error(
              backend = e.backend,
              message = e.message,
              offerCpuSwitch = e.backend == ComputeBackend.GPU,
            ),
            loadedModelId = null,
            metrics = state.metrics.copy(
              engineLoadMs = null,
              actualBackend = null,
            ),
            lastErrorText = e.message,
          )
        }
      } catch (t: Throwable) {
        val msg = t.message?.takeIf { it.isNotBlank() } ?: t::class.java.simpleName
        _uiState.update { state ->
          state.copy(
            engineState = EngineState.Error(
              backend = effectiveBackend,
              message = "Ошибка загрузки ${effectiveBackend.label}: $msg",
              offerCpuSwitch = effectiveBackend == ComputeBackend.GPU,
            ),
            loadedModelId = null,
            metrics = state.metrics.copy(
              engineLoadMs = null,
              actualBackend = null,
            ),
            lastErrorText = msg,
          )
        }
      }
    }
  }

  fun switchToCpuAndLoad() {
    loadEngine(ComputeBackend.CPU)
  }

  fun unloadEngine() {
    viewModelScope.launch {
      engineLoadJob?.cancel()
      stopGenerationAndWait()
      llmEngine.close()
      _uiState.update { state ->
        state.copy(
          engineState = EngineState.Unloaded,
          loadedModelId = null,
          metrics = state.metrics.copy(
            engineLoadMs = null,
            actualBackend = null,
          ),
        )
      }
    }
  }

  fun updatePrompt(text: String) {
    _uiState.update { state -> withCtxUsage(state.copy(promptText = text)) }
  }

  fun toggleInjectRagContext() {
    _uiState.update { state -> withCtxUsage(state.copy(injectRagContext = !state.injectRagContext)) }
  }

  fun updateSystemPrompt(prompt: String) {
    modePrefs.edit().putString(KEY_SYSTEM_PROMPT, prompt).apply()
    _uiState.update { state -> withCtxUsage(state.copy(systemPrompt = prompt)) }
  }

  fun clearSystemPrompt() {
    modePrefs.edit().remove(KEY_SYSTEM_PROMPT).apply()
    _uiState.update { state -> withCtxUsage(state.copy(systemPrompt = "")) }
  }

  // ---- Stage R5.1: AGENTS.md, README indexing, Auto context compression ----

  fun toggleAgentsMdEnabled() {
    val nextEnabled = !_uiState.value.agentsMdEnabled
    modePrefs.edit().putBoolean(KEY_AGENTS_ENABLED, nextEnabled).apply()
    val folderUri = _uiState.value.agentsMdFolderUri
    if (!nextEnabled) {
      _uiState.update { state ->
        withCtxUsage(
          state.copy(
            agentsMdEnabled = false,
            agentsMdStatusMessage = if (folderUri.isNullOrBlank()) null else "AGENTS.md выключен.",
          )
        )
      }
      return
    }
    if (folderUri.isNullOrBlank()) {
      _uiState.update { state ->
        withCtxUsage(
          state.copy(
            agentsMdEnabled = true,
            agentsMdContent = "",
            agentsMdTruncated = false,
            agentsMdStatusMessage = "Выберите папку с файлом AGENTS.md.",
          )
        )
      }
    } else {
      _uiState.update { state -> withCtxUsage(state.copy(agentsMdEnabled = true)) }
      viewModelScope.launch {
        reloadAgentsMdInternal(folderUri, notifyOnIssue = true)
      }
    }
  }

  fun onAgentsFolderSelected(treeUri: Uri) {
    val context = getApplication<Application>().applicationContext
    val uriString = treeUri.toString()
    runCatching {
      context.contentResolver.takePersistableUriPermission(
        treeUri,
        Intent.FLAG_GRANT_READ_URI_PERMISSION,
      )
    }
    modePrefs.edit()
      .putString(KEY_AGENTS_FOLDER_URI, uriString)
      .putBoolean(KEY_AGENTS_ENABLED, true)
      .apply()
    val folderName = runCatching {
      ModelsFolderScanner.getFolderDisplayName(context, treeUri)
    }.getOrDefault("Выбранная папка")
    _uiState.update { state ->
      withCtxUsage(
        state.copy(
          agentsMdEnabled = true,
          agentsMdFolderUri = uriString,
          agentsMdFolderName = folderName,
        )
      )
    }
    viewModelScope.launch {
      reloadAgentsMdInternal(uriString, notifyOnIssue = true)
    }
  }

  fun clearAgentsFolder() {
    modePrefs.edit()
      .remove(KEY_AGENTS_FOLDER_URI)
      .putBoolean(KEY_AGENTS_ENABLED, false)
      .apply()
    _uiState.update { state ->
      withCtxUsage(
        state.copy(
          agentsMdEnabled = false,
          agentsMdFolderUri = null,
          agentsMdFolderName = null,
          agentsMdContent = "",
          agentsMdTruncated = false,
          agentsMdStatusMessage = null,
        )
      )
    }
  }

  private suspend fun reloadAgentsMdInternal(uriString: String, notifyOnIssue: Boolean) {
    val context = getApplication<Application>().applicationContext
    val parsedUri = runCatching { Uri.parse(uriString) }.getOrNull()
    val result = if (parsedUri == null) {
      AgentsMdLoadResult.AccessError("Недействительный адрес папки AGENTS.md. Выберите папку заново.")
    } else {
      withContext(Dispatchers.IO) {
        AgentsMdLoader.loadFromTreeUri(context, parsedUri)
      }
    }
    val statusMsg = AgentsMdLoader.buildStatusMessage(result)
    _uiState.update { state ->
      val updated = when (result) {
        is AgentsMdLoadResult.Loaded -> state.copy(
          agentsMdFolderName = result.folderName,
          agentsMdContent = result.content,
          agentsMdTruncated = result.truncated,
          agentsMdStatusMessage = statusMsg,
          transientMessage = if (result.truncated || notifyOnIssue) statusMsg else state.transientMessage,
        )
        is AgentsMdLoadResult.MissingFile -> state.copy(
          agentsMdFolderName = result.folderName,
          agentsMdContent = "",
          agentsMdTruncated = false,
          agentsMdStatusMessage = statusMsg,
          transientMessage = if (notifyOnIssue) statusMsg else state.transientMessage,
        )
        is AgentsMdLoadResult.AccessError -> state.copy(
          agentsMdContent = "",
          agentsMdTruncated = false,
          agentsMdStatusMessage = statusMsg,
          transientMessage = if (notifyOnIssue) statusMsg else state.transientMessage,
        )
        AgentsMdLoadResult.NotConfigured -> state.copy(
          agentsMdContent = "",
          agentsMdTruncated = false,
          agentsMdStatusMessage = null,
        )
      }
      withCtxUsage(updated)
    }
  }

  internal fun setAgentsMdForTest(
    enabled: Boolean,
    content: String,
    folderName: String? = "test_folder",
    truncated: Boolean = false,
    statusMessage: String? = null,
  ) {
    modePrefs.edit().putBoolean(KEY_AGENTS_ENABLED, enabled).apply()
    _uiState.update { state ->
      withCtxUsage(
        state.copy(
          agentsMdEnabled = enabled,
          agentsMdFolderName = folderName,
          agentsMdContent = content,
          agentsMdTruncated = truncated,
          agentsMdStatusMessage = statusMessage,
        )
      )
    }
  }

  fun toggleReadmeIndexing() {
    val nextEnabled = !_uiState.value.readmeIndexingEnabled
    modePrefs.edit().putBoolean(KEY_README_INDEXING_ENABLED, nextEnabled).apply()
    _uiState.update { state ->
      state.copy(
        readmeIndexingEnabled = nextEnabled,
        transientMessage = if (nextEnabled) {
          "Индексация README включена."
        } else {
          "README убран из поиска. Остальная память не затронута."
        },
      )
    }
    if (nextEnabled) {
      viewModelScope.launch(Dispatchers.IO) {
        runCatching { memoryDb.ensureReadmeUpToDate() }
      }
    }
  }

  fun toggleAutoCompress() {
    val nextEnabled = !_uiState.value.autoCompressEnabled
    modePrefs.edit().putBoolean(KEY_AUTO_COMPRESS_75, nextEnabled).apply()
    if (!nextEnabled) {
      activeCompressedSummary = ""
      activeCompressedMessageCount = 0
    }
    _uiState.update { state ->
      state.copy(
        autoCompressEnabled = nextEnabled,
        lastContextCompressed = if (nextEnabled) state.lastContextCompressed else false,
        transientMessage = if (nextEnabled) {
          "Автосжатие контекста при 75% включено."
        } else {
          "Автосжатие выключено: старые сообщения обрезаются по лимиту."
        },
      )
    }
  }

  internal fun getActiveCompressedSummaryForTest(): String = activeCompressedSummary

  fun refreshChatThreads() {
    viewModelScope.launch {
      val threads = withContext(chatDbDispatcher) {
        chatHistoryDb.listChats()
      }
      _uiState.update { it.copy(chatThreads = threads) }
    }
  }

  fun startNewChat() {
    viewModelScope.launch {
      stopGenerationAndWait()
      needsHistoryReplay = false
      activeCompressedSummary = ""
      activeCompressedMessageCount = 0
      llmEngine.resetConversation()
      val nextChatId = newChatId()
      val threads = withContext(chatDbDispatcher) { chatHistoryDb.listChats() }
      _uiState.update { state ->
        withCtxUsage(
          state.copy(
            activeChatId = nextChatId,
            sessionHistory = emptyList(),
            chatThreads = threads,
            lastSentPrompt = "",
            responseText = "",
            lastRagChunkCount = 0,
            lastContextCompressed = false,
            lastResponseFromQuickAction = false,
            lastResponseBadge = null,
            lastErrorText = null,
            metrics = state.metrics.copy(
              timeToFirstTokenMs = null,
              totalGenerationMs = null,
              promptCharCount = 0,
              responseCharCount = 0,
              wasStoppedByUser = false,
            ),
          )
        )
      }
    }
  }

  fun clearCurrentChat() {
    viewModelScope.launch {
      stopGenerationAndWait()
      needsHistoryReplay = false
      activeCompressedSummary = ""
      activeCompressedMessageCount = 0
      llmEngine.resetConversation()
      val chatId = _uiState.value.activeChatId
      val threads = withContext(chatDbDispatcher) {
        chatHistoryDb.clearChat(chatId)
        chatHistoryDb.listChats()
      }
      _uiState.update { state ->
        withCtxUsage(
          state.copy(
            sessionHistory = emptyList(),
            chatThreads = threads,
            lastSentPrompt = "",
            responseText = "",
            lastRagChunkCount = 0,
            lastContextCompressed = false,
            lastResponseFromQuickAction = false,
            lastResponseBadge = null,
            lastErrorText = null,
            transientMessage = "Чат очищен (memory.db не затронута).",
            metrics = state.metrics.copy(
              timeToFirstTokenMs = null,
              totalGenerationMs = null,
              promptCharCount = 0,
              responseCharCount = 0,
              wasStoppedByUser = false,
            ),
          )
        )
      }
    }
  }

  fun openChat(chatId: String) {
    viewModelScope.launch {
      stopGenerationAndWait()
      activeCompressedSummary = ""
      activeCompressedMessageCount = 0
      llmEngine.resetConversation()
      val (turns, threads) = withContext(chatDbDispatcher) {
        chatHistoryDb.loadTurns(chatId) to chatHistoryDb.listChats()
      }
      val maxTurnId = turns.maxOfOrNull { it.id } ?: 0L
      if (maxTurnId >= historySeq.get()) {
        historySeq.set(maxTurnId + 1L)
      }
      needsHistoryReplay = turns.isNotEmpty()
      val lastTurn = turns.lastOrNull()
      _uiState.update { state ->
        withCtxUsage(
          state.copy(
            activeChatId = chatId,
            sessionHistory = turns,
            chatThreads = threads,
            lastSentPrompt = lastTurn?.prompt.orEmpty(),
            responseText = lastTurn?.response.orEmpty(),
            lastResponseFromQuickAction = lastTurn?.badge == "БЫСТРОЕ ДЕЙСТВИЕ",
            lastResponseBadge = lastTurn?.badge,
            lastErrorText = lastTurn?.errorText,
            lastRagChunkCount = 0,
            lastContextCompressed = false,
          )
        )
      }
    }
  }

  fun deleteChat(chatId: String) {
    viewModelScope.launch {
      stopGenerationAndWait()
      val deletingActive = _uiState.value.activeChatId == chatId
      if (deletingActive) {
        needsHistoryReplay = false
        activeCompressedSummary = ""
        activeCompressedMessageCount = 0
        llmEngine.resetConversation()
      }
      val threads = withContext(chatDbDispatcher) {
        chatHistoryDb.deleteChat(chatId)
        chatHistoryDb.listChats()
      }
      _uiState.update { state ->
        if (deletingActive) {
          withCtxUsage(
            state.copy(
              activeChatId = newChatId(),
              sessionHistory = emptyList(),
              chatThreads = threads,
              lastSentPrompt = "",
              responseText = "",
              lastRagChunkCount = 0,
              lastContextCompressed = false,
              lastResponseFromQuickAction = false,
              lastResponseBadge = null,
              lastErrorText = null,
              transientMessage = "Чат удалён (memory.db не затронута).",
            )
          )
        } else {
          state.copy(
            chatThreads = threads,
            transientMessage = "Чат удалён (memory.db не затронута).",
          )
        }
      }
    }
  }

  fun deleteAllChats() {
    viewModelScope.launch {
      stopGenerationAndWait()
      needsHistoryReplay = false
      activeCompressedSummary = ""
      activeCompressedMessageCount = 0
      llmEngine.resetConversation()
      withContext(chatDbDispatcher) {
        chatHistoryDb.deleteAllChats()
      }
      _uiState.update { state ->
        withCtxUsage(
          state.copy(
            activeChatId = newChatId(),
            sessionHistory = emptyList(),
            chatThreads = emptyList(),
            lastSentPrompt = "",
            responseText = "",
            lastRagChunkCount = 0,
            lastContextCompressed = false,
            lastResponseFromQuickAction = false,
            lastResponseBadge = null,
            lastErrorText = null,
            transientMessage = "Все чаты удалены (memory.db не затронута).",
          )
        )
      }
    }
  }

  private fun currentModelContextLimit(spec: ModelSpec): Int {
    return _uiState.value.generationParams.contextWindowOverride
      ?: DeviceRamHelper.autoContextSizeForModel(
        totalRamGb = totalRamGb,
        modelFileName = spec.fileName,
        modelSizeBytes = spec.expectedSizeBytes,
      )
  }

  private fun withCtxUsage(state: BenchmarkUiState): BenchmarkUiState {
    val nCtx = currentModelContextLimit(state.modelSpec)
    val effectiveSystem = AgentsMdLoader.composeSystemPrompt(
      baseSystemPrompt = state.systemPrompt,
      agentsMdEnabled = state.agentsMdEnabled,
      agentsMdContent = state.agentsMdContent,
    )
    val usage = ChatContextBudgetHelper.estimateUsage(
      nCtx = nCtx,
      systemPrompt = effectiveSystem,
      turns = state.sessionHistory,
      currentPrompt = state.promptText,
      injectRagContext = state.injectRagContext,
      lastRagChunkCount = state.lastRagChunkCount,
    )
    return state.copy(ctxUsage = usage, ctxIsApproximate = true)
  }

  private fun persistTurnAsync(chatId: String, turn: ChatSessionTurn?) {
    if (turn == null) return
    viewModelScope.launch(chatDbDispatcher) {
      chatHistoryDb.upsertTurn(chatId, turn)
      val threads = chatHistoryDb.listChats()
      _uiState.update { it.copy(chatThreads = threads) }
    }
  }

  private fun newChatId(): String = "chat_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"

  fun dismissMissingModelNotice() {
    _uiState.update { it.copy(missingModelNoticeSpec = null) }
  }

  fun setTtsEnabled(enabled: Boolean) {
    ttsManager.setEnabled(enabled)
  }

  fun requestTtsVoiceMode(mode: TtsVoiceMode) {
    when (mode) {
      TtsVoiceMode.OFFLINE -> {
        _uiState.update { it.copy(showOnlineTtsConsentDialog = false) }
        ttsManager.setVoiceMode(TtsVoiceMode.OFFLINE)
      }
      TtsVoiceMode.ONLINE -> {
        if (ttsManager.state.value.onlineConsentAccepted) {
          ttsManager.setVoiceMode(TtsVoiceMode.ONLINE)
        } else {
          // Require explicit user confirmation on first switch to Online mode.
          _uiState.update { it.copy(showOnlineTtsConsentDialog = true) }
        }
      }
    }
  }

  fun confirmEnableOnlineTts() {
    ttsManager.setOnlineConsentAccepted(true)
    ttsManager.setVoiceMode(TtsVoiceMode.ONLINE)
    _uiState.update { it.copy(showOnlineTtsConsentDialog = false) }
  }

  fun cancelEnableOnlineTts() {
    _uiState.update { it.copy(showOnlineTtsConsentDialog = false) }
  }

  fun setTtsSpeechRate(rate: Float) {
    ttsManager.setSpeechRate(rate)
  }

  fun setTtsPitch(pitch: Float) {
    ttsManager.setPitch(pitch)
  }

  fun testTtsVoice() {
    val phrase = getApplication<Application>().getString(R.string.tts_test_phrase)
    val started = ttsManager.speakTestPhrase(phrase)
    if (!started) {
      val fallbackMsg = ttsManager.state.value.statusMessage
        ?: getApplication<Application>().getString(R.string.tts_status_ru_missing)
      _uiState.update { it.copy(transientMessage = fallbackMsg) }
    }
  }

  fun openTtsSettings() {
    val app = getApplication<Application>()
    StreamingTtsManager.openTtsSettings(app).onFailure { err ->
      val detail = err.message?.takeIf { it.isNotBlank() } ?: err::class.java.simpleName
      _uiState.update {
        it.copy(transientMessage = app.getString(R.string.tts_error_open_settings, detail))
      }
    }
  }

  fun refreshTtsIfUnavailable() {
    if (!ttsManager.state.value.isRussianReady) {
      ttsManager.refreshVoiceSelection()
    }
  }

  fun selectSttEngine(engine: SttEngine) {
    sttPrefs.edit().putString(KEY_STT_ENGINE, engine.name).apply()
    val current = _uiState.value.sttState
    val reason = if (engine == SttEngine.VOSK_OFFLINE) {
      SttPolicy.resolveVoskAvailabilityReason(
        modelInstalled = current.voskModelInstalled,
        capabilities = current.voskCapabilities,
      )
    } else {
      null
    }
    _uiState.update { state ->
      state.copy(
        sttState = state.sttState.copy(
          selectedEngine = engine,
          errorMessage = reason,
          statusMessage = if (engine == SttEngine.VOSK_OFFLINE && reason == null) {
            "Vosk RU готов к офлайн-работе"
          } else {
            null
          },
        ),
        transientMessage = reason,
      )
    }
  }

  fun setAutoSendVoice(enabled: Boolean) {
    sttPrefs.edit().putBoolean(KEY_AUTO_SEND_VOICE, enabled).apply()
    _uiState.update { state ->
      state.copy(sttState = state.sttState.copy(autoSendVoice = enabled))
    }
  }

  fun downloadVoskModel() {
    if (voskDownloadJob?.isActive == true) return
    val app = getApplication<Application>()
    voskDownloadJob = viewModelScope.launch {
      val result = VoskModelManager.downloadAndInstall(app) { progress ->
        _uiState.update { state ->
          state.copy(sttState = state.sttState.copy(voskDownloadState = progress))
        }
      }
      result.fold(
        onSuccess = { sha256 ->
          sttPrefs.edit().putString(KEY_VOSK_SHA256, sha256).apply()
          val dir = VoskModelManager.getInstallDir(app)
          val installed = VoskModelManager.isModelInstalled(dir)
          val caps = VoskSttEngine.getCapabilities()
          val loaded = if (installed && caps.jniLoaded && caps.voskLinked) {
            withContext(Dispatchers.IO) {
              VoskSttEngine.loadModel(dir.absolutePath, 16000f)
            }
          } else {
            false
          }
          val updatedCaps = VoskSttEngine.getCapabilities()
          val message = if (loaded) {
            "Vosk RU установлен и готов к офлайн-работе"
          } else {
            "Vosk RU установлен (SHA-256 подтверждён)"
          }
          _uiState.update { state ->
            state.copy(
              sttState = state.sttState.copy(
                voskModelInstalled = installed,
                voskModelInstallPath = dir.absolutePath,
                voskVerifiedSha256 = sha256,
                voskCapabilities = updatedCaps,
                errorMessage = if (state.sttState.selectedEngine == SttEngine.VOSK_OFFLINE) {
                  SttPolicy.resolveVoskAvailabilityReason(installed, updatedCaps)
                } else {
                  null
                },
                statusMessage = message,
              ),
              transientMessage = message,
            )
          }
        },
        onFailure = { err ->
          val statusText = if (err is CancellationException) {
            "Загрузка отменена"
          } else {
            "Ошибка: ${err.message}"
          }
          _uiState.update { state ->
            state.copy(
              sttState = state.sttState.copy(
                voskDownloadState = DownloadProgressState(
                  modelId = VoskModelManager.VOSK_MODEL_ID,
                  bytesRead = 0L,
                  totalBytes = 0L,
                  statusText = statusText,
                  isRunning = false,
                  isError = err !is CancellationException,
                ),
                errorMessage = if (err is CancellationException) null else statusText,
              ),
              transientMessage = statusText,
            )
          }
        },
      )
    }
  }

  fun cancelVoskDownload() {
    voskDownloadJob?.cancel()
    voskDownloadJob = null
    _uiState.update { state ->
      state.copy(
        sttState = state.sttState.copy(
          voskDownloadState = DownloadProgressState(
            modelId = VoskModelManager.VOSK_MODEL_ID,
            bytesRead = 0L,
            totalBytes = 0L,
            statusText = "Загрузка отменена",
            isRunning = false,
          ),
        ),
      )
    }
  }

  fun deleteVoskModel() {
    cancelVoskDownload()
    val app = getApplication<Application>()
    viewModelScope.launch {
      withContext(Dispatchers.IO) {
        VoskSttEngine.unload()
        VoskModelManager.deleteInstalledModel(app)
      }
      sttPrefs.edit().remove(KEY_VOSK_SHA256).apply()
      val updatedCaps = VoskSttEngine.getCapabilities()
      val msg = "Модель Vosk удалена. Автопереключение на Android STT отключено."
      _uiState.update { state ->
        state.copy(
          sttState = state.sttState.copy(
            voskModelInstalled = false,
            voskDownloadState = null,
            voskVerifiedSha256 = null,
            voskCapabilities = updatedCaps,
            errorMessage = if (state.sttState.selectedEngine == SttEngine.VOSK_OFFLINE) {
              SttPolicy.resolveVoskAvailabilityReason(false, updatedCaps)
            } else {
              null
            },
            statusMessage = msg,
          ),
          transientMessage = msg,
        )
      }
    }
  }

  suspend fun ensureVoskReadyForVoiceInput(): Boolean = withContext(Dispatchers.IO) {
    val app = getApplication<Application>()
    val dir = VoskModelManager.getInstallDir(app)
    val installed = VoskModelManager.isModelInstalled(dir)
    val currentCaps = VoskSttEngine.getCapabilities()
    val refreshedCaps = if (installed && currentCaps.jniLoaded && currentCaps.voskLinked) {
      if (currentCaps.modelLoaded && currentCaps.loadedModelPath == dir.absolutePath) {
        currentCaps
      } else {
        VoskSttEngine.loadModel(dir.absolutePath, 16000f)
        VoskSttEngine.getCapabilities()
      }
    } else {
      currentCaps
    }
    val reason = SttPolicy.resolveVoskAvailabilityReason(installed, refreshedCaps)
    _uiState.update { state ->
      state.copy(
        sttState = state.sttState.copy(
          voskModelInstalled = installed,
          voskModelInstallPath = dir.absolutePath,
          voskCapabilities = refreshedCaps,
          errorMessage = reason,
        ),
        transientMessage = reason,
      )
    }
    reason == null
  }

  fun setListening(listening: Boolean, rmsDb: Float = 0f) {
    _uiState.update { state ->
      state.copy(
        sttState = state.sttState.copy(
          isListening = listening,
          voiceRmsDb = if (listening) rmsDb else 0f,
          errorMessage = if (listening) null else state.sttState.errorMessage,
        ),
      )
    }
  }

  fun updateVoiceRms(rmsDb: Float) {
    _uiState.update { state ->
      state.copy(sttState = state.sttState.copy(voiceRmsDb = rmsDb))
    }
  }

  fun appendRecognizedPromptText(recognized: String) {
    _uiState.update { state ->
      state.copy(promptText = SttPolicy.appendRecognizedText(state.promptText, recognized))
    }
  }

  /**
   * Starts a fresh voice capture session:
   * clears the prompt field and stops TTS so the microphone never hears the app's voice output.
   */
  fun beginVoiceSession(): Long {
    ttsManager.cancelQueue()
    _uiState.update { state ->
      state.copy(
        promptText = "",
        lastResponseFromQuickAction = false,
      )
    }
    return voiceSession.beginSession()
  }

  fun isVoiceSessionActive(sessionId: Long): Boolean = voiceSession.isActive(sessionId)

  fun cancelVoiceSession(sessionId: Long? = null) {
    val cancelled = voiceSession.cancelSession(sessionId)
    if (sessionId == null || cancelled) {
      setListening(false)
    }
  }

  /**
   * Completes [sessionId] once.
   * Empty results are ignored; when [SttUiState.autoSendVoice] is enabled,
   * routes through [sendPrompt] so whitelisted quick commands run before the LLM.
   */
  fun completeVoiceSession(sessionId: Long, spoken: String): Boolean {
    if (voiceSession.isActive(sessionId)) {
      setListening(false)
    }
    return voiceSession.completeSession(
      sessionId = sessionId,
      recognizedText = spoken,
      autoSend = _uiState.value.sttState.autoSendVoice,
      onPutText = { clean ->
        _uiState.update { it.copy(promptText = clean) }
      },
      onSend = {
        sendPrompt()
      },
    )
  }

  /**
   * Executes whitelisted quick actions natively without loading or invoking the LLM.
   * Only direct user input (text or voice) may call this — NEVER model output.
   */
  fun tryHandleQuickCommand(rawInput: String): Boolean {
    val command = VoiceCommandInterceptor.parse(rawInput) ?: return false
    val app = getApplication<Application>()

    when (command) {
      InterceptedVoiceCommand.Stop -> {
        stopGeneration()
        _uiState.update { it.copy(transientMessage = "Остановлено") }
      }
      InterceptedVoiceCommand.TellTime -> {
        val reply = QuickActionsHelper.formatCurrentTimeReport()
        showQuickActionReply(reply, speak = true)
      }
      is InterceptedVoiceCommand.SaveNote -> {
        saveQuickNoteToMemory(command.text)
      }
      InterceptedVoiceCommand.SaveLastAssistantReply -> {
        val previousReply = _uiState.value.sessionHistory
          .lastOrNull { turn ->
            !turn.isStreaming &&
              turn.errorText.isNullOrBlank() &&
              turn.badge != "БЫСТРОЕ ДЕЙСТВИЕ" &&
              turn.response.isNotBlank()
          }
          ?.response
          ?.trim()
          .orEmpty()
        if (previousReply.isEmpty()) {
          showQuickActionReply("Нечего записать", speak = true)
        } else {
          saveQuickNoteToMemory(previousReply)
        }
      }
      is InterceptedVoiceCommand.SetFlashlight -> {
        val targetOn = command.enable ?: !_uiState.value.isFlashlightOn
        QuickActionsHelper.toggleFlashlight(app, targetOn)
          .onSuccess { enabled ->
            _uiState.update { it.copy(isFlashlightOn = enabled) }
            showQuickActionReply(
              if (enabled) "Фонарик включён." else "Фонарик выключен.",
              speak = true,
            )
          }
          .onFailure { err ->
            showQuickActionReply(
              "Фонарик недоступен: ${err.message ?: err::class.java.simpleName}",
              speak = false,
            )
          }
      }
      is InterceptedVoiceCommand.SetTimer -> {
        val mins = command.minutes
        if (mins != null) {
          QuickActionsHelper.setTimer(app, mins)
            .onSuccess { msg -> showQuickActionReply(msg, speak = true) }
            .onFailure { err ->
              val msg = err.message ?: "Ошибка таймера"
              showQuickActionReply(msg, speak = false)
            }
        } else {
          showQuickActionReply("Укажите минуты, например: «таймер на 5 минут».", speak = true)
        }
      }
      is InterceptedVoiceCommand.SetAlarm -> {
        QuickActionsHelper.setAlarm(app, command.hour, command.minute)
          .onSuccess { msg -> showQuickActionReply(msg, speak = true) }
          .onFailure { err ->
            val msg = err.message ?: "Ошибка будильника"
            showQuickActionReply(msg, speak = false)
          }
      }
      is InterceptedVoiceCommand.AdjustVolume -> {
        val dir = when (command.action) {
          VolumeAction.UP -> AudioManager.ADJUST_RAISE
          VolumeAction.DOWN -> AudioManager.ADJUST_LOWER
          VolumeAction.MUTE -> AudioManager.ADJUST_TOGGLE_MUTE
        }
        QuickActionsHelper.adjustVolume(app, dir)
          .onSuccess {
            val label = when (command.action) {
              VolumeAction.UP -> "Громкость увеличена."
              VolumeAction.DOWN -> "Громкость уменьшена."
              VolumeAction.MUTE -> "Режим звука переключён."
            }
            showQuickActionReply(label, speak = false)
          }
          .onFailure { err ->
            showQuickActionReply("Ошибка громкости: ${err.message}", speak = false)
          }
      }
    }
    return true
  }

  private fun saveQuickNoteToMemory(noteText: String) {
    val clean = noteText.trim()
    if (clean.isEmpty()) return
    val now = System.currentTimeMillis()
    val entry = MemoryEntry(
      id = "note_${UUID.randomUUID().toString().take(8)}",
      title = clean.take(40),
      content = clean,
      source = "note",
      timestamp = now,
      updatedAt = now,
      status = MemoryEntry.STATUS_VERIFIED,
      confidence = MemoryEntry.DEFAULT_VERIFIED_CONFIDENCE,
      expiresAt = 0L,
    )
    viewModelScope.launch {
      withContext(Dispatchers.IO) {
        memoryDb.upsertEntry(entry)
      }
      showQuickActionReply("Заметка сохранена в memory.db: «$clean»", speak = true)
    }
  }

  /**
   * Executes a validated tool call ONLY after explicit user confirmation from the UI card.
   */
  fun confirmPendingToolCall() {
    val pending = _uiState.value.pendingToolConfirmation ?: return
    _uiState.update { it.copy(pendingToolConfirmation = null) }
    val app = getApplication<Application>()
    when (val tool = pending.tool) {
      is ValidatedDeviceTool.SetFlashlight -> {
        QuickActionsHelper.toggleFlashlight(app, tool.enable)
          .onSuccess { enabled ->
            _uiState.update { it.copy(isFlashlightOn = enabled) }
            showQuickActionReply(
              if (enabled) "Фонарик включён." else "Фонарик выключен.",
              speak = true,
            )
          }
          .onFailure { err ->
            showQuickActionReply(
              "Фонарик недоступен: ${err.message ?: err::class.java.simpleName}",
              speak = false,
            )
          }
      }
      is ValidatedDeviceTool.SetTimer -> {
        val label = tool.label.ifBlank { DeviceToolAllowlist.DEFAULT_LABEL }
        QuickActionsHelper.setTimer(app, tool.minutes, label)
          .onSuccess { msg -> showQuickActionReply(msg, speak = true) }
          .onFailure { err ->
            showQuickActionReply(err.message ?: "Ошибка таймера", speak = false)
          }
      }
      is ValidatedDeviceTool.SetAlarm -> {
        val label = tool.label.ifBlank { DeviceToolAllowlist.DEFAULT_LABEL }
        QuickActionsHelper.setAlarm(app, tool.hour, tool.minute, label)
          .onSuccess { msg -> showQuickActionReply(msg, speak = true) }
          .onFailure { err ->
            showQuickActionReply(err.message ?: "Ошибка будильника", speak = false)
          }
      }
      is ValidatedDeviceTool.AdjustVolume -> {
        val dir = when (tool.action) {
          VolumeAction.UP -> AudioManager.ADJUST_RAISE
          VolumeAction.DOWN -> AudioManager.ADJUST_LOWER
          VolumeAction.MUTE -> AudioManager.ADJUST_TOGGLE_MUTE
        }
        QuickActionsHelper.adjustVolume(app, dir)
          .onSuccess {
            val label = when (tool.action) {
              VolumeAction.UP -> "Громкость увеличена."
              VolumeAction.DOWN -> "Громкость уменьшена."
              VolumeAction.MUTE -> "Режим звука переключён."
            }
            showQuickActionReply(label, speak = false)
          }
          .onFailure { err ->
            showQuickActionReply("Ошибка громкости: ${err.message}", speak = false)
          }
      }
      is ValidatedDeviceTool.SaveNote -> {
        saveQuickNoteToMemory(tool.text)
      }
    }
  }

  fun dismissPendingToolCall() {
    val pending = _uiState.value.pendingToolConfirmation ?: return
    _uiState.update {
      it.copy(
        pendingToolConfirmation = null,
        transientMessage = "Отменено: ${pending.tool.displayTitle}",
      )
    }
  }

  private fun showQuickActionReply(reply: String, speak: Boolean) {
    val quickTurnId = pendingQuickTurnId
    val chatId = _uiState.value.activeChatId
    pendingQuickTurnId = null
    var savedQuickTurn: ChatSessionTurn? = null
    _uiState.update { state ->
      val nextHistory = if (quickTurnId != null) {
        SessionChatHistory.finishTurn(
          history = state.sessionHistory,
          id = quickTurnId,
          response = reply,
          wasStopped = false,
          badge = "БЫСТРОЕ ДЕЙСТВИЕ",
        )
      } else {
        state.sessionHistory
      }
      if (quickTurnId != null) {
        savedQuickTurn = nextHistory.lastOrNull { it.id == quickTurnId }
      }
      withCtxUsage(
        state.copy(
          responseText = reply,
          lastResponseFromQuickAction = true,
          transientMessage = reply,
          sessionHistory = nextHistory,
        )
      )
    }
    persistTurnAsync(chatId, savedQuickTurn)
    if (speak) {
      val ttsSnapshot = ttsManager.state.value
      if (ttsSnapshot.enabled && ttsSnapshot.isRussianReady) {
        ttsManager.speakTestPhrase(reply)
      } else if (ttsSnapshot.enabled && ttsSnapshot.hasError) {
        val warn = ttsSnapshot.lastErrorMessage
          ?: ttsSnapshot.statusMessage
          ?: getApplication<Application>().getString(R.string.tts_status_ru_missing)
        _uiState.update { it.copy(transientMessage = warn) }
      }
    }
  }

  fun clearOutput() {
    if (_uiState.value.isGenerating) return
    _uiState.update { state ->
      state.copy(
        lastSentPrompt = "",
        responseText = "",
        lastRagChunkCount = 0,
        lastResponseFromQuickAction = false,
        metrics = state.metrics.copy(
          timeToFirstTokenMs = null,
          totalGenerationMs = null,
          promptCharCount = 0,
          responseCharCount = 0,
          wasStoppedByUser = false,
        ),
      )
    }
  }

  fun sendPrompt() {
    val userPrompt = _uiState.value.promptText.trim()
    val pendingAttachment = if (_uiState.value.chatTarget == ChatTarget.PHONE) {
      _uiState.value.pendingAttachment
    } else {
      null
    }
    if (userPrompt.isEmpty() && pendingAttachment == null) {
      _uiState.update { it.copy(transientMessage = "Введите текст запроса.") }
      return
    }
    // Zero-Trust instant whitelist commands bypass both phone LLM and PC Agent (text-only).
    if (pendingAttachment == null) {
      val parsedQuick = VoiceCommandInterceptor.parse(userPrompt)
      if (parsedQuick != null && parsedQuick !is InterceptedVoiceCommand.Stop) {
        val qId = historySeq.incrementAndGet()
        pendingQuickTurnId = qId
        _uiState.update { state ->
          state.copy(
            sessionHistory = SessionChatHistory.appendTurn(
              history = state.sessionHistory,
              id = qId,
              prompt = userPrompt,
              source = ChatMessageSource.PHONE,
              badge = "БЫСТРОЕ ДЕЙСТВИЕ",
              isStreaming = true,
              timestampMs = System.currentTimeMillis(),
            ),
          )
        }
      }
      if (tryHandleQuickCommand(userPrompt)) {
        _uiState.update { state ->
          state.copy(
            promptText = "",
            lastSentPrompt = userPrompt,
          )
        }
        return
      }
    }
    pendingQuickTurnId = null
    if (_uiState.value.isGenerating) {
      return
    }
    if (_uiState.value.chatTarget == ChatTarget.PC) {
      sendPromptToPc(userPrompt)
      return
    }
    if (!llmEngine.isInitialized) {
      _uiState.update { it.copy(transientMessage = "Движок не загружен. Нажмите «Загрузить движок».") }
      return
    }
    val activeMode = _uiState.value.activeMode
    val activeSpec = _uiState.value.modelSpec
    val generationConfig = _uiState.value.generationParams.applyTo(activeMode.generationConfig)
    val activeBackend = llmEngine.activeBackend ?: _uiState.value.selectedBackend
    val loadDuration = (_uiState.value.engineState as? EngineState.Ready)?.loadDurationMs
      ?: _uiState.value.metrics.engineLoadMs
    val useRag = _uiState.value.injectRagContext
    val includeReadme = _uiState.value.readmeIndexingEnabled
    val autoCompress = _uiState.value.autoCompressEnabled
    val turnId = historySeq.incrementAndGet()
    val turnNowMs = System.currentTimeMillis()
    val chatId = _uiState.value.activeChatId
    val historyBeforeTurn = _uiState.value.sessionHistory
    val historySnapshotForReplay = if (needsHistoryReplay) historyBeforeTurn else emptyList()
    val shouldReplayHistory = needsHistoryReplay && historySnapshotForReplay.isNotEmpty()
    val prevCompressedSummary = activeCompressedSummary
    val prevCompressedCount = activeCompressedMessageCount
    val prevLastContextCompressed = _uiState.value.lastContextCompressed
    needsHistoryReplay = false

    // Attachments are NEVER copied into memory.db, chat_history.db, or disk — only display labels are shown.
    val historyDisplayPrompt = when (pendingAttachment) {
      is PendingAttachment.TextFile -> pendingAttachment.formatForHistoryDisplay(userPrompt)
      is PendingAttachment.Photo -> pendingAttachment.formatForHistoryDisplay(userPrompt)
      null -> userPrompt
    }
    val effectiveUserPromptForModel = when (pendingAttachment) {
      is PendingAttachment.TextFile -> pendingAttachment.formatForModelPrompt(userPrompt)
      is PendingAttachment.Photo -> userPrompt.ifBlank { "Опиши это изображение." }
      null -> userPrompt
    }
    val attachedImageBytes = (pendingAttachment as? PendingAttachment.Photo)?.jpegBytes

    val appendedTurn = ChatSessionTurn(
      id = turnId,
      prompt = historyDisplayPrompt,
      source = ChatMessageSource.PHONE,
      badge = activeMode.label,
      isStreaming = true,
      timestampMs = turnNowMs,
    )
    _uiState.update {
      withCtxUsage(
        it.copy(
          promptText = "",
          pendingAttachment = null,
          lastSentPrompt = historyDisplayPrompt,
          lastResponseFromQuickAction = false,
          lastResponseBadge = null,
          sessionHistory = it.sessionHistory + appendedTurn,
        )
      )
    }
    persistTurnAsync(chatId, appendedTurn)

    // Effective system prompt (with optional AGENTS.md rules) is applied ONLY in Phone mode.
    val effectiveSystemPrompt = AgentsMdLoader.composeSystemPrompt(
      baseSystemPrompt = _uiState.value.systemPrompt,
      agentsMdEnabled = _uiState.value.agentsMdEnabled,
      agentsMdContent = _uiState.value.agentsMdContent,
    )
    val modelContextLimit = currentModelContextLimit(activeSpec)
    generationJob = viewModelScope.launch {
      // Stage 6.5 Level 2 Tool Calling: runs strictly on direct userPrompt ONLY (never RAG, files, history, or PC mode).
      // Requires Gemma 4 and explicit user confirmation before executing any action.
      val canQueryToolRouter = DeviceToolAllowlist.shouldQueryModelForTool(
        rawInput = userPrompt,
        source = ToolInputSource.USER_TEXT,
        modelSpec = activeSpec,
        hasFileAttachment = pendingAttachment != null,
        isPcMode = false,
      )
      if (canQueryToolRouter) {
        val rawToolCall = llmEngine.proposeToolCall(
          rawUserPrompt = userPrompt,
          systemInstruction = DeviceToolAllowlist.ROUTER_SYSTEM_INSTRUCTION,
        )
        if (rawToolCall != null) {
          when (val validation = DeviceToolAllowlist.validate(rawToolCall)) {
            is ToolValidationResult.Accepted -> {
              val pending = PendingToolConfirmation(
                id = UUID.randomUUID().toString(),
                tool = validation.tool,
                sourceUserPrompt = userPrompt,
                createdAtMs = System.currentTimeMillis(),
              )
              val confirmationText =
                "Предложено действие: ${validation.tool.confirmationSummary}. Подтвердите выполнение."
              var finishedTurn: ChatSessionTurn? = null
              _uiState.update { state ->
                val updatedHistory = SessionChatHistory.finishTurn(
                  history = state.sessionHistory,
                  id = turnId,
                  response = confirmationText,
                  wasStopped = false,
                  badge = "ПОДТВЕРЖДЕНИЕ",
                )
                finishedTurn = updatedHistory.lastOrNull { it.id == turnId }
                withCtxUsage(
                  state.copy(
                    pendingToolConfirmation = pending,
                    responseText = confirmationText,
                    lastResponseBadge = "ПОДТВЕРЖДЕНИЕ",
                    lastResponseFromQuickAction = false,
                    sessionHistory = updatedHistory,
                    transientMessage = "Подтвердите действие: ${validation.tool.displayTitle}",
                  )
                )
              }
              persistTurnAsync(chatId, finishedTurn)
              return@launch
            }
            is ToolValidationResult.Rejected -> {
              _uiState.update { it.copy(transientMessage = validation.reason) }
              // Fall through to regular chat response; never execute rejected calls.
            }
          }
        }
      }

      val (ragPrompt, ragCount) = if (useRag && userPrompt.isNotBlank()) {
        withContext(Dispatchers.IO) {
          if (includeReadme) {
            memoryDb.ensureReadmeUpToDate()
          }
          val ctx = getApplication<Application>().applicationContext
          val embeddingEngine = SharedEmbeddingEngine.get(ctx)
          val embStats = memoryDb.getEmbeddingStats(
            modelId = embeddingEngine.modelId,
            modelVersion = embeddingEngine.modelVersion,
            expectedDims = embeddingEngine.outputDims,
          )
          val queryVector = if (embStats.indexedCount > 0) {
            runCatching {
              if (!embeddingEngine.isInitialized) {
                val installedPath = SharedEmbeddingEngine.getInstalledModelPath(ctx)
                if (!installedPath.isNullOrBlank()) {
                  embeddingEngine.load(installedPath)
                }
              }
              if (embeddingEngine.isInitialized) {
                embeddingEngine.embedQuery(userPrompt)
              } else {
                null
              }
            }.getOrNull()
          } else {
            null
          }
          val hits = memoryDb.searchHybridRagContext(
            query = userPrompt,
            queryVector = queryVector,
            modelId = embeddingEngine.modelId,
            modelVersion = embeddingEngine.modelVersion,
            maxUserFacts = 3,
            maxReadmeChunks = if (includeReadme) 2 else 0,
            includeReadme = includeReadme,
          )
          if (hits.isEmpty()) {
            effectiveUserPromptForModel to 0
          } else {
            val assembled = buildString {
              appendLine("Контекст из локальной памяти (только проверенные записи):")
              hits.forEach { entry ->
                appendLine("- [${entry.title}] ${entry.content.trim()}")
              }
              appendLine()
              append(effectiveUserPromptForModel)
            }
            assembled to hits.size
          }
        }
      } else {
        effectiveUserPromptForModel to 0
      }

      // Stage R5.1: Auto context compression at 75% (leaves UI history untouched; commits only on success).
      val compressionPlan = ChatContextBudgetHelper.planCompression(
        nCtx = modelContextLimit,
        systemPrompt = effectiveSystemPrompt,
        historyTurns = historyBeforeTurn,
        newUserPrompt = ragPrompt,
        autoCompressEnabled = autoCompress,
        injectRagContext = useRag,
        lastRagChunkCount = ragCount,
        existingSummary = prevCompressedSummary,
        existingSummarizedCount = prevCompressedCount,
      )
      val historyPrefix = when {
        compressionPlan.didCompress -> {
          llmEngine.resetConversation()
          compressionPlan.formatPrefix()
        }
        autoCompress && prevCompressedSummary.isNotBlank() && shouldReplayHistory -> {
          compressionPlan.formatPrefix()
        }
        shouldReplayHistory -> {
          val selected = ChatContextBudgetHelper.selectHistoryForReplay(
            nCtx = modelContextLimit,
            systemPrompt = effectiveSystemPrompt,
            historyTurns = historySnapshotForReplay,
            newUserPrompt = ragPrompt,
            reservedOutputTokens = generationConfig.maxOutputToken,
          )
          ChatContextBudgetHelper.formatHistoryPrefix(selected)
        }
        else -> ""
      }

      // Custom system prompt + AGENTS.md are applied ONLY in Phone mode (PC mode sends raw user command only).
      val fullPrompt = buildString {
        if (effectiveSystemPrompt.isNotEmpty()) {
          append(effectiveSystemPrompt)
          append("\n\n")
        }
        if (historyPrefix.isNotEmpty()) {
          append(historyPrefix)
        }
        append(ragPrompt)
      }

      val promptLength = fullPrompt.length
      val startMs = SystemClock.elapsedRealtime()
      var firstTokenMs: Long? = null
      val accumulated = StringBuilder()
      var stoppedByUser = false
      var failedWithError = false
      var errorMessage: String? = null

      val sentenceBuffer = StreamSentenceBuffer()
      val ttsSnapshot = ttsManager.state.value
      val ttsActive = ttsSnapshot.enabled && ttsSnapshot.isRussianReady
      if (ttsSnapshot.enabled && ttsSnapshot.hasVoiceIssue) {
        val warning = ttsSnapshot.statusMessage
          ?: getApplication<Application>().getString(R.string.tts_status_ru_missing)
        _uiState.update { it.copy(transientMessage = warning) }
      }
      if (ttsActive) {
        ttsManager.startQueue(requestStartMs = startMs)
      }

      _uiState.update { state ->
        state.copy(
          engineState = EngineState.Generating(activeBackend),
          responseText = "",
          lastRagChunkCount = ragCount,
          lastErrorText = null,
          metrics = BenchmarkMetrics(
            chatModeLabel = activeMode.label,
            modelDisplayName = activeSpec.displayName,
            thinkingEnabled = generationConfig.enableThinking,
            thinkingTokenBudget = generationConfig.thinkingTokenBudget,
            maxOutputToken = generationConfig.maxOutputToken,
            engineLoadMs = loadDuration,
            timeToFirstTokenMs = null,
            totalGenerationMs = null,
            promptCharCount = promptLength,
            responseCharCount = 0,
            actualBackend = activeBackend.label,
            wasStoppedByUser = false,
            ttsVoiceName = ttsSnapshot.selectedVoiceName,
            ttsRequiresNetwork = ttsSnapshot.selectedVoiceRequiresNetwork,
            ttsTimeToFirstAudioMs = null,
          ),
        )
      }

      try {
        llmEngine.generate(fullPrompt, generationConfig, attachedImageBytes).collect { chunk ->
          val now = SystemClock.elapsedRealtime()
          if (firstTokenMs == null) {
            firstTokenMs = now - startMs
          }
          accumulated.append(chunk)
          if (ttsActive) {
            sentenceBuffer.append(chunk).forEach { sentence ->
              ttsManager.enqueueSentence(sentence)
            }
          }
          val partial = accumulated.toString()
          _uiState.update { state ->
            state.copy(
              responseText = partial,
              sessionHistory = SessionChatHistory.updateStreamingResponse(
                history = state.sessionHistory,
                id = turnId,
                response = partial,
              ),
              metrics = state.metrics.copy(
                timeToFirstTokenMs = firstTokenMs,
                totalGenerationMs = now - startMs,
                promptCharCount = promptLength,
                responseCharCount = accumulated.length,
              ),
            )
          }
        }
        if (ttsActive && !stoppedByUser && !failedWithError) {
          sentenceBuffer.flush()?.let { ttsManager.enqueueSentence(it) }
          ttsManager.finishQueue()
        }
      } catch (_: CancellationException) {
        stoppedByUser = true
        if (ttsActive) ttsManager.cancelQueue()
      } catch (t: Throwable) {
        failedWithError = true
        if (ttsActive) ttsManager.cancelQueue()
        val msg = t.message?.takeIf { it.isNotBlank() } ?: t::class.java.simpleName
        errorMessage = "Ошибка генерации: $msg"
        _uiState.update { state ->
          state.copy(
            lastErrorText = errorMessage,
            transientMessage = errorMessage,
          )
        }
      } finally {
        val totalMs = SystemClock.elapsedRealtime() - startMs
        val currentLoadMs = loadDuration ?: 0L
        val nextEngineState = if (llmEngine.isInitialized) {
          EngineState.Ready(activeBackend, currentLoadMs)
        } else {
          EngineState.Unloaded
        }
        val finalResponse = accumulated.toString()
        val compressionSucceeded = compressionPlan.didCompress && !stoppedByUser && !failedWithError
        if (compressionPlan.didCompress) {
          if (compressionSucceeded) {
            activeCompressedSummary = compressionPlan.summaryText
            activeCompressedMessageCount = compressionPlan.summarizedMessageCount
          } else {
            // Stop or Error: restore previous compression state and replay cleanly next turn.
            activeCompressedSummary = prevCompressedSummary
            activeCompressedMessageCount = prevCompressedCount
            needsHistoryReplay = true
          }
        }
        var finishedTurn: ChatSessionTurn? = null
        _uiState.update { state ->
          val nextHistory = SessionChatHistory.finishTurn(
            history = state.sessionHistory,
            id = turnId,
            response = finalResponse,
            wasStopped = stoppedByUser,
            errorText = errorMessage,
          )
          finishedTurn = nextHistory.lastOrNull { it.id == turnId }
          withCtxUsage(
            state.copy(
              engineState = nextEngineState,
              sessionHistory = nextHistory,
              lastContextCompressed = if (compressionPlan.didCompress) {
                if (compressionSucceeded) true else prevLastContextCompressed
              } else {
                state.lastContextCompressed
              },
              transientMessage = if (compressionSucceeded) {
                "Контекст сжат"
              } else {
                state.transientMessage
              },
              metrics = state.metrics.copy(
                timeToFirstTokenMs = firstTokenMs,
                totalGenerationMs = totalMs,
                promptCharCount = promptLength,
                responseCharCount = accumulated.length,
                actualBackend = activeBackend.label,
                wasStoppedByUser = stoppedByUser,
              ),
            )
          )
        }
        persistTurnAsync(chatId, finishedTurn)
      }
    }
  }

  private fun sendPromptToPc(userPrompt: String) {
    if (userPrompt.length > LlmNetworkClient.MAX_PC_COMMAND_LENGTH) {
      val reason = LlmNetworkClient.ERROR_PC_COMMAND_TOO_LONG
      _uiState.update { state ->
        state.copy(
          promptText = if (state.promptText.isEmpty()) userPrompt else state.promptText,
          pcState = state.pcState.copy(errorMessage = reason),
          lastErrorText = reason,
          transientMessage = reason,
        )
      }
      return
    }

    val host = _uiState.value.pcState.host
    val validation = PcAddressValidator.validateBaseUrl(host)
    if (validation.isFailure) {
      val reason = validation.exceptionOrNull()?.message ?: "Недопустимый адрес PC Agent."
      _uiState.update { state ->
        state.copy(
          // Keep / restore prompt text when PC Agent rejects the request before sending.
          promptText = if (state.promptText.isEmpty()) userPrompt else state.promptText,
          pcState = state.pcState.copy(isReachable = false, errorMessage = reason),
          lastErrorText = reason,
          transientMessage = reason,
        )
      }
      return
    }

    val activeMode = _uiState.value.activeMode
    val authToken = resolveActivePcToken()
    val turnId = historySeq.incrementAndGet()
    val turnNowMs = System.currentTimeMillis()
    val chatId = _uiState.value.activeChatId
    val appendedTurn = ChatSessionTurn(
      id = turnId,
      prompt = userPrompt,
      source = ChatMessageSource.PC,
      badge = "PC AGENT",
      isStreaming = true,
      timestampMs = turnNowMs,
    )
    _uiState.update {
      withCtxUsage(
        it.copy(
          promptText = "",
          lastSentPrompt = userPrompt,
          lastResponseFromQuickAction = false,
          lastResponseBadge = "PC AGENT",
          pcState = it.pcState.copy(errorMessage = null),
          sessionHistory = it.sessionHistory + appendedTurn,
        )
      )
    }
    persistTurnAsync(chatId, appendedTurn)

    generationJob = viewModelScope.launch {
      // PC mode rule: `command` strictly contains ONLY the raw user text —
      // never append memory, RAG context, conversation history, or system prompts.
      val rawCommand = userPrompt
      val promptLength = rawCommand.length
      val startMs = SystemClock.elapsedRealtime()
      var firstTokenMs: Long? = null
      val accumulated = StringBuilder()
      val thinkFilter = ThinkTagFilter()
      val sentenceBuffer = StreamSentenceBuffer()
      var stoppedByUser = false
      var failedWithError = false
      var errorMessage: String? = null
      var resolvedBadge = "PC AGENT"

      val ttsSnapshot = ttsManager.state.value
      val ttsActive = ttsSnapshot.enabled && ttsSnapshot.isRussianReady
      if (ttsSnapshot.enabled && ttsSnapshot.hasVoiceIssue) {
        val warning = ttsSnapshot.statusMessage
          ?: getApplication<Application>().getString(R.string.tts_status_ru_missing)
        _uiState.update { it.copy(transientMessage = warning) }
      }
      if (ttsActive) {
        ttsManager.startQueue(requestStartMs = startMs)
      }

      _uiState.update { state ->
        state.copy(
          pcState = state.pcState.copy(isStreaming = true, errorMessage = null),
          responseText = "",
          lastRagChunkCount = 0,
          lastErrorText = null,
          metrics = BenchmarkMetrics(
            chatModeLabel = activeMode.label,
            modelDisplayName = "PC Agent",
            thinkingEnabled = null,
            thinkingTokenBudget = null,
            maxOutputToken = null,
            engineLoadMs = null,
            timeToFirstTokenMs = null,
            totalGenerationMs = null,
            promptCharCount = promptLength,
            responseCharCount = 0,
            actualBackend = "PC Agent",
            wasStoppedByUser = false,
            ttsVoiceName = ttsSnapshot.selectedVoiceName,
            ttsRequiresNetwork = ttsSnapshot.selectedVoiceRequiresNetwork,
            ttsTimeToFirstAudioMs = null,
          ),
        )
      }

      try {
        // Zero-trust rule: PC responses are only filtered for display and TTS.
        // They are NEVER passed to VoiceCommandInterceptor or QuickActionsHelper.
        val extraArgs = org.json.JSONObject().apply {
          put("mode", activeMode.name.lowercase())
        }
        pcCommandSender(
          host,
          rawCommand,
          authToken,
          extraArgs,
        ).collect { chunk ->
          resolvedBadge = chunk.badge
          val visible = thinkFilter.process(chunk.text)
          if (visible.isEmpty()) return@collect
          val now = SystemClock.elapsedRealtime()
          if (firstTokenMs == null) {
            firstTokenMs = now - startMs
          }
          accumulated.append(visible)
          if (ttsActive) {
            sentenceBuffer.append(visible).forEach { sentence ->
              ttsManager.enqueueSentence(sentence)
            }
          }
          val partial = accumulated.toString()
          _uiState.update { state ->
            state.copy(
              responseText = partial,
              lastResponseBadge = resolvedBadge,
              pcState = state.pcState.copy(isReachable = true, lastResponseBadge = resolvedBadge),
              sessionHistory = SessionChatHistory.updateStreamingResponse(
                history = state.sessionHistory,
                id = turnId,
                response = partial,
                badge = resolvedBadge,
              ),
              metrics = state.metrics.copy(
                timeToFirstTokenMs = firstTokenMs,
                totalGenerationMs = now - startMs,
                promptCharCount = promptLength,
                responseCharCount = accumulated.length,
              ),
            )
          }
        }
        val tail = thinkFilter.flush()
        if (tail.isNotEmpty()) {
          val now = SystemClock.elapsedRealtime()
          if (firstTokenMs == null) firstTokenMs = now - startMs
          accumulated.append(tail)
          if (ttsActive) {
            sentenceBuffer.append(tail).forEach { sentence ->
              ttsManager.enqueueSentence(sentence)
            }
          }
        }
        if (ttsActive && !stoppedByUser && !failedWithError) {
          sentenceBuffer.flush()?.let { ttsManager.enqueueSentence(it) }
          ttsManager.finishQueue()
        }
      } catch (_: CancellationException) {
        stoppedByUser = true
        if (ttsActive) ttsManager.cancelQueue()
      } catch (t: Throwable) {
        failedWithError = true
        if (ttsActive) ttsManager.cancelQueue()
        val msg = t.message?.takeIf { it.isNotBlank() } ?: t::class.java.simpleName
        errorMessage = msg
        _uiState.update { state ->
          state.copy(
            // Restore prompt on PC Agent error only if user has not started typing a new one.
            promptText = if (state.promptText.isEmpty()) userPrompt else state.promptText,
            pcState = state.pcState.copy(errorMessage = msg, isReachable = false),
            lastErrorText = msg,
            transientMessage = msg,
          )
        }
      } finally {
        val totalMs = SystemClock.elapsedRealtime() - startMs
        val finalResponse = accumulated.toString()
        var finishedTurn: ChatSessionTurn? = null
        _uiState.update { state ->
          val nextHistory = SessionChatHistory.finishTurn(
            history = state.sessionHistory,
            id = turnId,
            response = finalResponse,
            wasStopped = stoppedByUser,
            errorText = errorMessage,
            badge = resolvedBadge,
          )
          finishedTurn = nextHistory.lastOrNull { it.id == turnId }
          withCtxUsage(
            state.copy(
              responseText = finalResponse,
              lastResponseBadge = resolvedBadge,
              pcState = state.pcState.copy(isStreaming = false),
              sessionHistory = nextHistory,
              metrics = state.metrics.copy(
                timeToFirstTokenMs = firstTokenMs,
                totalGenerationMs = totalMs,
                promptCharCount = promptLength,
                responseCharCount = accumulated.length,
                actualBackend = "PC Agent",
                wasStoppedByUser = stoppedByUser,
              ),
            )
          )
        }
        persistTurnAsync(chatId, finishedTurn)
      }
    }
  }

  fun stopGeneration() {
    voiceSession.cancelSession()
    llmEngine.cancel()
    pcClient.cancelActiveStream()
    generationJob?.cancel()
    ttsManager.cancelQueue()
    if (_uiState.value.sttState.isListening) {
      setListening(false)
    }
  }

  fun buildDiagnosticReport(): String {
    val state = _uiState.value
    val tts = ttsManager.state.value
    val activeGenConfig = state.generationParams.applyTo(state.activeMode.generationConfig)
    val mergedMetrics = state.metrics.copy(
      chatModeLabel = state.metrics.chatModeLabel ?: state.activeMode.label,
      modelDisplayName = state.metrics.modelDisplayName ?: state.modelSpec.displayName,
      thinkingEnabled = state.metrics.thinkingEnabled ?: activeGenConfig.enableThinking,
      thinkingTokenBudget = state.metrics.thinkingTokenBudget ?: activeGenConfig.thinkingTokenBudget,
      maxOutputToken = state.metrics.maxOutputToken ?: activeGenConfig.maxOutputToken,
      ttsVoiceName = state.metrics.ttsVoiceName ?: tts.selectedVoiceName,
      ttsRequiresNetwork = state.metrics.ttsRequiresNetwork ?: tts.selectedVoiceRequiresNetwork,
      ttsTimeToFirstAudioMs = state.metrics.ttsTimeToFirstAudioMs ?: tts.lastFirstAudioMs,
    )
    return BenchmarkReportFormatter.buildReport(
      deviceInfo = deviceInfo,
      modelInfo = state.localModel,
      requestedBackend = state.selectedBackend,
      metrics = mergedMetrics,
      errorText = state.lastErrorText ?: tts.lastErrorMessage,
    )
  }

  /**
   * Minimal privacy-safe report for the "О программе" screen.
   * Contains ONLY: version, device, Android, model, CPU/GPU.
   * Never includes token, PC host, chat history, prompts, or memory.
   */
  fun buildAboutDiagnosticReport(): String {
    val state = _uiState.value
    val activeBackend = (state.engineState as? EngineState.Ready)?.backend
      ?: (state.engineState as? EngineState.Generating)?.backend
      ?: llmEngine.activeBackend
      ?: state.selectedBackend
    return AboutReportFormatter.buildReport(
      deviceInfo = deviceInfo,
      modelDisplayName = state.modelSpec.displayName,
      modelFileName = state.localModel.fileName.ifBlank { state.modelSpec.fileName },
      backend = activeBackend,
    )
  }

  fun notifyMessage(message: String) {
    _uiState.update { it.copy(transientMessage = message) }
  }

  fun consumeTransientMessage() {
    _uiState.update { it.copy(transientMessage = null) }
  }

  private suspend fun stopGenerationAndWait() {
    ttsManager.cancelQueue()
    pcClient.cancelActiveStream()
    val job = generationJob
    if (job?.isActive == true) {
      llmEngine.cancel()
      job.cancel()
      job.join()
    }
    generationJob = null
  }

  // ---- Stage R5.2: Foreground-only Proactive alerts ----

  fun updateGenerationParams(next: GenerationParamsSettings) {
    if (_uiState.value.isGenerating) {
      _uiState.update { it.copy(transientMessage = "Нельзя менять параметры во время генерации.") }
      return
    }
    val previous = _uiState.value.generationParams
    val clean = next.normalized()
    val editor = modePrefs.edit()
      .putFloat(KEY_GEN_TEMPERATURE, clean.temperature.toFloat())
      .putInt(KEY_GEN_TOP_K, clean.topK)
      .putFloat(KEY_GEN_TOP_P, clean.topP.toFloat())
    if (clean.maxOutputTokenOverride != null) {
      editor.putInt(KEY_GEN_MAX_OUTPUT_TOKENS, clean.maxOutputTokenOverride)
    } else {
      editor.remove(KEY_GEN_MAX_OUTPUT_TOKENS)
    }
    if (clean.contextWindowOverride != null) {
      editor.putInt(KEY_GEN_CONTEXT_TOKENS, clean.contextWindowOverride)
    } else {
      editor.remove(KEY_GEN_CONTEXT_TOKENS)
    }
    editor.apply()

    val contextChanged = previous.contextWindowOverride != clean.contextWindowOverride
    // Temperature, Top-K & Top-P live on ConversationConfig.samplerConfig:
    // recreate Conversation with initialMessages (NOT reloading Engine).
    val samplerChanged = kotlin.math.abs(previous.temperature - clean.temperature) >= 0.001 ||
      previous.topK != clean.topK ||
      kotlin.math.abs(previous.topP - clean.topP) >= 0.001

    _uiState.update { withCtxUsage(it.copy(generationParams = clean)) }

    if (contextChanged) {
      val currentState = _uiState.value
      val installed = !currentState.localModel.absolutePath.isNullOrBlank()
      if (currentState.isEngineLoaded && installed && !currentState.isTransferring) {
        _uiState.update { it.copy(transientMessage = "Перезагрузка модели с новым контекстом (maxNumTokens)...") }
        loadEngine(targetBackend = currentState.selectedBackend, targetSpec = currentState.modelSpec)
      }
      return
    }

    if (samplerChanged) {
      val seedMessages = _uiState.value.sessionHistory
        .filter { !it.isStreaming && it.response.isNotBlank() && it.source == ChatMessageSource.PHONE }
        .takeLast(8)
        .map { it.prompt to it.response }
      llmEngine.resetConversation(seedMessages)
    }
  }

  fun resetGenerationParams() {
    if (_uiState.value.isGenerating) {
      _uiState.update { it.copy(transientMessage = "Нельзя менять параметры во время генерации.") }
      return
    }
    val defaults = GenerationParamsSettings()
    updateGenerationParams(defaults)
    _uiState.update { it.copy(transientMessage = "Параметры генерации сброшены.") }
  }

  private fun readInitialGenerationParams(): GenerationParamsSettings {
    val temp = modePrefs.getFloat(
      KEY_GEN_TEMPERATURE,
      GenerationParamsSettings.DEFAULT_TEMPERATURE.toFloat(),
    ).toDouble()
    val topK = modePrefs.getInt(KEY_GEN_TOP_K, GenerationParamsSettings.DEFAULT_TOP_K)
    val topP = modePrefs.getFloat(
      KEY_GEN_TOP_P,
      GenerationParamsSettings.DEFAULT_TOP_P.toFloat(),
    ).toDouble()
    val maxOut = if (modePrefs.contains(KEY_GEN_MAX_OUTPUT_TOKENS)) {
      modePrefs.getInt(KEY_GEN_MAX_OUTPUT_TOKENS, 0).takeIf { it > 0 }
    } else {
      null
    }
    val ctxOverride = if (modePrefs.contains(KEY_GEN_CONTEXT_TOKENS)) {
      modePrefs.getInt(KEY_GEN_CONTEXT_TOKENS, 0).takeIf { it in GenerationParamsSettings.CONTEXT_WINDOW_PRESETS }
    } else {
      null
    }
    return GenerationParamsSettings(
      temperature = temp,
      topK = topK,
      topP = topP,
      maxOutputTokenOverride = maxOut,
      contextWindowOverride = ctxOverride,
    ).normalized()
  }

  private fun readInitialProactiveSettings(): ProactiveSettings {
    return ProactiveSettings(
      enabled = modePrefs.getBoolean(KEY_PROACTIVE_ENABLED, false),
      batteryTempEnabled = modePrefs.getBoolean(KEY_PROACTIVE_TEMP_ENABLED, true),
      batteryLowEnabled = modePrefs.getBoolean(KEY_PROACTIVE_LOW_ENABLED, true),
      batteryLowThresholdPercent = modePrefs.getInt(
        KEY_PROACTIVE_LOW_PERCENT,
        ProactiveRulesEngine.DEFAULT_LOW_BATTERY,
      ),
      batteryChargedEnabled = modePrefs.getBoolean(KEY_PROACTIVE_CHARGED_ENABLED, true),
      batteryChargedThresholdPercent = modePrefs.getInt(
        KEY_PROACTIVE_CHARGED_PERCENT,
        ProactiveRulesEngine.DEFAULT_CHARGED_BATTERY,
      ),
      returnSummaryEnabled = modePrefs.getBoolean(KEY_PROACTIVE_RETURN_ENABLED, true),
      returnBreakHours = modePrefs.getInt(
        KEY_PROACTIVE_RETURN_HOURS,
        ProactiveRulesEngine.DEFAULT_RETURN_HOURS,
      ),
      quietHoursStartHour = modePrefs.getInt(
        KEY_PROACTIVE_QUIET_START_H,
        ProactiveRulesEngine.DEFAULT_QUIET_START_HOUR,
      ),
      quietHoursStartMinute = modePrefs.getInt(KEY_PROACTIVE_QUIET_START_M, 0),
      quietHoursEndHour = modePrefs.getInt(
        KEY_PROACTIVE_QUIET_END_H,
        ProactiveRulesEngine.DEFAULT_QUIET_END_HOUR,
      ),
      quietHoursEndMinute = modePrefs.getInt(KEY_PROACTIVE_QUIET_END_M, 0),
    ).normalized()
  }

  private fun persistProactiveSettings(settings: ProactiveSettings) {
    val s = settings.normalized()
    modePrefs.edit()
      .putBoolean(KEY_PROACTIVE_ENABLED, s.enabled)
      .putBoolean(KEY_PROACTIVE_TEMP_ENABLED, s.batteryTempEnabled)
      .putBoolean(KEY_PROACTIVE_LOW_ENABLED, s.batteryLowEnabled)
      .putInt(KEY_PROACTIVE_LOW_PERCENT, s.batteryLowThresholdPercent)
      .putBoolean(KEY_PROACTIVE_CHARGED_ENABLED, s.batteryChargedEnabled)
      .putInt(KEY_PROACTIVE_CHARGED_PERCENT, s.batteryChargedThresholdPercent)
      .putBoolean(KEY_PROACTIVE_RETURN_ENABLED, s.returnSummaryEnabled)
      .putInt(KEY_PROACTIVE_RETURN_HOURS, s.returnBreakHours)
      .putInt(KEY_PROACTIVE_QUIET_START_H, s.quietHoursStartHour)
      .putInt(KEY_PROACTIVE_QUIET_START_M, s.quietHoursStartMinute)
      .putInt(KEY_PROACTIVE_QUIET_END_H, s.quietHoursEndHour)
      .putInt(KEY_PROACTIVE_QUIET_END_M, s.quietHoursEndMinute)
      .apply()
  }

  private fun loadProactiveCooldowns() {
    ProactiveTriggerType.entries.forEach { type ->
      val saved = modePrefs.getLong(KEY_PROACTIVE_COOLDOWN_PREFIX + type.name, 0L)
      if (saved > 0L) {
        lastProactiveAlertAt[type] = saved
      }
    }
  }

  fun updateProactiveSettings(nextSettings: ProactiveSettings) {
    val normalized = nextSettings.normalized()
    persistProactiveSettings(normalized)
    _uiState.update { it.copy(proactiveSettings = normalized) }
    if (!normalized.enabled) {
      // Master switch OFF: immediately stop all timers, receivers, and monitoring.
      proactiveMonitor.stop()
      return
    }
    if (isAppInForeground) {
      proactiveMonitor.start()
      val snap = ProactiveMonitor.readCurrentBatterySnapshot(getApplication())
      handleProactiveBatterySnapshot(snap)
    }
  }

  fun onAppForegroundChanged(inForeground: Boolean, nowMs: Long = System.currentTimeMillis()) {
    isAppInForeground = inForeground
    if (!inForeground) {
      modePrefs.edit().putLong(KEY_LAST_APP_ACTIVE_MS, nowMs).apply()
      proactiveMonitor.stop()
      return
    }
    val prevActiveMs = modePrefs.getLong(KEY_LAST_APP_ACTIVE_MS, 0L)
    val settings = _uiState.value.proactiveSettings
    if (!settings.enabled) {
      proactiveMonitor.stop()
      modePrefs.edit().putLong(KEY_LAST_APP_ACTIVE_MS, nowMs).apply()
      return
    }
    proactiveMonitor.start()
    if (settings.returnSummaryEnabled && prevActiveMs > 0L) {
      viewModelScope.launch {
        val batterySnap = ProactiveMonitor.readCurrentBatterySnapshot(getApplication())
        val (newNotes, lastTitle) = withContext(Dispatchers.IO) {
          val notes = runCatching {
            memoryDb.getUserEntries(includeStaging = false).count { it.timestamp > prevActiveMs }
          }.getOrDefault(0)
          val title = runCatching {
            chatHistoryDb.listChats().firstOrNull()?.title
          }.getOrNull()
          notes to title
        }
        val alert = ProactiveRulesEngine.evaluateReturnSummary(
          settings = _uiState.value.proactiveSettings,
          lastActiveAtMs = prevActiveMs,
          nowMs = nowMs,
          summary = ReturnSummaryContext(
            batteryPercent = batterySnap.levelPercent,
            newNotesCount = newNotes,
            lastChatTitle = lastTitle,
          ),
          lastEmittedByType = lastProactiveAlertAt,
          isBusy = isProactiveChannelBusy(),
          inQuietHours = ProactiveRulesEngine.isQuietHours(_uiState.value.proactiveSettings, nowMs),
        )
        if (alert != null) {
          emitProactiveAlert(alert)
        }
        modePrefs.edit().putLong(KEY_LAST_APP_ACTIVE_MS, nowMs).apply()
      }
    } else {
      modePrefs.edit().putLong(KEY_LAST_APP_ACTIVE_MS, nowMs).apply()
    }
  }

  private fun isProactiveChannelBusy(): Boolean {
    val state = _uiState.value
    return state.isGenerating || state.sttState.isListening || state.ttsState.isSpeaking
  }

  private fun handleProactiveBatterySnapshot(
    snapshot: BatteryStatusSnapshot,
    nowMs: Long = System.currentTimeMillis(),
  ) {
    val settings = _uiState.value.proactiveSettings
    if (!settings.enabled || !isAppInForeground) return
    val alerts = ProactiveRulesEngine.evaluateBatteryTriggers(
      settings = settings,
      snapshot = snapshot,
      lastEmittedByType = lastProactiveAlertAt,
      nowMs = nowMs,
      isBusy = isProactiveChannelBusy(),
      inQuietHours = ProactiveRulesEngine.isQuietHours(settings, nowMs),
    )
    alerts.firstOrNull()?.let { emitProactiveAlert(it) }
  }

  private fun emitProactiveAlert(alert: ProactiveAlert) {
    if (!_uiState.value.proactiveSettings.enabled) return
    if (isProactiveChannelBusy()) return
    if (ProactiveRulesEngine.isQuietHours(_uiState.value.proactiveSettings, alert.timestampMs)) return
    lastProactiveAlertAt[alert.type] = alert.timestampMs
    modePrefs.edit()
      .putLong(KEY_PROACTIVE_COOLDOWN_PREFIX + alert.type.name, alert.timestampMs)
      .apply()
    _uiState.update { it.copy(transientMessage = alert.message) }
    val tts = ttsManager.state.value
    if (tts.enabled && tts.isRussianReady && !tts.isSpeaking) {
      ttsManager.startQueue(requestStartMs = alert.timestampMs)
      ttsManager.enqueueSentence(alert.message)
      ttsManager.finishQueue()
    }
  }

  internal fun evaluateProactiveBatteryForTest(snapshot: BatteryStatusSnapshot, nowMs: Long) {
    handleProactiveBatterySnapshot(snapshot = snapshot, nowMs = nowMs)
  }

  internal fun isProactiveMonitoringActiveForTest(): Boolean = proactiveMonitor.isActive

  override fun onCleared() {
    proactiveMonitor.stop()
    transferJob?.cancel()
    engineLoadJob?.cancel()
    voskDownloadJob?.cancel()
    pcCheckJob?.cancel()
    llmEngine.cancel()
    pcClient.cancelActiveStream()
    generationJob?.cancel()
    ttsManager.shutdown()
    VoskSttEngine.unload()
    memoryDb.close()
    chatHistoryDb.close()
    // Best-effort async close without blocking main thread.
    val engineRef = llmEngine
    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
      engineRef.close()
    }
    super.onCleared()
  }

  companion object {
    private const val MODE_PREFS_NAME = "sovereign_shell_s_mode_prefs"
    private const val KEY_ACTIVE_MODE = "active_chat_mode"
    private const val KEY_CHAT_TARGET = "chat_target"
    private const val KEY_PC_HOST = "pc_host"
    private const val KEY_SELECTED_BACKEND = "selected_backend"
    private const val KEY_MODELS_FOLDER_URI = "models_folder_uri"
    private const val KEY_SYSTEM_PROMPT = "custom_system_prompt"
    private const val KEY_AGENTS_ENABLED = "agents_md_enabled"
    private const val KEY_AGENTS_FOLDER_URI = "agents_md_folder_uri"
    private const val KEY_README_INDEXING_ENABLED = "readme_indexing_enabled"
    private const val KEY_AUTO_COMPRESS_75 = "auto_compress_75_enabled"
    private const val KEY_GEN_TEMPERATURE = "gen_param_temperature"
    private const val KEY_GEN_TOP_K = "gen_param_top_k"
    private const val KEY_GEN_TOP_P = "gen_param_top_p"
    private const val KEY_GEN_MAX_OUTPUT_TOKENS = "gen_param_max_output_tokens"
    private const val KEY_GEN_CONTEXT_TOKENS = "gen_param_context_tokens"
    private const val KEY_PROACTIVE_ENABLED = "proactive_enabled"
    private const val KEY_PROACTIVE_TEMP_ENABLED = "proactive_temp_enabled"
    private const val KEY_PROACTIVE_LOW_ENABLED = "proactive_low_enabled"
    private const val KEY_PROACTIVE_LOW_PERCENT = "proactive_low_percent"
    private const val KEY_PROACTIVE_CHARGED_ENABLED = "proactive_charged_enabled"
    private const val KEY_PROACTIVE_CHARGED_PERCENT = "proactive_charged_percent"
    private const val KEY_PROACTIVE_RETURN_ENABLED = "proactive_return_enabled"
    private const val KEY_PROACTIVE_RETURN_HOURS = "proactive_return_hours"
    private const val KEY_PROACTIVE_QUIET_START_H = "proactive_quiet_start_hour"
    private const val KEY_PROACTIVE_QUIET_START_M = "proactive_quiet_start_minute"
    private const val KEY_PROACTIVE_QUIET_END_H = "proactive_quiet_end_hour"
    private const val KEY_PROACTIVE_QUIET_END_M = "proactive_quiet_end_minute"
    private const val KEY_PROACTIVE_COOLDOWN_PREFIX = "proactive_cooldown_"
    private const val KEY_LAST_APP_ACTIVE_MS = "last_app_active_ms"
    private const val STT_PREFS_NAME = "sovereign_shell_s_stt_prefs"
    private const val KEY_STT_ENGINE = "stt_engine"
    private const val KEY_VOSK_SHA256 = "vosk_verified_sha256"
    private const val KEY_AUTO_SEND_VOICE = "auto_send_voice"
  }
}
