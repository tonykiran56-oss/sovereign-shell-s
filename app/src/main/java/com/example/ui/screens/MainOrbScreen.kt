package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.actions.VoiceCommandInterceptor
import com.example.audio.VoskAudioRecorder
import com.example.model.BatteryTempHelper
import com.example.model.ChatMode
import com.example.model.ChatTarget
import com.example.model.EngineState
import com.example.actions.PendingToolConfirmation
import com.example.model.PendingAttachment
import com.example.model.SttEngine
import com.example.ui.BenchmarkUiState
import com.example.ui.BenchmarkViewModel
import com.example.ui.components.CognitiveOrb
import com.example.ui.components.OrbDialogSheet
import com.example.ui.components.OrbQuickModelDialog
import com.example.ui.components.formatMarkdownForDisplay
import com.example.ui.components.normalizeRmsToAudioLevel
import com.example.ui.components.obsidianBevel
import com.example.ui.components.resolveCoreState
import com.example.ui.theme.AmberWarmup
import com.example.ui.theme.BioluminescentCyan
import com.example.ui.theme.CrimsonOffline
import com.example.ui.theme.EmeraldReady
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurface90
import com.example.ui.theme.OledBlack
import com.example.ui.theme.SlateInactive
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TitaniumBorder
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.launch

/**
 * Stage R1 main screen:
 * - Pure #000000 OLED canvas, #0E131B (90%) surfaces, 1.dp bevel, #2CE6FF accent
 * - Top status capsule `model • LiteRT` (green ready, amber loading, gray unloaded) + Settings icon
 * - Prominent OFF-GRID (green ONLY when Phone + Offline TTS), Online Voice & PC badges
 * - Lifecycle-aware 220.dp CognitiveOrb driven strictly by real engine/STT/TTS state
 * - Quiet response snippet when active (R2 swipe sheet comes next)
 * - Bottom capsule: `+` (real modes/Memory only — zero 1.1 placeholders), input, TTS toggle, Mic/Send/Stop
 */
@Composable
fun MainOrbScreen(
    viewModel: BenchmarkViewModel,
    onOpenSettings: () -> Unit,
    onOpenMemory: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenModelsSettings: () -> Unit = onOpenSettings,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var showModelDialog by rememberSaveable { mutableStateOf(false) }
    var showPlusMenu by rememberSaveable { mutableStateOf(false) }

    // Voice input wiring (Vosk + Android SpeechRecognizer, identical to BenchmarkScreen)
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
            onFinished = { sid, spoken -> viewModel.completeVoiceSession(sid, spoken) },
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

    // Zero-permission Photo Picker (Android Photo Picker / system fallback) and SAF OpenDocument
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) viewModel.attachPhoto(uri)
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.attachTextFile(uri)
    }

    val onMicClick: () -> Unit = {
        if (uiState.sttState.isListening) {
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

    if (uiState.showOnlineTtsConsentDialog) {
        AlertDialog(
            onDismissRequest = viewModel::cancelEnableOnlineTts,
            containerColor = ObsidianSurface,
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

    if (showModelDialog) {
        OrbQuickModelDialog(
            uiState = uiState,
            onDismiss = { showModelDialog = false },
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
    val isOffGridStrict = uiState.chatTarget == ChatTarget.PHONE && !uiState.ttsState.isOnlineVoiceMode
    val modelShortLabel = remember(uiState.modelSpec.displayName) {
        shortModelLabel(uiState.modelSpec.displayName)
    }

    // Stage R2 swipeable dialog sheet progress: 0f = closed, 1f = fully open
    val sheetProgress = remember { Animatable(0f) }
    val isSheetVisible = sheetProgress.value > 0.005f
    var batteryTempCelsius by remember { mutableStateOf<Float?>(null) }

    val openSheet: () -> Unit = {
        batteryTempCelsius = BatteryTempHelper.readBatteryTempCelsius(context)
        scope.launch {
            sheetProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
            )
        }
    }

    val closeSheet: () -> Unit = {
        scope.launch {
            sheetProgress.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
            )
        }
    }

    LaunchedEffect(isSheetVisible) {
        if (isSheetVisible) {
            batteryTempCelsius = BatteryTempHelper.readBatteryTempCelsius(context)
        }
    }

    BackHandler(enabled = isSheetVisible) {
        closeSheet()
    }

    val isQuickCommand = remember(uiState.promptText, uiState.pendingAttachment) {
        uiState.pendingAttachment == null && VoiceCommandInterceptor.parse(uiState.promptText) != null
    }
    val canSend = !uiState.isGenerating &&
        (uiState.chatTarget == ChatTarget.PC || uiState.isEngineLoaded || isQuickCommand)
    val hasPendingAttachment = uiState.chatTarget == ChatTarget.PHONE && uiState.pendingAttachment != null

    val sharedBottomCapsule: @Composable () -> Unit = {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val pendingTool = uiState.pendingToolConfirmation
            if (uiState.chatTarget == ChatTarget.PHONE && pendingTool != null) {
                ToolConfirmationCard(
                    pending = pendingTool,
                    onConfirm = viewModel::confirmPendingToolCall,
                    onDismiss = viewModel::dismissPendingToolCall,
                )
            }
            val attachment = uiState.pendingAttachment
            if (uiState.chatTarget == ChatTarget.PHONE && attachment != null) {
                PendingAttachmentChip(
                    attachment = attachment,
                    onRemove = viewModel::clearPendingAttachment,
                )
            }
            BottomCapsuleBar(
                promptText = uiState.promptText,
                activeMode = uiState.activeMode,
                chatTarget = uiState.chatTarget,
                canAttachPhoto = uiState.canAttachPhoto,
                photoUnavailableReason = uiState.photoUnavailableReason,
                hasPendingAttachment = hasPendingAttachment,
                isListening = uiState.sttState.isListening,
                isGenerating = uiState.isGenerating,
                isSpeaking = uiState.ttsState.isSpeaking,
                ttsEnabled = uiState.ttsState.enabled,
                canSend = canSend,
                showPlusMenu = showPlusMenu,
                onTogglePlusMenu = { showPlusMenu = !showPlusMenu },
                onDismissPlusMenu = { showPlusMenu = false },
                onSelectMode = viewModel::selectChatMode,
                onOpenMemory = onOpenMemory,
                onAttachPhoto = {
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                onAttachFile = {
                    filePickerLauncher.launch(
                        arrayOf("text/*", "application/json", "application/xml", "*/*"),
                    )
                },
                onPromptChange = viewModel::updatePrompt,
                onToggleTts = { viewModel.setTtsEnabled(!uiState.ttsState.enabled) },
                onMicClick = onMicClick,
                onSend = viewModel::sendPrompt,
                onStop = {
                    stopMicImmediate(true)
                    viewModel.stopGeneration()
                },
            )
        }
    }

    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(OledBlack)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .imePadding(),
    ) {
        val maxHeightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val dragRangePx = (maxHeightPx * 0.72f).coerceAtLeast(180f)
        val openThresholdPx = with(density) { 60.dp.toPx() }
        val flingThresholdPxPerSec = with(density) { 650.dp.toPx() }

        // NestedScrollConnection handles upward swipe inside scrollable MinimalResponseCard:
        // card text scrolls first; only after reaching the bottom does remaining upward drag open the sheet.
        val openNestedScrollConnection = remember(dragRangePx, openThresholdPx, flingThresholdPxPerSec) {
            object : NestedScrollConnection {
                private var nestedDraggedUpPx = 0f

                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (source != NestedScrollSource.UserInput) return Offset.Zero
                    if (sheetProgress.value > 0f && sheetProgress.value < 1f && available.y > 0f) {
                        val next = (sheetProgress.value - available.y / dragRangePx).coerceIn(0f, 1f)
                        nestedDraggedUpPx = (nestedDraggedUpPx - available.y).coerceAtLeast(0f)
                        scope.launch { sheetProgress.snapTo(next) }
                        return Offset(0f, available.y)
                    }
                    return Offset.Zero
                }

                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (source != NestedScrollSource.UserInput) return Offset.Zero
                    if (abs(available.x) > abs(available.y)) return Offset.Zero
                    if (available.y < 0f && sheetProgress.value < 1f) {
                        nestedDraggedUpPx += -available.y
                        val next = (sheetProgress.value - available.y / dragRangePx).coerceIn(0f, 1f)
                        scope.launch { sheetProgress.snapTo(next) }
                        return Offset(0f, available.y)
                    }
                    return Offset.Zero
                }

                override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                    val shouldHandle = nestedDraggedUpPx > 0f || (sheetProgress.value > 0f && sheetProgress.value < 1f)
                    if (!shouldHandle) return Velocity.Zero
                    val shouldOpen = nestedDraggedUpPx > openThresholdPx ||
                        available.y < -flingThresholdPxPerSec ||
                        sheetProgress.value >= 0.25f
                    nestedDraggedUpPx = 0f
                    if (shouldOpen) openSheet() else closeSheet()
                    return available
                }
            }
        }

        // Permanent pointerInput modifier (never detached mid-gesture when sheetProgress crosses 0.005f).
        // Captures vertical swipe-up across background, top area, orb, and non-scrolling card area.
        // Ignores horizontal gestures and yields cleanly to scrollable children so text scrolls first.
        val openSwipeModifier = Modifier.pointerInput(dragRangePx, openThresholdPx, flingThresholdPxPerSec) {
            val touchSlop = viewConfiguration.touchSlop
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val velocityTracker = VelocityTracker()
                velocityTracker.addPosition(down.uptimeMillis, down.position)

                var totalDx = 0f
                var totalDy = 0f
                var draggedUpPx = 0f
                var orientationLocked = false
                var isVerticalUpDrag = false
                var pointerActive = true

                while (pointerActive) {
                    val event = awaitPointerEvent(pass = PointerEventPass.Main)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) {
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        pointerActive = false
                        break
                    }
                    // If a scrollable child (e.g. MinimalResponseCard text) is consuming the drag,
                    // let NestedScrollConnection handle post-scroll opening once text reaches the bottom.
                    if (change.isConsumed && !isVerticalUpDrag) {
                        return@awaitEachGesture
                    }

                    val delta = change.positionChange()
                    totalDx += delta.x
                    totalDy += delta.y
                    velocityTracker.addPosition(change.uptimeMillis, change.position)

                    if (!orientationLocked) {
                        if (abs(totalDx) > touchSlop || abs(totalDy) > touchSlop) {
                            orientationLocked = true
                            // Strictly ignore horizontal gestures and downward drags when closed.
                            isVerticalUpDrag = abs(totalDy) > abs(totalDx) && totalDy < 0f && sheetProgress.value < 1f
                            if (!isVerticalUpDrag) {
                                return@awaitEachGesture
                            }
                            change.consume()
                            draggedUpPx = -totalDy
                            val next = (sheetProgress.value + draggedUpPx / dragRangePx).coerceIn(0f, 1f)
                            scope.launch { sheetProgress.snapTo(next) }
                        }
                    } else if (isVerticalUpDrag) {
                        if (delta.y != 0f) {
                            change.consume()
                            draggedUpPx = (draggedUpPx - delta.y).coerceAtLeast(0f)
                            val next = (sheetProgress.value - delta.y / dragRangePx).coerceIn(0f, 1f)
                            scope.launch { sheetProgress.snapTo(next) }
                        }
                    }
                }

                if (isVerticalUpDrag) {
                    val velY = velocityTracker.calculateVelocity().y
                    val shouldOpen = draggedUpPx > openThresholdPx ||
                        velY < -flingThresholdPxPerSec ||
                        sheetProgress.value >= 0.25f
                    if (shouldOpen) openSheet() else closeSheet()
                }
            }
        }

        val closeSwipeModifier = Modifier.pointerInput(dragRangePx, openThresholdPx, flingThresholdPxPerSec) {
            detectVerticalDragGestures(
                onVerticalDrag = { change, dragAmount ->
                    if (dragAmount > 0f || sheetProgress.value < 1f) {
                        change.consume()
                        val next = (sheetProgress.value - dragAmount / dragRangePx).coerceIn(0f, 1f)
                        scope.launch { sheetProgress.snapTo(next) }
                    }
                },
                onDragEnd = {
                    if (sheetProgress.value <= 0.84f) closeSheet() else openSheet()
                },
                onDragCancel = {
                    if (sheetProgress.value <= 0.84f) closeSheet() else openSheet()
                },
            )
        }

        val gpuError = (uiState.engineState as? EngineState.Error)?.takeIf { it.offerCpuSwitch }
        val missingModelSpec = uiState.missingModelNoticeSpec
            ?.takeIf { uiState.chatTarget == ChatTarget.PHONE && uiState.localModel.absolutePath.isNullOrBlank() }
        val ttsMissingOffline = uiState.ttsState.enabled && uiState.ttsState.hasVoiceIssue
        val hasQuietActionNotice = gpuError != null || missingModelSpec != null || ttsMissingOffline

        // Base main screen: swipe-up region explicitly covers top bar, background, orb, and response card,
        // and EXCLUDES the bottom capsule bar.
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .nestedScroll(openNestedScrollConnection)
                    .then(openSwipeModifier)
                    .testTag("main_orb_swipe_area"),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Top Bar: Centered `model • LiteRT` pill + Right Settings icon
                OrbTopBar(
                    uiState = uiState,
                    onStatusPillClick = { showModelDialog = true },
                    onSettingsClick = onOpenSettings,
                )

                // Rule 4 & Rule 6: OFF-GRID green ONLY when Phone + Offline TTS; Online Voice & PC badges visible
                MainStatusBadgesRow(
                    isOffGridStrict = isOffGridStrict,
                    isOnlineVoice = uiState.ttsState.isOnlineVoiceMode,
                    isPcTarget = uiState.chatTarget == ChatTarget.PC,
                )

                // Center zone: Lifecycle-aware 220.dp Canvas orb + subtle active response card
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        // Rule R2.7: Do NOT draw or animate the orb when sheet is opened > 70%.
                        if (sheetProgress.value <= 0.70f) {
                            CognitiveOrb(
                                state = coreState,
                                audioLevel = audioLevel,
                                modifier = Modifier.graphicsLayer {
                                    alpha = (1f - (sheetProgress.value / 0.70f)).coerceIn(0f, 1f)
                                },
                            )
                        }

                        val hasResponseOrError = uiState.responseText.isNotBlank() ||
                            uiState.lastSentPrompt.isNotBlank() ||
                            uiState.isGenerating ||
                            !uiState.lastErrorText.isNullOrBlank()
                        if (hasResponseOrError) {
                            MinimalResponseCard(
                                sentPrompt = uiState.lastSentPrompt,
                                responseText = uiState.responseText,
                                errorText = uiState.lastErrorText,
                                isGenerating = uiState.isGenerating,
                                sourceBadge = when {
                                    uiState.lastResponseFromQuickAction -> stringResource(R.string.output_quick_action_badge)
                                    !uiState.lastResponseBadge.isNullOrBlank() -> uiState.lastResponseBadge
                                    else -> null
                                },
                                onOpenSheet = openSheet,
                                onClear = viewModel::clearOutput,
                            )
                        }
                    }
                }

                // Subtle swipe-up affordance pill to open dialog sheet
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = openSheet)
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .testTag("open_dialog_sheet_handle"),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 36.dp, height = 3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color.White.copy(alpha = 0.18f)),
                    )
                }

                // Quiet actionable notice right above the bottom capsule (GPU error, missing mode model, TTS missing voice)
                AnimatedVisibility(visible = hasQuietActionNotice) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        when {
                            gpuError != null -> QuietActionNotice(
                                dotColor = AmberWarmup,
                                text = "Ошибка GPU",
                                actionLabel = "На CPU",
                                testTag = "notice_gpu_switch_cpu",
                                onAction = viewModel::switchToCpuAndLoad,
                            )
                            missingModelSpec != null -> QuietActionNotice(
                                dotColor = AmberWarmup,
                                text = "${shortModelLabel(missingModelSpec.displayName)} не скачана",
                                actionLabel = "К моделям",
                                testTag = "notice_missing_model_goto_models",
                                onAction = {
                                    viewModel.dismissMissingModelNotice()
                                    onOpenModelsSettings()
                                },
                            )
                            ttsMissingOffline -> QuietActionNotice(
                                dotColor = AmberWarmup,
                                text = "Офлайн-голос не найден",
                                actionLabel = "Настроить",
                                testTag = "notice_tts_settings",
                                onAction = viewModel::openTtsSettings,
                            )
                        }
                    }
                }
            }

            // Bottom capsule: `+`, text field, TTS toggle, Mic / Send / Stop
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                if (sheetProgress.value < 0.5f) {
                    sharedBottomCapsule()
                } else {
                    Spacer(modifier = Modifier.height(56.dp))
                }
            }
        }

        // Stage R2/R4 Expandable Dialog Sheet overlay
        if (isSheetVisible) {
            OrbDialogSheet(
                uiState = uiState,
                batteryTempCelsius = batteryTempCelsius,
                modelLabel = modelShortLabel,
                isSheetOpen = sheetProgress.value > 0.05f,
                headerDragModifier = closeSwipeModifier,
                onClose = closeSheet,
                onNewChat = viewModel::startNewChat,
                onClearChat = viewModel::clearCurrentChat,
                onOpenChat = viewModel::openChat,
                onDeleteChat = viewModel::deleteChat,
                onDeleteAllChats = viewModel::deleteAllChats,
                onRefreshHistory = viewModel::refreshChatThreads,
                onCopiedMessage = { msg -> viewModel.notifyMessage(msg) },
                bottomCapsule = {
                    if (sheetProgress.value >= 0.5f) {
                        sharedBottomCapsule()
                    } else {
                        Spacer(modifier = Modifier.height(56.dp))
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationY = (1f - sheetProgress.value) * maxHeightPx
                    },
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(
                    bottom = if (hasQuietActionNotice) 152.dp else 86.dp,
                    start = 16.dp,
                    end = 16.dp,
                ),
        )
    }
}

@Composable
private fun OrbTopBar(
    uiState: BenchmarkUiState,
    onStatusPillClick: () -> Unit,
    onSettingsClick: () -> Unit,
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
        uiState.engineState is EngineState.Loading -> "Загрузка • LiteRT"
        uiState.chatTarget == ChatTarget.PC -> "PC Agent • ПК"
        else -> "${shortModelLabel(uiState.modelSpec.displayName)} • LiteRT"
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .padding(horizontal = 8.dp),
    ) {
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
private fun MainStatusBadgesRow(
    isOffGridStrict: Boolean,
    isOnlineVoice: Boolean,
    isPcTarget: Boolean,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isOffGridStrict) {
            StatusPillBadge(
                dotColor = EmeraldReady,
                text = "OFF-GRID",
                textColor = EmeraldReady,
                testTag = "badge_off_grid",
            )
        }
        if (isPcTarget) {
            StatusPillBadge(
                dotColor = AmberWarmup,
                text = stringResource(R.string.status_pc_mode),
                textColor = AmberWarmup,
                icon = Icons.Rounded.DesktopWindows,
                testTag = "badge_pc_mode",
            )
        }
        if (isOnlineVoice) {
            StatusPillBadge(
                dotColor = AmberWarmup,
                text = stringResource(R.string.tts_online_badge),
                textColor = AmberWarmup,
                icon = Icons.Rounded.Cloud,
                testTag = "online_voice_chat_badge",
            )
        }
    }
}

@Composable
private fun StatusPillBadge(
    dotColor: Color,
    text: String,
    textColor: Color,
    testTag: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
) {
    Row(
        modifier = Modifier
            .height(22.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(ObsidianSurface90)
            .border(0.8.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(11.dp))
            .padding(horizontal = 9.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = textColor,
                modifier = Modifier.size(12.dp),
            )
        } else {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = JetBrainsMonoFamily,
                fontSize = 10.sp,
                letterSpacing = 0.4.sp,
            ),
            color = textColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun QuietActionNotice(
    dotColor: Color,
    text: String,
    actionLabel: String,
    testTag: String,
    onAction: () -> Unit,
) {
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClick = onAction)
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 28.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(ObsidianSurface90)
                .border(0.8.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                color = Color(0xFF94A3B8),
                maxLines = 1,
            )
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                color = BioluminescentCyan,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun MinimalResponseCard(
    sentPrompt: String,
    responseText: String,
    errorText: String?,
    isGenerating: Boolean,
    sourceBadge: String?,
    onOpenSheet: () -> Unit,
    onClear: () -> Unit,
) {
    val isErrorOnly = responseText.isBlank() && !errorText.isNullOrBlank()
    val rawDisplay = responseText.ifBlank { errorText.orEmpty() }
    val formattedResponse = remember(responseText, isErrorOnly) {
        if (!isErrorOnly && responseText.isNotBlank()) {
            formatMarkdownForDisplay(responseText)
        } else {
            null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 560.dp)
            .heightIn(max = 204.dp)
            .obsidianBevel(cornerRadius = 16.dp)
            .clickable(onClick = onOpenSheet)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("minimal_response_card"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = when {
                    isGenerating -> "Ответ…"
                    !sourceBadge.isNullOrBlank() -> sourceBadge
                    isErrorOnly -> "Ошибка"
                    else -> "Ответ"
                },
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                color = if (isErrorOnly) CrimsonOffline else TextSecondary,
            )
            if (!isGenerating && (responseText.isNotEmpty() || sentPrompt.isNotEmpty())) {
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(CircleShape)
                        .clickable(onClick = onClear)
                        .padding(4.dp)
                        .testTag("clear_output_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Очистить ответ",
                        tint = TextMuted,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        if (sentPrompt.isNotBlank()) {
            Text(
                text = "«$sentPrompt»",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                color = BioluminescentCyan.copy(alpha = 0.85f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sent_prompt_label"),
            )
        }

        SelectionContainer {
            if (formattedResponse != null) {
                Text(
                    text = formattedResponse,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary,
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .testTag("response_output_text"),
                )
            } else {
                Text(
                    text = rawDisplay.ifEmpty { "Обработка запроса…" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isErrorOnly) CrimsonOffline else TextPrimary,
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .testTag("response_output_text"),
                )
            }
        }
    }
}

@Composable
private fun ToolConfirmationCard(
    pending: PendingToolConfirmation,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        color = ObsidianSurface90,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, AmberWarmup.copy(alpha = 0.65f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .testTag("tool_confirm_card"),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Подтвердите действие • ${pending.tool.displayTitle}",
                style = MaterialTheme.typography.labelMedium,
                color = AmberWarmup,
            )
            Text(
                text = pending.tool.confirmationSummary,
                style = MaterialTheme.typography.bodySmall,
                color = TextPrimary,
                modifier = Modifier.testTag("tool_confirm_summary"),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, TitaniumBorder),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("tool_confirm_cancel_button"),
                ) {
                    Text(text = "Отмена", color = TextSecondary, maxLines = 1)
                }
                Button(
                    onClick = onConfirm,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BioluminescentCyan,
                        contentColor = Color(0xFF001C22),
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("tool_confirm_execute_button"),
                ) {
                    Text(text = "Выполнить", maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun PendingAttachmentChip(
    attachment: PendingAttachment,
    onRemove: () -> Unit,
) {
    val isPhoto = attachment is PendingAttachment.Photo
    val isTruncated = (attachment as? PendingAttachment.TextFile)?.truncated == true
    val subtitle = when (attachment) {
        is PendingAttachment.TextFile -> if (attachment.truncated) {
            "обрезано: ${attachment.content.length}/${attachment.originalLength} симв."
        } else {
            "${attachment.content.length} симв. • только для запроса"
        }
        is PendingAttachment.Photo -> "${attachment.width}×${attachment.height} • только для запроса"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(ObsidianSurface90)
            .border(
                width = 0.8.dp,
                color = if (isTruncated) AmberWarmup.copy(alpha = 0.65f) else TitaniumBorder,
                shape = RoundedCornerShape(14.dp),
            )
            .padding(start = 12.dp, end = 2.dp, top = 2.dp, bottom = 2.dp)
            .testTag("pending_attachment_chip"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = if (isPhoto) Icons.Rounded.Image else Icons.Rounded.AttachFile,
            contentDescription = if (isPhoto) "Прикреплённое фото" else "Прикреплённый файл",
            tint = if (isTruncated) AmberWarmup else BioluminescentCyan,
            modifier = Modifier.size(18.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = attachment.displayName,
                style = MaterialTheme.typography.bodySmall,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("pending_attachment_name"),
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = if (isTruncated) AmberWarmup else TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(
            onClick = onRemove,
            modifier = Modifier.testTag("attachment_remove_button"),
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Удалить вложение",
                tint = TextSecondary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun BottomCapsuleBar(
    promptText: String,
    activeMode: ChatMode,
    chatTarget: ChatTarget,
    canAttachPhoto: Boolean,
    photoUnavailableReason: String?,
    hasPendingAttachment: Boolean,
    isListening: Boolean,
    isGenerating: Boolean,
    isSpeaking: Boolean,
    ttsEnabled: Boolean,
    canSend: Boolean,
    showPlusMenu: Boolean,
    onTogglePlusMenu: () -> Unit,
    onDismissPlusMenu: () -> Unit,
    onSelectMode: (ChatMode) -> Unit,
    onOpenMemory: () -> Unit,
    onAttachPhoto: () -> Unit,
    onAttachFile: () -> Unit,
    onPromptChange: (String) -> Unit,
    onToggleTts: () -> Unit,
    onMicClick: () -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
) {
    val actionMode = when {
        isGenerating || isSpeaking || isListening -> CapsuleActionMode.STOP
        promptText.isNotBlank() || hasPendingAttachment -> CapsuleActionMode.SEND
        else -> CapsuleActionMode.MIC
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .obsidianBevel(cornerRadius = 28.dp)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Left: '+' menu with REAL implemented modes & Memory only (no 1.1 placeholders)
        Box {
            IconButton(
                onClick = onTogglePlusMenu,
                modifier = Modifier.testTag("dock_plus_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Режимы и память",
                    tint = if (showPlusMenu) BioluminescentCyan else TextSecondary,
                    modifier = Modifier.size(22.dp),
                )
            }
            DropdownMenu(
                expanded = showPlusMenu,
                onDismissRequest = onDismissPlusMenu,
                containerColor = ObsidianSurface,
                modifier = Modifier
                    .border(0.8.dp, TitaniumBorder, RoundedCornerShape(12.dp))
                    .testTag("plus_dropdown_menu"),
            ) {
                val orderedModes = listOf(
                    ChatMode.CHAT to "Диалог",
                    ChatMode.CODE to "Код",
                    ChatMode.REASONING to "Рассуждения",
                )
                orderedModes.forEach { (mode, displayLabel) ->
                    val isSelected = activeMode == mode
                    DropdownMenuItem(
                        enabled = !isGenerating,
                        text = {
                            Text(
                                text = displayLabel,
                                color = when {
                                    isGenerating -> TextMuted
                                    isSelected -> TextPrimary
                                    else -> TextSecondary
                                },
                                maxLines = 1,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = when (mode) {
                                    ChatMode.CHAT -> Icons.Rounded.ChatBubbleOutline
                                    ChatMode.CODE -> Icons.Rounded.Code
                                    ChatMode.REASONING -> Icons.Rounded.Psychology
                                },
                                contentDescription = null,
                                tint = when {
                                    isGenerating -> TextMuted
                                    isSelected -> BioluminescentCyan
                                    else -> TextSecondary
                                },
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        trailingIcon = if (isSelected) {
                            {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Активный режим",
                                    tint = BioluminescentCyan,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .testTag("plus_mode_active_${mode.name.lowercase()}"),
                                )
                            }
                        } else {
                            null
                        },
                        onClick = {
                            onDismissPlusMenu()
                            onSelectMode(mode)
                        },
                        modifier = Modifier
                            .background(
                                if (isSelected) BioluminescentCyan.copy(alpha = 0.08f) else Color.Transparent,
                            )
                            .testTag("plus_mode_${mode.name.lowercase()}"),
                    )
                }
                HorizontalDivider(color = TitaniumBorder)
                DropdownMenuItem(
                    text = {
                        Text(
                            text = "Память",
                            color = TextPrimary,
                            maxLines = 1,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Bookmarks,
                            contentDescription = null,
                            tint = BioluminescentCyan,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = {
                        onDismissPlusMenu()
                        onOpenMemory()
                    },
                    modifier = Modifier.testTag("plus_open_memory"),
                )
                HorizontalDivider(color = TitaniumBorder)
                if (chatTarget == ChatTarget.PC) {
                    Text(
                        text = "Вложения недоступны в режиме ПК.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        modifier = Modifier
                            .widthIn(max = 240.dp)
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag("plus_attachments_pc_unavailable"),
                    )
                } else {
                    if (canAttachPhoto) {
                        DropdownMenuItem(
                            enabled = !isGenerating,
                            text = {
                                Text(
                                    text = "Фото",
                                    color = if (isGenerating) TextMuted else TextPrimary,
                                    maxLines = 1,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Image,
                                    contentDescription = null,
                                    tint = if (isGenerating) TextMuted else BioluminescentCyan,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            onClick = {
                                onDismissPlusMenu()
                                onAttachPhoto()
                            },
                            modifier = Modifier.testTag("plus_attach_photo"),
                        )
                    } else if (!photoUnavailableReason.isNullOrBlank()) {
                        Text(
                            text = photoUnavailableReason,
                            style = MaterialTheme.typography.labelSmall.copy(lineHeight = 14.sp),
                            color = TextMuted,
                            modifier = Modifier
                                .widthIn(max = 248.dp)
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .testTag("plus_photo_unavailable_reason"),
                        )
                    }
                    DropdownMenuItem(
                        enabled = !isGenerating,
                        text = {
                            Text(
                                text = "Файл",
                                color = if (isGenerating) TextMuted else TextPrimary,
                                maxLines = 1,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.AttachFile,
                                contentDescription = null,
                                tint = if (isGenerating) TextMuted else BioluminescentCyan,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        onClick = {
                            onDismissPlusMenu()
                            onAttachFile()
                        },
                        modifier = Modifier.testTag("plus_attach_file"),
                    )
                }
            }
        }

        // Center: Text field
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
                    onSend = { if (canSend && (promptText.isNotBlank() || hasPendingAttachment)) onSend() },
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("orb_prompt_input"),
            )
        }

        // Right: TTS toggle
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

        // Right: Mic / Send / Stop
        AnimatedContent(
            targetState = actionMode,
            transitionSpec = {
                (fadeIn(tween(140)) + scaleIn(initialScale = 0.84f)) togetherWith
                    (fadeOut(tween(120)) + scaleOut(targetScale = 0.84f))
            },
            label = "capsule_action_mode",
        ) { mode ->
            when (mode) {
                CapsuleActionMode.STOP -> Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(18.dp))
                        .background(CrimsonOffline.copy(alpha = 0.22f))
                        .border(0.8.dp, CrimsonOffline.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
                        .clickable(onClick = onStop)
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                        .testTag("dock_stop_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = "Стоп",
                            tint = CrimsonOffline,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Стоп",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = CrimsonOffline,
                            maxLines = 1,
                        )
                    }
                }
                CapsuleActionMode.SEND -> IconButton(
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
                CapsuleActionMode.MIC -> IconButton(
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

private enum class CapsuleActionMode {
    MIC,
    SEND,
    STOP,
}

private fun shortModelLabel(displayName: String): String {
    return displayName
        .replace(" IT", "", ignoreCase = true)
        .replace(" 0.8B", "", ignoreCase = true)
        .trim()
}
