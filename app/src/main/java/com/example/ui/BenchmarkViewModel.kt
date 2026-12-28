package com.example.ui

import android.app.Application
import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.R
import com.example.actions.InterceptedVoiceCommand
import com.example.actions.QuickActionsHelper
import com.example.actions.VoiceCommandInterceptor
import com.example.actions.VolumeAction
import com.example.audio.StreamSentenceBuffer
import com.example.audio.StreamingTtsManager
import com.example.audio.SttPolicy
import com.example.audio.SttUiState
import com.example.audio.TtsUiState
import com.example.audio.TtsVoiceMode
import com.example.audio.VoiceSessionController
import com.example.data.MemoryDatabaseHelper
import com.example.data.ModelManager
import com.example.data.TransferEvent
import com.example.engine.EngineLoadException
import com.example.engine.LiteRtEngine
import com.example.engine.LlmEngine
import com.example.model.BenchmarkMetrics
import com.example.model.BenchmarkReportFormatter
import com.example.model.ComputeBackend
import com.example.model.DeviceInfo
import com.example.model.DownloadProgressState
import com.example.model.EngineState
import com.example.model.LocalModelInfo
import com.example.model.MemoryEntry
import com.example.model.ModelSpec
import com.example.model.ModelTransferState
import com.example.model.SttEngine
import com.example.nativebridge.VoskSttEngine
import com.example.storage.VoskModelManager
import java.util.UUID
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
  val modelSpec: ModelSpec = ModelSpec.GEMMA_4_E2B_IT,
  val localModel: LocalModelInfo = LocalModelInfo(),
  val availableStorageBytes: Long = 0L,
  val transferState: ModelTransferState = ModelTransferState.Idle,
  val selectedBackend: ComputeBackend = ComputeBackend.CPU,
  val engineState: EngineState = EngineState.Unloaded,
  val promptText: String = "",
  val responseText: String = "",
  val injectRagContext: Boolean = true,
  val lastRagChunkCount: Int = 0,
  val ttsState: TtsUiState = TtsUiState(),
  val showOnlineTtsConsentDialog: Boolean = false,
  val sttState: SttUiState = SttUiState(),
  val isFlashlightOn: Boolean = false,
  val lastResponseFromQuickAction: Boolean = false,
  val metrics: BenchmarkMetrics = BenchmarkMetrics(),
  val lastErrorText: String? = null,
  val transientMessage: String? = null,
) {
  val isGenerating: Boolean
    get() = engineState is EngineState.Generating

  val isTransferring: Boolean
    get() = transferState is ModelTransferState.CheckingSpace ||
      transferState is ModelTransferState.Downloading ||
      transferState is ModelTransferState.Verifying ||
      transferState is ModelTransferState.Importing

  val isEngineLoaded: Boolean
    get() = engineState is EngineState.Ready || engineState is EngineState.Generating
}

class BenchmarkViewModel(
  application: Application,
) : AndroidViewModel(application) {

  private val modelManager = ModelManager(application.applicationContext)
  private val memoryDb = MemoryDatabaseHelper(application.applicationContext)
  private val llmEngine: LlmEngine = LiteRtEngine(application.applicationContext)
  private val ttsManager = StreamingTtsManager(application.applicationContext, viewModelScope)
  private val voiceSession = VoiceSessionController()
  private val sttPrefs = application.applicationContext.getSharedPreferences(STT_PREFS_NAME, Context.MODE_PRIVATE)

  private val deviceInfo = DeviceInfo(
    manufacturer = Build.MANUFACTURER.orEmpty(),
    model = Build.MODEL.orEmpty(),
    androidRelease = Build.VERSION.RELEASE.orEmpty(),
    sdkInt = Build.VERSION.SDK_INT,
    supportedAbis = Build.SUPPORTED_ABIS.joinToString(", ").ifBlank { "unknown" },
    appVersion = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
  )

  private val _uiState = MutableStateFlow(
    BenchmarkUiState(
      localModel = modelManager.inspectLocalModel(),
      availableStorageBytes = modelManager.getAvailableStorageBytes(),
      ttsState = ttsManager.state.value,
      sttState = readInitialSttState(application),
    ),
  )
  val uiState: StateFlow<BenchmarkUiState> = _uiState.asStateFlow()

  private var transferJob: Job? = null
  private var engineLoadJob: Job? = null
  private var generationJob: Job? = null
  private var voskDownloadJob: Job? = null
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

  fun refreshStorageAndModel() {
    _uiState.update { state ->
      state.copy(
        localModel = modelManager.inspectLocalModel(),
        availableStorageBytes = modelManager.getAvailableStorageBytes(),
      )
    }
  }

  fun startOrResumeDownload(forceRestart: Boolean = false) {
    if (transferJob?.isActive == true) return

    transferJob = viewModelScope.launch {
      if (_uiState.value.isEngineLoaded || _uiState.value.isGenerating) {
        stopGenerationAndWait()
        llmEngine.close()
        _uiState.update {
          it.copy(
            engineState = EngineState.Unloaded,
            metrics = it.metrics.copy(actualBackend = null, engineLoadMs = null),
          )
        }
      }

      modelManager.downloadModel(forceRestart = forceRestart).collect { event ->
        when (event) {
          is TransferEvent.StateChanged -> {
            _uiState.update { state ->
              val updatedError = (event.state as? ModelTransferState.Error)?.message ?: state.lastErrorText
              state.copy(
                transferState = event.state,
                availableStorageBytes = modelManager.getAvailableStorageBytes(),
                lastErrorText = if (event.state is ModelTransferState.Downloading) null else updatedError,
              )
            }
          }
          is TransferEvent.Completed -> {
            _uiState.update { state ->
              state.copy(
                localModel = event.info,
                transferState = ModelTransferState.Idle,
                availableStorageBytes = modelManager.getAvailableStorageBytes(),
                lastErrorText = null,
                transientMessage = "Модель готова и проверена по SHA256",
              )
            }
          }
        }
      }

      // Refresh partial byte count if download stopped early.
      _uiState.update { state ->
        state.copy(
          localModel = modelManager.inspectLocalModel(),
          availableStorageBytes = modelManager.getAvailableStorageBytes(),
        )
      }
    }
  }

  fun pauseDownload() {
    transferJob?.cancel()
    transferJob = null
    _uiState.update { state ->
      val local = modelManager.inspectLocalModel()
      state.copy(
        localModel = local,
        transferState = if (local.partialBytes > 0L) {
          ModelTransferState.Paused(local.partialBytes, state.modelSpec.expectedSizeBytes)
        } else {
          ModelTransferState.Idle
        },
        availableStorageBytes = modelManager.getAvailableStorageBytes(),
        transientMessage = "Скачивание приостановлено. Прогресс сохранён.",
      )
    }
  }

  fun importModel(uri: Uri) {
    if (transferJob?.isActive == true) {
      _uiState.update { it.copy(transientMessage = "Дождитесь завершения текущей операции с файлом.") }
      return
    }

    transferJob = viewModelScope.launch {
      if (_uiState.value.isEngineLoaded || _uiState.value.isGenerating) {
        stopGenerationAndWait()
        llmEngine.close()
        _uiState.update {
          it.copy(
            engineState = EngineState.Unloaded,
            metrics = it.metrics.copy(actualBackend = null, engineLoadMs = null),
          )
        }
      }

      modelManager.importModelFromUri(uri).collect { event ->
        when (event) {
          is TransferEvent.StateChanged -> {
            _uiState.update { state ->
              val err = (event.state as? ModelTransferState.Error)?.message ?: state.lastErrorText
              state.copy(
                transferState = event.state,
                availableStorageBytes = modelManager.getAvailableStorageBytes(),
                lastErrorText = if (event.state is ModelTransferState.Importing) null else err,
              )
            }
          }
          is TransferEvent.Completed -> {
            _uiState.update { state ->
              state.copy(
                localModel = event.info,
                transferState = ModelTransferState.Idle,
                availableStorageBytes = modelManager.getAvailableStorageBytes(),
                lastErrorText = null,
                transientMessage = "Импортировано: ${event.info.fileName}",
              )
            }
          }
        }
      }
    }
  }

  fun deleteModelFile() {
    viewModelScope.launch {
      transferJob?.cancel()
      transferJob?.join()
      stopGenerationAndWait()
      llmEngine.close()
      modelManager.deleteActiveModel()
      modelManager.deletePartialFile()
      _uiState.update { state ->
        state.copy(
          localModel = modelManager.inspectLocalModel(),
          availableStorageBytes = modelManager.getAvailableStorageBytes(),
          transferState = ModelTransferState.Idle,
          engineState = EngineState.Unloaded,
          metrics = BenchmarkMetrics(),
          responseText = "",
          lastErrorText = null,
          transientMessage = "Файл модели удалён",
        )
      }
    }
  }

  fun deletePartialFile() {
    transferJob?.cancel()
    modelManager.deletePartialFile()
    _uiState.update { state ->
      state.copy(
        localModel = modelManager.inspectLocalModel(),
        availableStorageBytes = modelManager.getAvailableStorageBytes(),
        transferState = ModelTransferState.Idle,
        transientMessage = "Временный файл удалён",
      )
    }
  }

  fun selectBackend(backend: ComputeBackend) {
    if (_uiState.value.selectedBackend == backend && _uiState.value.engineState !is EngineState.Error) {
      return
    }
    if (_uiState.value.isGenerating) {
      _uiState.update { it.copy(transientMessage = "Сначала остановите генерацию.") }
      return
    }
    viewModelScope.launch {
      if (llmEngine.isInitialized && llmEngine.activeBackend != backend) {
        llmEngine.close()
      }
      _uiState.update { state ->
        state.copy(
          selectedBackend = backend,
          engineState = EngineState.Unloaded,
          metrics = state.metrics.copy(
            engineLoadMs = null,
            actualBackend = null,
          ),
          lastErrorText = null,
        )
      }
    }
  }

  fun loadEngine(targetBackend: ComputeBackend = _uiState.value.selectedBackend) {
    if (engineLoadJob?.isActive == true) return
    val modelPath = _uiState.value.localModel.absolutePath
    if (modelPath.isNullOrBlank()) {
      _uiState.update {
        it.copy(transientMessage = "Сначала скачайте или импортируйте файл .litertlm.")
      }
      return
    }
    if (_uiState.value.isTransferring) {
      _uiState.update {
        it.copy(transientMessage = "Дождитесь завершения операции с файлом модели.")
      }
      return
    }

    engineLoadJob = viewModelScope.launch {
      stopGenerationAndWait()
      _uiState.update {
        it.copy(
          selectedBackend = targetBackend,
          engineState = EngineState.Loading(targetBackend),
          lastErrorText = null,
        )
      }

      try {
        val loadDurationMs = llmEngine.load(modelPath = modelPath, backend = targetBackend)
        val actualBackendLabel = llmEngine.activeBackend?.label ?: targetBackend.label
        _uiState.update { state ->
          state.copy(
            engineState = EngineState.Ready(targetBackend, loadDurationMs),
            metrics = state.metrics.copy(
              engineLoadMs = loadDurationMs,
              actualBackend = actualBackendLabel,
            ),
            lastErrorText = null,
          )
        }
      } catch (ce: CancellationException) {
        _uiState.update { it.copy(engineState = EngineState.Unloaded) }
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
              backend = targetBackend,
              message = "Ошибка загрузки ${targetBackend.label}: $msg",
              offerCpuSwitch = targetBackend == ComputeBackend.GPU,
            ),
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
          metrics = state.metrics.copy(
            engineLoadMs = null,
            actualBackend = null,
          ),
        )
      }
    }
  }

  fun updatePrompt(text: String) {
    _uiState.update { it.copy(promptText = text) }
  }

  fun toggleInjectRagContext() {
    _uiState.update { it.copy(injectRagContext = !it.injectRagContext) }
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

  private fun showQuickActionReply(reply: String, speak: Boolean) {
    _uiState.update { state ->
      state.copy(
        responseText = reply,
        lastResponseFromQuickAction = true,
        transientMessage = reply,
      )
    }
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
    if (userPrompt.isEmpty()) {
      _uiState.update { it.copy(transientMessage = "Введите текст запроса.") }
      return
    }
    // Zero-Trust instant whitelist commands bypass the LLM entirely and work with no model loaded.
    if (tryHandleQuickCommand(userPrompt)) {
      return
    }
    if (!llmEngine.isInitialized) {
      _uiState.update { it.copy(transientMessage = "Движок не загружен. Нажмите «Загрузить движок».") }
      return
    }
    if (_uiState.value.isGenerating) {
      return
    }
    _uiState.update { it.copy(lastResponseFromQuickAction = false) }

    val activeBackend = llmEngine.activeBackend ?: _uiState.value.selectedBackend
    val loadDuration = (_uiState.value.engineState as? EngineState.Ready)?.loadDurationMs
      ?: _uiState.value.metrics.engineLoadMs
    val useRag = _uiState.value.injectRagContext

    generationJob = viewModelScope.launch {
      val (fullPrompt, ragCount) = if (useRag) {
        withContext(Dispatchers.IO) {
          memoryDb.seedDefaultHelpIfEmpty()
          val hits = memoryDb.searchRagContext(
            query = userPrompt,
            maxUserFacts = 3,
            maxReadmeChunks = 2,
          )
          if (hits.isEmpty()) {
            userPrompt to 0
          } else {
            val assembled = buildString {
              appendLine("Контекст из локальной памяти (только проверенные записи):")
              hits.forEach { entry ->
                appendLine("- [${entry.title}] ${entry.content.trim()}")
              }
              appendLine()
              append(userPrompt)
            }
            assembled to hits.size
          }
        }
      } else {
        userPrompt to 0
      }

      val promptLength = fullPrompt.length
      val startMs = SystemClock.elapsedRealtime()
      var firstTokenMs: Long? = null
      val accumulated = StringBuilder()
      var stoppedByUser = false
      var failedWithError = false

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
        llmEngine.generate(fullPrompt).collect { chunk ->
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
          _uiState.update { state ->
            state.copy(
              responseText = accumulated.toString(),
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
        _uiState.update { state ->
          state.copy(
            lastErrorText = "Ошибка генерации: $msg",
            transientMessage = "Ошибка генерации: $msg",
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
        _uiState.update { state ->
          state.copy(
            engineState = nextEngineState,
            metrics = state.metrics.copy(
              timeToFirstTokenMs = firstTokenMs,
              totalGenerationMs = totalMs,
              promptCharCount = promptLength,
              responseCharCount = accumulated.length,
              actualBackend = activeBackend.label,
              wasStoppedByUser = stoppedByUser,
            ),
          )
        }
      }
    }
  }

  fun stopGeneration() {
    voiceSession.cancelSession()
    llmEngine.cancel()
    generationJob?.cancel()
    ttsManager.cancelQueue()
    if (_uiState.value.sttState.isListening) {
      setListening(false)
    }
  }

  fun buildDiagnosticReport(): String {
    val state = _uiState.value
    val tts = ttsManager.state.value
    val mergedMetrics = state.metrics.copy(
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

  fun notifyMessage(message: String) {
    _uiState.update { it.copy(transientMessage = message) }
  }

  fun consumeTransientMessage() {
    _uiState.update { it.copy(transientMessage = null) }
  }

  private suspend fun stopGenerationAndWait() {
    ttsManager.cancelQueue()
    val job = generationJob
    if (job?.isActive == true) {
      llmEngine.cancel()
      job.cancel()
      job.join()
    }
    generationJob = null
  }

  override fun onCleared() {
    transferJob?.cancel()
    engineLoadJob?.cancel()
    voskDownloadJob?.cancel()
    llmEngine.cancel()
    generationJob?.cancel()
    ttsManager.shutdown()
    VoskSttEngine.unload()
    memoryDb.close()
    // Best-effort async close without blocking main thread.
    val engineRef = llmEngine
    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
      engineRef.close()
    }
    super.onCleared()
  }

  companion object {
    private const val STT_PREFS_NAME = "sovereign_shell_s_stt_prefs"
    private const val KEY_STT_ENGINE = "stt_engine"
    private const val KEY_VOSK_SHA256 = "vosk_verified_sha256"
    private const val KEY_AUTO_SEND_VOICE = "auto_send_voice"
  }
}
