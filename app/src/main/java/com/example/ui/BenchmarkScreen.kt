package com.example.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.core.content.ContextCompat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.ClearAll
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.actions.VoiceCommandInterceptor
import com.example.audio.VoskAudioRecorder
import com.example.model.ChatTarget
import com.example.model.ModelTransferState
import com.example.model.SttEngine
import com.example.ui.components.BackendSectionCard
import com.example.ui.components.ChatModeSectionCard
import com.example.ui.components.MetricsSectionCard
import com.example.ui.components.ModelSectionCard
import com.example.ui.components.ModelsFolderCard
import com.example.ui.components.PcAgentSectionCard
import com.example.ui.components.SttSectionCard
import com.example.ui.components.TtsSectionCard
import com.example.ui.theme.SovereignTheme
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.launch

@Composable
fun BenchmarkScreen(
  viewModel: BenchmarkViewModel,
  modifier: Modifier = Modifier,
  respectSafeDrawingInsets: Boolean = true,
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val uiScope = rememberCoroutineScope()
  val snackbarHostState = remember { SnackbarHostState() }
  val scrollState = rememberScrollState()
  var showMetrics by rememberSaveable { mutableStateOf(false) }

  val reportCopiedMsg = stringResource(R.string.msg_report_copied)
  val micDeniedMsg = stringResource(R.string.msg_mic_permission_denied)
  val androidSttUnavailableMsg = stringResource(R.string.msg_android_stt_unavailable)
  val voskRecorderFailedMsg = stringResource(R.string.msg_vosk_recorder_failed)

  val documentPickerLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) {
      viewModel.importModel(uri)
    }
  }

  val folderPickerLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocumentTree(),
  ) { uri ->
    if (uri != null) {
      viewModel.onModelsFolderSelected(uri)
    }
  }

  val speechRecognizer = remember {
    if (SpeechRecognizer.isRecognitionAvailable(context)) {
      SpeechRecognizer.createSpeechRecognizer(context)
    } else {
      null
    }
  }

  val activeMicSessionId = remember { AtomicLong(0L) }

  val voskRecorder = remember {
    VoskAudioRecorder(
      scope = uiScope,
      onRmsChanged = { rmsDb -> viewModel.updateVoiceRms(rmsDb) },
      onFinished = { sid, spoken ->
        viewModel.completeVoiceSession(sid, spoken)
      },
    )
  }

  val stopMicImmediate: (Boolean) -> Unit = remember(speechRecognizer, voskRecorder, activeMicSessionId) {
    { discard ->
      if (discard) {
        viewModel.cancelVoiceSession(activeMicSessionId.get())
      }
      if (voskRecorder.isActive) {
        voskRecorder.stop(discard = discard)
      }
      runCatching {
        if (discard) speechRecognizer?.cancel() else speechRecognizer?.stopListening()
      }
      viewModel.setListening(false)
    }
  }

  DisposableEffect(speechRecognizer) {
    val listener = object : RecognitionListener {
      override fun onReadyForSpeech(params: Bundle?) {}
      override fun onBeginningOfSpeech() {}
      override fun onRmsChanged(rmsdB: Float) {
        viewModel.updateVoiceRms(rmsdB)
      }
      override fun onBufferReceived(buffer: ByteArray?) {}
      override fun onEndOfSpeech() {
        // Turn off mic indicator on pause, but keep the session open so onResults can complete it once.
        viewModel.setListening(false)
      }
      override fun onError(error: Int) {
        viewModel.cancelVoiceSession(activeMicSessionId.get())
        if (error != SpeechRecognizer.ERROR_CLIENT &&
          error != SpeechRecognizer.ERROR_NO_MATCH
        ) {
          viewModel.notifyMessage(context.getString(R.string.msg_android_stt_error, error))
        }
      }
      override fun onResults(results: Bundle?) {
        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
        val spokenText = matches?.firstOrNull()?.trim().orEmpty()
        viewModel.completeVoiceSession(activeMicSessionId.get(), spokenText)
      }
      override fun onPartialResults(partialResults: Bundle?) {}
      override fun onEvent(eventType: Int, params: Bundle?) {}
    }
    speechRecognizer?.setRecognitionListener(listener)
    onDispose {
      speechRecognizer?.destroy()
    }
  }

  DisposableEffect(lifecycleOwner, speechRecognizer, voskRecorder) {
    val observer = LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> stopMicImmediate(true)
        Lifecycle.Event.ON_RESUME -> viewModel.refreshTtsIfUnavailable()
        else -> Unit
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose {
      lifecycleOwner.lifecycle.removeObserver(observer)
      viewModel.cancelVoiceSession(activeMicSessionId.get())
      voskRecorder.stop(discard = true)
    }
  }

  val startSelectedStt: () -> Unit = {
    // Clears prompt input and stops TTS before opening the mic so it never hears app speech.
    val sid = viewModel.beginVoiceSession()
    activeMicSessionId.set(sid)

    if (uiState.sttState.selectedEngine == SttEngine.VOSK_OFFLINE) {
      uiScope.launch {
        // Explicit check: never fall back silently to Android STT when Vosk is unavailable.
        val ready = viewModel.ensureVoskReadyForVoiceInput()
        if (!viewModel.isVoiceSessionActive(sid)) {
          return@launch
        }
        if (ready) {
          val started = voskRecorder.start(sessionId = sid, autoStopAfterPhrase = true)
          if (started) {
            viewModel.setListening(true, rmsDb = 0.35f)
          } else {
            viewModel.cancelVoiceSession(sid)
            viewModel.notifyMessage(voskRecorderFailedMsg)
          }
        } else {
          viewModel.cancelVoiceSession(sid)
        }
      }
    } else {
      if (speechRecognizer == null) {
        viewModel.cancelVoiceSession(sid)
        viewModel.notifyMessage(androidSttUnavailableMsg)
      } else {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
          putExtra(
            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
          )
          putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
          putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        viewModel.setListening(true, rmsDb = 0.4f)
        speechRecognizer.startListening(intent)
      }
    }
  }

  val recordAudioPermissionLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestPermission(),
  ) { granted ->
    if (granted) {
      startSelectedStt()
    } else {
      viewModel.notifyMessage(micDeniedMsg)
    }
  }

  val onMicClick: () -> Unit = {
    if (uiState.sttState.isListening) {
      stopMicImmediate(false)
    } else {
      val granted = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.RECORD_AUDIO,
      ) == PackageManager.PERMISSION_GRANTED
      if (granted) {
        startSelectedStt()
      } else {
        recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
      }
    }
  }

  LaunchedEffect(uiState.transientMessage) {
    val msg = uiState.transientMessage
    if (!msg.isNullOrBlank()) {
      snackbarHostState.showSnackbar(msg)
      viewModel.consumeTransientMessage()
    }
  }

  val isNetworkActive = uiState.transferState is ModelTransferState.Downloading

  Scaffold(
    modifier = modifier.fillMaxSize(),
    containerColor = MaterialTheme.colorScheme.background,
    contentWindowInsets = if (respectSafeDrawingInsets) WindowInsets.safeDrawing else WindowInsets(0, 0, 0, 0),
    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    bottomBar = {
      val isQuickCommand = remember(uiState.promptText) {
        VoiceCommandInterceptor.parse(uiState.promptText) != null
      }
      PromptComposerBar(
        promptText = uiState.promptText,
        isGenerating = uiState.isGenerating,
        isSpeaking = uiState.ttsState.isSpeaking,
        isListening = uiState.sttState.isListening,
        isOnlineVoiceMode = uiState.ttsState.isOnlineVoiceMode,
        canSend = !uiState.isGenerating && (uiState.chatTarget == ChatTarget.PC || uiState.isEngineLoaded || isQuickCommand),
        injectRagContext = uiState.injectRagContext,
        lastRagChunkCount = uiState.lastRagChunkCount,
        applyNavBarsPadding = respectSafeDrawingInsets,
        onToggleRag = viewModel::toggleInjectRagContext,
        onPromptChange = viewModel::updatePrompt,
        onMicClick = onMicClick,
        onSend = viewModel::sendPrompt,
        onStop = {
          stopMicImmediate(true)
          viewModel.stopGeneration()
        },
      )
    },
  ) { innerPadding ->
    if (uiState.showOnlineTtsConsentDialog) {
      OnlineVoiceConsentDialog(
        onConfirm = viewModel::confirmEnableOnlineTts,
        onDismiss = viewModel::cancelEnableOnlineTts,
      )
    }
    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(
          brush = Brush.verticalGradient(
            colors = listOf(
              MaterialTheme.colorScheme.background,
              MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
              MaterialTheme.colorScheme.background,
            ),
          ),
        )
        .padding(innerPadding),
      contentAlignment = Alignment.TopCenter,
    ) {
      Column(
        modifier = Modifier
          .fillMaxSize()
          .widthIn(max = 720.dp)
          .verticalScroll(scrollState)
          .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        ScreenHeader(
          transferState = uiState.transferState,
          isNetworkActive = isNetworkActive,
          isPcTarget = uiState.chatTarget == ChatTarget.PC,
        )

        PcAgentSectionCard(
          chatTarget = uiState.chatTarget,
          pcState = uiState.pcState,
          isGenerating = uiState.isGenerating,
          onSelectTarget = viewModel::selectChatTarget,
          onHostChange = viewModel::updatePcHost,
          onTokenDraftChange = viewModel::updatePcTokenDraft,
          onSaveToken = viewModel::savePcToken,
          onClearToken = viewModel::clearPcToken,
          onTestConnection = viewModel::testPcConnection,
        )

        ChatModeSectionCard(
          catalog = uiState.modelCatalog,
          activeMode = uiState.activeMode,
          modeModelAssignments = uiState.modeModelAssignments,
          localModelsById = uiState.localModelsById,
          engineState = uiState.engineState,
          isGenerating = uiState.isGenerating,
          isTransferring = uiState.isTransferring,
          onSelectMode = viewModel::selectChatMode,
          onAssignModel = viewModel::assignModelToCurrentMode,
          onDownloadActiveModel = { viewModel.startOrResumeDownload(false) },
        )

        ModelSectionCard(
          modelSpec = uiState.modelSpec,
          localModel = uiState.localModel,
          availableStorageBytes = uiState.availableStorageBytes,
          transferState = uiState.transferState,
          onStartOrResumeDownload = viewModel::startOrResumeDownload,
          onPauseDownload = viewModel::pauseDownload,
          onImportClick = { documentPickerLauncher.launch(arrayOf("*/*")) },
          onDeleteModel = viewModel::deleteModelFile,
          onDeletePartial = viewModel::deletePartialFile,
          onCancelImport = viewModel::cancelTransfer,
        )

        ModelsFolderCard(
          folderState = uiState.folderState,
          transferState = uiState.transferState,
          isTransferring = uiState.isTransferring,
          onChooseFolder = { folderPickerLauncher.launch(null) },
          onRefreshFolder = viewModel::refreshModelsFolder,
          onImportEntry = viewModel::importFolderModel,
          onCancelImport = viewModel::cancelTransfer,
        )

        BackendSectionCard(
          selectedBackend = uiState.selectedBackend,
          engineState = uiState.engineState,
          canLoadModel = !uiState.localModel.absolutePath.isNullOrBlank() && !uiState.isTransferring,
          onSelectBackend = viewModel::selectBackend,
          onLoadEngine = { viewModel.loadEngine() },
          onUnloadEngine = viewModel::unloadEngine,
          onSwitchToCpu = viewModel::switchToCpuAndLoad,
          allowedBackends = uiState.allowedBackends,
          restrictionNote = uiState.backendRestrictionNote,
        )

        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          val semantic = SovereignTheme.semanticColors
          Surface(
            onClick = { showMetrics = !showMetrics },
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, semantic.borderSubtle),
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(min = 48.dp)
              .testTag("toggle_metrics_button"),
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text = if (showMetrics) {
                  stringResource(R.string.metrics_toggle_hide)
                } else {
                  stringResource(R.string.metrics_toggle_show)
                },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Icon(
                imageVector = if (showMetrics) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (showMetrics) {
                  stringResource(R.string.metrics_toggle_hide)
                } else {
                  stringResource(R.string.metrics_toggle_show)
                },
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
              )
            }
          }

          AnimatedVisibility(visible = showMetrics) {
            MetricsSectionCard(
              metrics = uiState.metrics,
              onCopyReport = {
                val report = viewModel.buildDiagnosticReport()
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Sovereign Shell S Report", report))
                viewModel.notifyMessage(reportCopiedMsg)
              },
            )
          }
        }

        OutputConsoleCard(
          responseText = uiState.responseText,
          isGenerating = uiState.isGenerating,
          wasStopped = uiState.metrics.wasStoppedByUser,
          isQuickAction = uiState.lastResponseFromQuickAction,
          sourceBadge = uiState.lastResponseBadge,
          onClearOutput = viewModel::clearOutput,
        )

        TtsSectionCard(
          ttsState = uiState.ttsState,
          onToggleEnabled = viewModel::setTtsEnabled,
          onSelectVoiceMode = viewModel::requestTtsVoiceMode,
          onRateChange = viewModel::setTtsSpeechRate,
          onPitchChange = viewModel::setTtsPitch,
          onTestVoice = viewModel::testTtsVoice,
          onOpenTtsSettings = viewModel::openTtsSettings,
        )

        SttSectionCard(
          sttState = uiState.sttState,
          onSelectEngine = viewModel::selectSttEngine,
          onToggleAutoSend = viewModel::setAutoSendVoice,
          onDownloadVosk = viewModel::downloadVoskModel,
          onCancelVoskDownload = viewModel::cancelVoskDownload,
          onDeleteVosk = viewModel::deleteVoskModel,
        )

        Spacer(Modifier.height(8.dp))
      }
    }
  }
}

@Composable
private fun ScreenHeader(
  transferState: ModelTransferState,
  isNetworkActive: Boolean,
  isPcTarget: Boolean,
) {
  val semantic = SovereignTheme.semanticColors
  val isLanActive = isNetworkActive || isPcTarget
  val pillColor by animateColorAsState(
    targetValue = if (isLanActive) {
      semantic.warningContainer
    } else {
      MaterialTheme.colorScheme.primaryContainer
    },
    label = "status_pill_bg",
  )
  val pillContentColor by animateColorAsState(
    targetValue = if (isLanActive) {
      semantic.warning
    } else {
      MaterialTheme.colorScheme.primary
    },
    label = "status_pill_fg",
  )

  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(top = 4.dp, bottom = 2.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
      modifier = Modifier.weight(1f),
    ) {
      Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = Modifier.size(40.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = Icons.Outlined.Shield,
            contentDescription = stringResource(R.string.cd_status_shield),
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp),
          )
        }
      }
      Column {
        Text(
          text = stringResource(R.string.app_name),
          style = MaterialTheme.typography.headlineSmall,
          color = MaterialTheme.colorScheme.onBackground,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = stringResource(R.string.stage_badge),
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
        )
      }
    }

    Surface(
      color = pillColor,
      shape = RoundedCornerShape(20.dp),
    ) {
      Row(
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
      ) {
        if (!isLanActive && transferState !is ModelTransferState.Verifying) {
          Icon(
            imageVector = Icons.Rounded.WifiOff,
            contentDescription = null,
            tint = pillContentColor,
            modifier = Modifier.size(13.dp),
          )
        }
        Text(
          text = when {
            transferState is ModelTransferState.Downloading -> stringResource(R.string.status_network_download)
            transferState is ModelTransferState.Verifying -> stringResource(R.string.status_verifying)
            transferState is ModelTransferState.Importing -> stringResource(R.string.status_importing)
            isPcTarget -> stringResource(R.string.status_pc_mode)
            else -> stringResource(R.string.status_offline)
          },
          style = MaterialTheme.typography.labelSmall,
          color = pillContentColor,
          maxLines = 1,
        )
      }
    }
  }
}

@Composable
private fun OutputConsoleCard(
  responseText: String,
  isGenerating: Boolean,
  wasStopped: Boolean,
  isQuickAction: Boolean,
  sourceBadge: String?,
  onClearOutput: () -> Unit,
) {
  val semantic = SovereignTheme.semanticColors

  Surface(
    modifier = Modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.large,
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, semantic.borderSubtle),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(
            text = stringResource(R.string.section_output_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
          when {
            isGenerating -> OutputBadge(
              text = sourceBadge ?: stringResource(R.string.output_generating_badge),
              color = MaterialTheme.colorScheme.primary,
              container = MaterialTheme.colorScheme.primaryContainer,
              showDot = true,
            )
            isQuickAction && responseText.isNotEmpty() -> OutputBadge(
              text = stringResource(R.string.output_quick_action_badge),
              color = MaterialTheme.colorScheme.primary,
              container = MaterialTheme.colorScheme.primaryContainer,
            )
            wasStopped -> OutputBadge(
              text = stringResource(R.string.output_stopped_badge),
              color = semantic.warning,
              container = semantic.warningContainer,
            )
            !sourceBadge.isNullOrBlank() && responseText.isNotEmpty() -> OutputBadge(
              text = sourceBadge,
              color = MaterialTheme.colorScheme.secondary,
              container = MaterialTheme.colorScheme.secondaryContainer,
            )
            responseText.isNotEmpty() -> OutputBadge(
              text = stringResource(R.string.output_done_badge),
              color = MaterialTheme.colorScheme.secondary,
              container = MaterialTheme.colorScheme.secondaryContainer,
            )
          }
        }

        if (responseText.isNotEmpty() && !isGenerating) {
          IconButton(
            onClick = onClearOutput,
            modifier = Modifier.testTag("clear_output_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.ClearAll,
              contentDescription = stringResource(R.string.cd_clear_output_icon),
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(20.dp),
            )
          }
        }
      }

      Surface(
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(min = 128.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.background,
        border = BorderStroke(1.dp, semantic.borderSubtle),
      ) {
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .padding(14.dp),
        ) {
          if (responseText.isEmpty() && !isGenerating) {
            Text(
              text = stringResource(R.string.output_placeholder),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          } else {
            SelectionContainer {
              Text(
                text = responseText,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.testTag("response_output_text"),
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun OutputBadge(
  text: String,
  color: androidx.compose.ui.graphics.Color,
  container: androidx.compose.ui.graphics.Color,
  showDot: Boolean = false,
) {
  Surface(
    color = container,
    shape = RoundedCornerShape(6.dp),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
      if (showDot) {
        Box(
          modifier = Modifier
            .size(6.dp)
            .clip(CircleShape)
            .background(color),
        )
      }
      Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        maxLines = 1,
      )
    }
  }
}

@Composable
private fun OnlineVoiceConsentDialog(
  onConfirm: () -> Unit,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Text(
        text = stringResource(R.string.tts_online_consent_title),
        style = MaterialTheme.typography.titleMedium,
      )
    },
    text = {
      Text(
        text = stringResource(R.string.tts_online_consent_message),
        style = MaterialTheme.typography.bodyMedium,
      )
    },
    confirmButton = {
      Button(
        onClick = onConfirm,
        modifier = Modifier
          .height(48.dp)
          .testTag("confirm_online_tts_button"),
      ) {
        Text(text = stringResource(R.string.btn_enable_online_tts))
      }
    },
    dismissButton = {
      TextButton(
        onClick = onDismiss,
        modifier = Modifier
          .height(48.dp)
          .testTag("cancel_online_tts_button"),
      ) {
        Text(text = stringResource(R.string.btn_cancel_online_tts))
      }
    },
  )
}

@Composable
private fun PromptComposerBar(
  promptText: String,
  isGenerating: Boolean,
  isSpeaking: Boolean,
  isListening: Boolean,
  isOnlineVoiceMode: Boolean,
  canSend: Boolean,
  injectRagContext: Boolean,
  lastRagChunkCount: Int,
  applyNavBarsPadding: Boolean,
  onToggleRag: () -> Unit,
  onPromptChange: (String) -> Unit,
  onMicClick: () -> Unit,
  onSend: () -> Unit,
  onStop: () -> Unit,
) {
  val semantic = SovereignTheme.semanticColors

  Surface(
    modifier = Modifier
      .fillMaxWidth()
      .imePadding(),
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, semantic.borderSubtle),
    tonalElevation = 2.dp,
  ) {
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .let { if (applyNavBarsPadding) it.navigationBarsPadding() else it },
      contentAlignment = Alignment.Center,
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .widthIn(max = 720.dp)
          .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          FilterChip(
            selected = injectRagContext,
            onClick = onToggleRag,
            enabled = !isGenerating,
            label = {
              Text(
                text = if (injectRagContext && lastRagChunkCount > 0) {
                  "${stringResource(R.string.toggle_rag_context)} · $lastRagChunkCount"
                } else {
                  stringResource(R.string.toggle_rag_context)
                },
                style = MaterialTheme.typography.labelSmall,
              )
            },
            modifier = Modifier.testTag("toggle_rag_chip"),
          )

          if (isOnlineVoiceMode) {
            Surface(
              color = semantic.warningContainer,
              shape = RoundedCornerShape(8.dp),
              border = BorderStroke(1.dp, semantic.warning.copy(alpha = 0.5f)),
              modifier = Modifier.testTag("online_voice_chat_badge"),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Cloud,
                  contentDescription = stringResource(R.string.cd_online_voice_badge),
                  tint = semantic.warning,
                  modifier = Modifier.size(14.dp),
                )
                Text(
                  text = stringResource(R.string.tts_online_badge),
                  style = MaterialTheme.typography.labelSmall,
                  color = semantic.warning,
                  maxLines = 1,
                )
              }
            }
          }
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedTextField(
            value = promptText,
            onValueChange = onPromptChange,
            placeholder = {
              Text(
                text = if (isListening) {
                  stringResource(R.string.stt_status_listening)
                } else {
                  stringResource(R.string.prompt_placeholder)
                },
                style = MaterialTheme.typography.bodyMedium,
              )
            },
            maxLines = 4,
            modifier = Modifier
              .weight(1f)
              .testTag("prompt_input"),
            shape = MaterialTheme.shapes.medium,
            colors = OutlinedTextFieldDefaults.colors(
              focusedBorderColor = MaterialTheme.colorScheme.primary,
              unfocusedBorderColor = MaterialTheme.colorScheme.outline,
              focusedContainerColor = MaterialTheme.colorScheme.background,
              unfocusedContainerColor = MaterialTheme.colorScheme.background,
            ),
          )

          Surface(
            onClick = onMicClick,
            shape = RoundedCornerShape(12.dp),
            color = if (isListening) {
              MaterialTheme.colorScheme.errorContainer
            } else {
              MaterialTheme.colorScheme.primaryContainer
            },
            border = BorderStroke(
              1.dp,
              if (isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
            ),
            modifier = Modifier
              .size(48.dp)
              .testTag("mic_button"),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector = Icons.Rounded.Mic,
                contentDescription = stringResource(R.string.cd_mic_icon),
                tint = if (isListening) {
                  MaterialTheme.colorScheme.error
                } else {
                  MaterialTheme.colorScheme.primary
                },
                modifier = Modifier.size(22.dp),
              )
            }
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Button(
            onClick = onSend,
            enabled = canSend && promptText.isNotBlank(),
            modifier = Modifier
              .weight(1f)
              .height(48.dp)
              .testTag("send_button"),
            shape = MaterialTheme.shapes.medium,
            contentPadding = PaddingValues(horizontal = 16.dp),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.Send,
              contentDescription = stringResource(R.string.cd_send_icon),
              modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
              text = stringResource(R.string.btn_send),
              maxLines = 1,
            )
          }

          // Stop button is always visible and stops generation, TTS speech, and microphone capture.
          Button(
            onClick = onStop,
            enabled = isGenerating || isSpeaking || isListening,
            colors = ButtonDefaults.buttonColors(
              containerColor = MaterialTheme.colorScheme.error,
              contentColor = MaterialTheme.colorScheme.onError,
              disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
              disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
            modifier = Modifier
              .height(48.dp)
              .widthIn(min = 112.dp)
              .testTag("stop_button"),
            shape = MaterialTheme.shapes.medium,
            contentPadding = PaddingValues(horizontal = 16.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.Stop,
              contentDescription = stringResource(R.string.cd_stop_icon),
              modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
              text = stringResource(R.string.btn_stop),
              maxLines = 1,
            )
          }
        }
      }
    }
  }
}
