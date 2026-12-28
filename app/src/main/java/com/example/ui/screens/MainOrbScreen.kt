package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.AnchoredDraggableDefaults
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.anchoredDraggable
import androidx.compose.foundation.gestures.animateTo
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.actions.VoiceCommandInterceptor
import com.example.audio.VoskAudioRecorder
import com.example.model.ChatTarget
import com.example.model.EngineState
import com.example.model.SttEngine
import com.example.ui.BenchmarkUiState
import com.example.ui.BenchmarkViewModel
import com.example.ui.components.CognitiveOrb
import com.example.ui.components.CoreState
import com.example.ui.components.DeviceTelemetrySnapshot
import com.example.ui.components.ModePopoverOverlay
import com.example.ui.components.OrbChatHistoryList
import com.example.ui.components.OrbChatMessage
import com.example.ui.components.OrbDialogTelemetryHeader
import com.example.ui.components.OrbQuickModelDialog
import com.example.ui.components.normalizeRmsToAudioLevel
import com.example.ui.components.obsidianBevel
import com.example.ui.components.obsidianSheetBevel
import com.example.ui.components.readDeviceTelemetrySnapshot
import com.example.ui.components.readTextDocumentFromUri
import com.example.ui.components.resolveCoreState
import com.example.ui.theme.AmberWarmup
import com.example.ui.theme.BioluminescentCyan
import com.example.ui.theme.CrimsonOffline
import com.example.ui.theme.EmeraldReady
import com.example.ui.theme.OledBlack
import com.example.ui.theme.SlateInactive
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class DialogSheetAnchor {
    COLLAPSED,
    EXPANDED,
}

@Composable
fun MainOrbScreen(
    viewModel: BenchmarkViewModel,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    voiceInputEnabled: Boolean = true,
    onAttachRagFile: (fileName: String, content: String) -> Unit = { _, _ -> },
    onPlusClick: () -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    var showQuickModelDialog by rememberSaveable { mutableStateOf(false) }
    var isPlusRotated by rememberSaveable { mutableStateOf(false) }
    var telemetrySnapshot by remember { mutableStateOf(DeviceTelemetrySnapshot()) }

    // UI-side conversation log synced cleanly with BenchmarkViewModel without modifying VM internals
    val chatMessages = remember { mutableStateListOf<OrbChatMessage>() }
    var nextMsgId by remember { mutableLongStateOf(1L) }
    var lastObservedResponse by remember { mutableStateOf("") }
    var lastObservedGenerating by remember { mutableStateOf(false) }
    var activeAssistantMsgId by remember { mutableStateOf<Long?>(null) }

    val recordUserMessageAndSend: (String) -> Unit = { explicitText ->
        val trimmed = explicitText.trim()
        if (trimmed.isNotEmpty()) {
            chatMessages.add(OrbChatMessage(id = nextMsgId++, isUser = true, text = trimmed))
            activeAssistantMsgId = null
            lastObservedResponse = ""
            viewModel.updatePrompt(trimmed)
            viewModel.sendPrompt()
        }
    }

    // Track voice auto-sends or quick action responses triggered by BenchmarkViewModel
    LaunchedEffect(
        uiState.responseText,
        uiState.isGenerating,
        uiState.lastResponseFromQuickAction,
        uiState.lastResponseBadge,
    ) {
        val currentText = uiState.responseText
        val generating = uiState.isGenerating
        val caption = buildMetricCaption(uiState)

        val responseStarted = currentText != lastObservedResponse && currentText.isNotEmpty()
        val generationStarted = generating && !lastObservedGenerating

        if (generationStarted && activeAssistantMsgId == null) {
            val id = nextMsgId++
            chatMessages.add(
                OrbChatMessage(
                    id = id,
                    isUser = false,
                    text = currentText,
                    metricCaption = null,
                    isStreaming = true,
                ),
            )
            activeAssistantMsgId = id
        } else if (responseStarted || (generating && activeAssistantMsgId != null)) {
            val targetId = activeAssistantMsgId
            if (targetId != null) {
                val idx = chatMessages.indexOfFirst { it.id == targetId }
                if (idx >= 0) {
                    chatMessages[idx] = chatMessages[idx].copy(
                        text = currentText,
                        metricCaption = if (generating) null else caption,
                        isStreaming = generating,
                    )
                }
            } else {
                val id = nextMsgId++
                chatMessages.add(
                    OrbChatMessage(
                        id = id,
                        isUser = false,
                        text = currentText,
                        metricCaption = if (generating) null else caption,
                        isStreaming = generating,
                    ),
                )
                activeAssistantMsgId = if (generating) id else null
            }
        } else if (!generating && lastObservedGenerating && activeAssistantMsgId != null) {
            val idx = chatMessages.indexOfFirst { it.id == activeAssistantMsgId }
            if (idx >= 0) {
                chatMessages[idx] = chatMessages[idx].copy(
                    text = currentText.ifEmpty { chatMessages[idx].text },
                    metricCaption = caption,
                    isStreaming = false,
                )
            }
            activeAssistantMsgId = null
        }

        lastObservedResponse = currentText
        lastObservedGenerating = generating
    }

    // Voice input setup (identical Vosk + Android SpeechRecognizer flow as BenchmarkScreen)
    val micDeniedMsg = stringResource(R.string.msg_mic_permission_denied)
    val androidSttUnavailableMsg = stringResource(R.string.msg_android_stt_unavailable)
    val voskRecorderFailedMsg = stringResource(R.string.msg_vosk_recorder_failed)
    val activeMicSessionId = remember { AtomicLong(0L) }

    val speechRecognizer = remember {
        if (SpeechRecognizer.isRecognitionAvailable(context)) {
            SpeechRecognizer.createSpeechRecognizer(context)
        } else {
            null
        }
    }

    val voskRecorder = remember {
        VoskAudioRecorder(
            scope = scope,
            onRmsChanged = { rmsDb -> viewModel.updateVoiceRms(rmsDb) },
            onFinished = { sid, spoken ->
                if (spoken.isNotBlank() && uiState.sttState.autoSendVoice) {
                    chatMessages.add(OrbChatMessage(id = nextMsgId++, isUser = true, text = spoken.trim()))
                    activeAssistantMsgId = null
                }
                viewModel.completeVoiceSession(sid, spoken)
            },
        )
    }

    val stopMicImmediate: (Boolean) -> Unit = remember(speechRecognizer, voskRecorder, activeMicSessionId) {
        { discard ->
            if (discard) viewModel.cancelVoiceSession(activeMicSessionId.get())
            if (voskRecorder.isActive) voskRecorder.stop(discard = discard)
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
                viewModel.setListening(false)
            }
            override fun onError(error: Int) {
                viewModel.cancelVoiceSession(activeMicSessionId.get())
                if (error != SpeechRecognizer.ERROR_CLIENT && error != SpeechRecognizer.ERROR_NO_MATCH) {
                    viewModel.notifyMessage(context.getString(R.string.msg_android_stt_error, error))
                }
            }
            override fun onResults(results: Bundle?) {
                val spokenText = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim().orEmpty()
                if (spokenText.isNotEmpty() && uiState.sttState.autoSendVoice) {
                    chatMessages.add(OrbChatMessage(id = nextMsgId++, isUser = true, text = spokenText))
                    activeAssistantMsgId = null
                }
                viewModel.completeVoiceSession(activeMicSessionId.get(), spokenText)
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        }
        speechRecognizer?.setRecognitionListener(listener)
        onDispose { speechRecognizer?.destroy() }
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
        val sid = viewModel.beginVoiceSession()
        activeMicSessionId.set(sid)
        if (uiState.sttState.selectedEngine == SttEngine.VOSK_OFFLINE) {
            scope.launch {
                val ready = viewModel.ensureVoskReadyForVoiceInput()
                if (!viewModel.isVoiceSessionActive(sid)) return@launch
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
        if (granted) startSelectedStt() else viewModel.notifyMessage(micDeniedMsg)
    }

    val ragFilePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val loaded = readTextDocumentFromUri(context, uri)
            if (loaded != null) {
                onAttachRagFile(loaded.first, loaded.second)
            } else {
                viewModel.notifyMessage("Не удалось прочитать текстовый файл.")
            }
        }
    }

    val onMicClick: () -> Unit = {
        if (!voiceInputEnabled) {
            viewModel.notifyMessage("Голосовой ввод отключён в настройках.")
        } else if (uiState.sttState.isListening) {
            stopMicImmediate(false)
        } else {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) startSelectedStt() else recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(uiState.transientMessage) {
        val msg = uiState.transientMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeTransientMessage()
        }
    }

    // AnchoredDraggable state controlling the expandable dialog sheet
    val density = LocalDensity.current
    val sheetState = remember {
        AnchoredDraggableState(initialValue = DialogSheetAnchor.COLLAPSED)
    }
    val flingBehavior = AnchoredDraggableDefaults.flingBehavior(
        state = sheetState,
        positionalThreshold = { totalDistance -> totalDistance * 0.35f },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
    )

    BackHandler(enabled = isPlusRotated) {
        isPlusRotated = false
    }

    BackHandler(enabled = !isPlusRotated && sheetState.currentValue == DialogSheetAnchor.EXPANDED) {
        scope.launch { sheetState.animateTo(DialogSheetAnchor.COLLAPSED) }
    }

    // Online TTS consent dialog preserved from BenchmarkScreen
    if (uiState.showOnlineTtsConsentDialog) {
        AlertDialog(
            onDismissRequest = viewModel::cancelEnableOnlineTts,
            containerColor = Color(0xFF0E131B),
            title = { Text(stringResource(R.string.tts_online_consent_title), color = TextPrimary) },
            text = { Text(stringResource(R.string.tts_online_consent_message), color = TextSecondary) },
            confirmButton = {
                Button(
                    onClick = viewModel::confirmEnableOnlineTts,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("confirm_online_tts_button"),
                ) {
                    Text(stringResource(R.string.btn_enable_online_tts))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = viewModel::cancelEnableOnlineTts,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("cancel_online_tts_button"),
                ) {
                    Text(stringResource(R.string.btn_cancel_online_tts), color = TextSecondary)
                }
            },
        )
    }

    if (showQuickModelDialog) {
        OrbQuickModelDialog(
            uiState = uiState,
            onDismiss = { showQuickModelDialog = false },
            onSelectMode = viewModel::selectChatMode,
            onAssignModel = viewModel::assignModelToCurrentMode,
            onSelectBackend = viewModel::selectBackend,
            onLoadEngine = { viewModel.loadEngine() },
            onUnloadEngine = viewModel::unloadEngine,
            onDownloadActiveModel = { viewModel.startOrResumeDownload(false) },
            onSelectTarget = viewModel::selectChatTarget,
            onOpenSettings = onOpenSettings,
        )
    }

    val coreState = resolveCoreState(uiState)
    val audioLevel = normalizeRmsToAudioLevel(uiState.sttState.voiceRmsDb)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(OledBlack)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val totalHeightPx = with(density) { maxHeight.toPx() }
            val topBarReservePx = with(density) { 56.dp.toPx() }
            val collapsedVisiblePx = with(density) { 94.dp.toPx() }
            val expandedOffsetPx = topBarReservePx
            val collapsedOffsetPx = (totalHeightPx - collapsedVisiblePx).coerceAtLeast(expandedOffsetPx + 1f)
            val travelRangePx = (collapsedOffsetPx - expandedOffsetPx).coerceAtLeast(1f)

            SideEffect {
                sheetState.updateAnchors(
                    DraggableAnchors {
                        DialogSheetAnchor.EXPANDED at expandedOffsetPx
                        DialogSheetAnchor.COLLAPSED at collapsedOffsetPx
                    },
                )
            }

            val expandProgress by remember(expandedOffsetPx, travelRangePx) {
                derivedStateOf {
                    val current = sheetState.offset
                    if (current.isNaN()) {
                        if (sheetState.currentValue == DialogSheetAnchor.EXPANDED) 1f else 0f
                    } else {
                        ((collapsedOffsetPx - current) / travelRangePx).coerceIn(0f, 1f)
                    }
                }
            }

            // Poll RAM & SoC/battery temperature ONLY while the sheet is meaningfully open
            LaunchedEffect(expandProgress > 0.35f) {
                if (expandProgress > 0.35f) {
                    while (true) {
                        telemetrySnapshot = readDeviceTelemetrySnapshot(context)
                        delay(2000L)
                    }
                }
            }

            // Auto-scroll to latest message when sheet is open and messages arrive
            LaunchedEffect(chatMessages.size, uiState.responseText.length) {
                if (chatMessages.isNotEmpty() && expandProgress > 0.5f) {
                    val last = chatMessages.lastIndex
                    if (listState.firstVisibleItemIndex >= (last - 2).coerceAtLeast(0)) {
                        listState.scrollToItem(last)
                    }
                }
            }

            // 1. Top Bar: Centered status capsule + Right Settings button
            OrbTopBar(
                uiState = uiState,
                onStatusPillClick = { showQuickModelDialog = true },
                onSettingsClick = onOpenSettings,
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter),
            )

            // 2. Center CognitiveOrb — ZERO-LAG AUTO-PAUSE:
            // Completely omitted from composition when expandProgress > 0.7f so 100% GPU is freed!
            if (expandProgress <= 0.7f) {
                val orbAlpha = (1f - (expandProgress / 0.7f)).coerceIn(0f, 1f)
                val orbShiftDp = (-26f * expandProgress).dp
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .offset(y = orbShiftDp - 14.dp)
                        .graphicsLayer { alpha = orbAlpha },
                    contentAlignment = Alignment.Center,
                ) {
                    CognitiveOrb(
                        state = coreState,
                        audioLevel = audioLevel,
                    )
                }
            }

            // 3. Expandable Dialog Sheet + Pinned Bottom Input Dock
            val sheetOffsetY = sheetState.offset.let {
                if (it.isNaN()) collapsedOffsetPx else it.coerceIn(expandedOffsetPx, collapsedOffsetPx)
            }
            val sheetModifier = if (expandProgress > 0.08f) {
                Modifier.obsidianSheetBevel(topCornerRadius = 24.dp)
            } else {
                Modifier
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .offset { IntOffset(0, sheetOffsetY.roundToInt()) }
                    .then(sheetModifier)
                    .imePadding(),
            ) {
                // Drag Handle (28.dp x 3.dp, alpha = 0.25f) — tap toggles expand/collapse
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .anchoredDraggable(
                            state = sheetState,
                            orientation = Orientation.Vertical,
                            flingBehavior = flingBehavior,
                        )
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            scope.launch {
                                val next = if (sheetState.currentValue == DialogSheetAnchor.EXPANDED) {
                                    DialogSheetAnchor.COLLAPSED
                                } else {
                                    DialogSheetAnchor.EXPANDED
                                }
                                sheetState.animateTo(next)
                            }
                        }
                        .padding(top = 10.dp, bottom = 6.dp)
                        .testTag("sheet_drag_handle"),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 28.dp, height = 3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color.White.copy(alpha = 0.25f)),
                    )
                }

                // Expanded Sheet Header + LazyColumn History
                if (expandProgress > 0.05f) {
                    OrbDialogTelemetryHeader(
                        telemetryLine = formatTelemetryLine(uiState, telemetrySnapshot),
                        onCollapseClick = {
                            scope.launch { sheetState.animateTo(DialogSheetAnchor.COLLAPSED) }
                        },
                        modifier = Modifier
                            .graphicsLayer { alpha = expandProgress }
                            .anchoredDraggable(
                                state = sheetState,
                                orientation = Orientation.Vertical,
                                flingBehavior = flingBehavior,
                            ),
                    )

                    OrbChatHistoryList(
                        messages = chatMessages,
                        listState = listState,
                        modifier = Modifier
                            .weight(1f)
                            .graphicsLayer { alpha = expandProgress },
                    )
                }

                // Bottom Input Dock (single floating capsule in collapsed state, pinned at bottom when expanded)
                val isQuickCommand = remember(uiState.promptText) {
                    VoiceCommandInterceptor.parse(uiState.promptText) != null
                }
                val canSend = !uiState.isGenerating &&
                    (uiState.chatTarget == ChatTarget.PC || uiState.isEngineLoaded || isQuickCommand)

                BottomInputDock(
                    promptText = uiState.promptText,
                    isListening = uiState.sttState.isListening,
                    isGenerating = uiState.isGenerating,
                    isSpeaking = uiState.ttsState.isSpeaking,
                    ttsEnabled = uiState.ttsState.enabled,
                    canSend = canSend,
                    isPlusRotated = isPlusRotated,
                    onPlusClick = {
                        isPlusRotated = !isPlusRotated
                        onPlusClick()
                    },
                    onPromptChange = viewModel::updatePrompt,
                    onToggleTts = { viewModel.setTtsEnabled(!uiState.ttsState.enabled) },
                    onMicClick = onMicClick,
                    onSend = {
                        val text = uiState.promptText.trim()
                        if (text.isNotEmpty()) {
                            recordUserMessageAndSend(text)
                            scope.launch { sheetState.animateTo(DialogSheetAnchor.EXPANDED) }
                        }
                    },
                    onStop = {
                        stopMicImmediate(true)
                        viewModel.stopGeneration()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = 14.dp,
                            end = 14.dp,
                            top = if (expandProgress > 0.05f) 4.dp else 0.dp,
                            bottom = 14.dp,
                        ),
                )
            }

            // Stage 3: Floating '+' Mode & Target Popover rendered above BottomInputDock (no blur)
            ModePopoverOverlay(
                visible = isPlusRotated,
                activeMode = uiState.activeMode,
                chatTarget = uiState.chatTarget,
                isGenerating = uiState.isGenerating,
                isTransferring = uiState.isTransferring,
                onSelectMode = viewModel::selectChatMode,
                onSelectTarget = viewModel::selectChatTarget,
                onAttachFileClick = {
                    ragFilePickerLauncher.launch(
                        arrayOf("text/*", "application/json", "application/xml"),
                    )
                },
                onDismiss = { isPlusRotated = false },
                modifier = Modifier.fillMaxSize(),
            )

            // Snackbars rendered above collapsed dock
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 96.dp, start = 16.dp, end = 16.dp),
            )
        }
    }
}

@Composable
private fun OrbTopBar(
    uiState: BenchmarkUiState,
    onStatusPillClick: () -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dotColor = when {
        uiState.engineState is EngineState.Loading ||
            uiState.engineState is EngineState.Generating ||
            uiState.pcState.isStreaming -> AmberWarmup
        uiState.engineState is EngineState.Error -> CrimsonOffline
        uiState.chatTarget == ChatTarget.PC -> if (uiState.pcState.isReachable == true) EmeraldReady else AmberWarmup
        uiState.isEngineLoaded -> EmeraldReady
        else -> SlateInactive
    }

    val statusText = when {
        uiState.engineState is EngineState.Loading -> "Прогрев…"
        uiState.chatTarget == ChatTarget.PC -> "PC Agent • LAN"
        else -> {
            val shortName = formatShortModelName(uiState.modelSpec.displayName)
            "$shortName • ${uiState.selectedBackend.label}"
        }
    }

    Box(
        modifier = modifier
            .height(52.dp)
            .padding(horizontal = 8.dp),
    ) {
        // Centered compact status capsule (height = 32.dp, minimum 48.dp touch target)
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .minimumInteractiveComponentSize()
                .height(32.dp)
                .obsidianBevel(cornerRadius = 16.dp)
                .clickable(onClick = onStatusPillClick)
                .padding(horizontal = 14.dp)
                .testTag("top_status_pill"),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = TextPrimary.copy(alpha = 0.92f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Top-right Settings icon (alpha = 0.65f, 48.dp touch target)
        IconButton(
            onClick = onSettingsClick,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .testTag("top_settings_button"),
        ) {
            Icon(
                imageVector = Icons.Rounded.Settings,
                contentDescription = "Настройки",
                tint = TextPrimary,
                modifier = Modifier
                    .size(22.dp)
                    .alpha(0.65f),
            )
        }
    }
}

@Composable
private fun BottomInputDock(
    promptText: String,
    isListening: Boolean,
    isGenerating: Boolean,
    isSpeaking: Boolean,
    ttsEnabled: Boolean,
    canSend: Boolean,
    isPlusRotated: Boolean,
    onPlusClick: () -> Unit,
    onPromptChange: (String) -> Unit,
    onToggleTts: () -> Unit,
    onMicClick: () -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val plusRotation by animateFloatAsState(
        targetValue = if (isPlusRotated) 45f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "plus_rotation",
    )

    val actionMode = when {
        isGenerating || isSpeaking || isListening -> DockActionMode.STOP
        promptText.isNotBlank() -> DockActionMode.SEND
        else -> DockActionMode.MIC
    }

    Row(
        modifier = modifier
            .heightIn(min = 56.dp)
            .obsidianBevel(cornerRadius = 28.dp)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Left: '+' button (rotates 45° smoothly; Stage 3 popover callback)
        IconButton(
            onClick = onPlusClick,
            modifier = Modifier.testTag("dock_plus_button"),
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = "Режимы и вложения",
                tint = if (isPlusRotated) BioluminescentCyan else TextSecondary,
                modifier = Modifier
                    .size(22.dp)
                    .rotate(plusRotation),
            )
        }

        // Center: BasicTextField with IME support and Russian placeholder
        Box(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 8.dp, horizontal = 2.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (promptText.isEmpty()) {
                Text(
                    text = if (isListening) "Слушаю…" else "Спросите или введите команду...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isListening) BioluminescentCyan.copy(alpha = 0.85f) else TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = promptText,
                onValueChange = onPromptChange,
                textStyle = TextStyle(
                    fontFamily = MaterialTheme.typography.bodyMedium.fontFamily,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = TextPrimary,
                ),
                cursorBrush = SolidColor(BioluminescentCyan),
                maxLines = 4,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = {
                        if (canSend && promptText.isNotBlank()) onSend()
                    },
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("orb_prompt_input"),
            )
        }

        // Right: Instant TTS Mute/Unmute toggle
        IconButton(
            onClick = onToggleTts,
            modifier = Modifier.testTag("dock_tts_toggle_button"),
        ) {
            Icon(
                imageVector = if (ttsEnabled) {
                    Icons.AutoMirrored.Rounded.VolumeUp
                } else {
                    Icons.AutoMirrored.Rounded.VolumeOff
                },
                contentDescription = if (ttsEnabled) "Выключить озвучку" else "Включить озвучку",
                tint = if (ttsEnabled) TextPrimary.copy(alpha = 0.88f) else TextMuted,
                modifier = Modifier.size(20.dp),
            )
        }

        // Right: Mic -> Send -> Stop animated action button
        AnimatedContent(
            targetState = actionMode,
            transitionSpec = {
                (fadeIn(tween(140)) + scaleIn(initialScale = 0.82f)) togetherWith
                    (fadeOut(tween(120)) + scaleOut(targetScale = 0.82f))
            },
            label = "dock_action_icon",
        ) { mode ->
            when (mode) {
                DockActionMode.STOP -> IconButton(
                    onClick = onStop,
                    modifier = Modifier.testTag("dock_stop_button"),
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(CrimsonOffline.copy(alpha = 0.20f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = "Стоп",
                            tint = CrimsonOffline,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                DockActionMode.SEND -> IconButton(
                    onClick = onSend,
                    enabled = canSend,
                    modifier = Modifier.testTag("dock_send_button"),
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(
                                if (canSend) BioluminescentCyan.copy(alpha = 0.20f) else Color.Transparent,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = "Отправить",
                            tint = if (canSend) BioluminescentCyan else TextMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                DockActionMode.MIC -> IconButton(
                    onClick = onMicClick,
                    modifier = Modifier.testTag("dock_mic_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = "Голосовой ввод",
                        tint = BioluminescentCyan.copy(alpha = 0.88f),
                        modifier = Modifier.size(21.dp),
                    )
                }
            }
        }
    }
}

private enum class DockActionMode {
    MIC,
    SEND,
    STOP,
}

private fun formatShortModelName(displayName: String): String {
    return displayName
        .replace(" IT", "", ignoreCase = true)
        .replace(" 0.8B", "", ignoreCase = true)
        .trim()
}

private fun formatTelemetryLine(
    uiState: BenchmarkUiState,
    snapshot: DeviceTelemetrySnapshot,
): String {
    val metrics = uiState.metrics
    val speedStr = computeTokensPerSecond(metrics.responseCharCount, metrics.totalGenerationMs)
        ?.let { String.format(Locale.US, "%.0f t/s", it) }
        ?: "— t/s"

    val usedTok = (metrics.promptCharCount + metrics.responseCharCount) / 4
    val limitTok = metrics.maxOutputToken ?: uiState.activeMode.generationConfig.maxOutputToken
    val ctxStr = "CTX $usedTok/$limitTok"

    val ramStr = if (snapshot.usedRamGb != null && snapshot.totalRamGb != null) {
        String.format(Locale.US, "RAM %.1f/%.1fG", snapshot.usedRamGb, snapshot.totalRamGb)
    } else {
        "RAM —"
    }

    val tempStr = snapshot.tempCelsius?.let {
        String.format(Locale.US, "%.1f°C", it)
    } ?: "—°C"

    return "$speedStr • $ctxStr • $ramStr • $tempStr"
}

private fun buildMetricCaption(uiState: BenchmarkUiState): String {
    if (uiState.lastResponseFromQuickAction) {
        return "Без модели"
    }
    val metrics = uiState.metrics
    val tps = computeTokensPerSecond(metrics.responseCharCount, metrics.totalGenerationMs)
        ?.let { String.format(Locale.US, "%.0f t/s", it) }
    val backend = uiState.lastResponseBadge ?: metrics.actualBackend ?: uiState.selectedBackend.label
    return listOfNotNull(tps, backend).joinToString(" • ")
}

private fun computeTokensPerSecond(responseChars: Int, totalMs: Long?): Double? {
    if (totalMs == null || totalMs <= 0L || responseChars <= 0) return null
    val estTokens = responseChars / 4.0
    return estTokens / (totalMs / 1000.0)
}
