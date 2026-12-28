package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.model.ChatMode
import com.example.model.ChatTarget
import com.example.model.ComputeBackend
import com.example.model.DeviceRamHelper
import com.example.model.ModelSpec
import com.example.ui.BenchmarkViewModel
import com.example.ui.components.AboutAccordionContent
import com.example.ui.components.BackendSectionCard
import com.example.ui.components.ExperimentalAccordionContent
import com.example.ui.components.MemoryAccordionSectionContent
import com.example.ui.components.ModelSectionCard
import com.example.ui.components.ModelsFolderCard
import com.example.ui.components.PcAgentSectionCard
import com.example.ui.components.ProactiveAccordionContent
import com.example.ui.components.PromptAccordionSectionContent
import com.example.ui.components.SettingsAccordionCard
import com.example.ui.components.SettingsToggleRow
import com.example.ui.components.SttSectionCard
import com.example.ui.components.TtsSectionCard
import com.example.ui.components.obsidianTextFieldColors
import com.example.ui.components.readTextDocumentFromUri
import com.example.ui.theme.AmberWarmup
import com.example.ui.theme.BioluminescentCyan
import com.example.ui.theme.EmeraldReady
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.OledBlack
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TitaniumBorder
import com.example.viewmodel.MemoryViewModel

private enum class AccordionSection(val title: String) {
    MODEL("Модель"),
    ENGINE("Движок"),
    PROMPT("Промт"),
    VOICE("Голос и звук"),
    MEMORY("Память"),
    PROACTIVE("Про-актив"),
    NETWORK("Сеть и интеграции"),
    EXPERIMENTAL("Экспериментальные функции"),
    ABOUT("О программе"),
}

@Composable
fun SettingsAccordionScreen(
    benchmarkViewModel: BenchmarkViewModel,
    memoryViewModel: MemoryViewModel,
    onBack: () -> Unit,
    onPrefsChanged: (SettingsPrefsSnapshot) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val uiState by benchmarkViewModel.uiState.collectAsStateWithLifecycle()
    val memoryState by memoryViewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scrollState = rememberScrollState()
    val reportCopiedMsg = stringResource(R.string.msg_report_copied)

    val prefsStore = remember(context) { SettingsPrefsStore(context) }
    var prefs by remember { mutableStateOf(prefsStore.load()) }
    val updatePrefs: (SettingsPrefsSnapshot) -> Unit = { updated ->
        prefs = updated
        prefsStore.save(updated)
        onPrefsChanged(updated)
    }

    // All 9 accordion sections start collapsed by default per Stage 4 spec
    val expandedState = remember {
        mutableStateMapOf<AccordionSection, Boolean>().apply {
            AccordionSection.entries.forEach { put(it, false) }
        }
    }

    val modelFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) benchmarkViewModel.importModel(uri)
    }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) benchmarkViewModel.onModelsFolderSelected(uri)
    }

    val agentsFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val loaded = readTextDocumentFromUri(context, uri)
            if (loaded != null) {
                updatePrefs(
                    prefs.copy(
                        agentsMdFileName = loaded.first,
                        agentsMdContent = loaded.second,
                        agentsMdEnabled = loaded.second.isNotBlank(),
                    ),
                )
                benchmarkViewModel.notifyMessage("Загружен AGENTS.md: ${loaded.first}")
            } else {
                benchmarkViewModel.notifyMessage("Не удалось прочитать файл AGENTS.md.")
            }
        }
    }

    val ragFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val loaded = readTextDocumentFromUri(context, uri)
            if (loaded != null) {
                memoryViewModel.indexFileDocument(loaded.first, loaded.second)
            } else {
                benchmarkViewModel.notifyMessage("Не удалось прочитать текстовый файл.")
            }
        }
    }

    LaunchedEffect(uiState.transientMessage) {
        val msg = uiState.transientMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            benchmarkViewModel.consumeTransientMessage()
        }
    }

    LaunchedEffect(memoryState.message) {
        val msg = memoryState.message
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            memoryViewModel.consumeMessage()
        }
    }

    if (uiState.showOnlineTtsConsentDialog) {
        AlertDialog(
            onDismissRequest = benchmarkViewModel::cancelEnableOnlineTts,
            containerColor = ObsidianSurface,
            title = { Text(stringResource(R.string.tts_online_consent_title), color = TextPrimary) },
            text = { Text(stringResource(R.string.tts_online_consent_message), color = TextSecondary) },
            confirmButton = {
                Button(
                    onClick = benchmarkViewModel::confirmEnableOnlineTts,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("confirm_online_tts_button"),
                ) {
                    Text(stringResource(R.string.btn_enable_online_tts))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = benchmarkViewModel::cancelEnableOnlineTts,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("cancel_online_tts_button"),
                ) {
                    Text(stringResource(R.string.btn_cancel_online_tts), color = TextSecondary)
                }
            },
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(OledBlack)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Header matching reference screenshot: '<', 'Настройки', '• OFF-GRID'
            SettingsTopHeader(
                isPcMode = uiState.chatTarget == ChatTarget.PC,
                onBack = onBack,
            )

            HorizontalDivider(color = TitaniumBorder)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
                    .align(Alignment.CenterHorizontally)
                    .verticalScroll(scrollState)
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // 1. Модель
                SettingsAccordionCard(
                    title = AccordionSection.MODEL.title,
                    expanded = expandedState[AccordionSection.MODEL] == true,
                    onToggle = {
                        expandedState[AccordionSection.MODEL] = expandedState[AccordionSection.MODEL] != true
                    },
                    testTag = "accordion_model",
                ) {
                    // Quick catalog switcher
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        uiState.modelCatalog.forEach { spec ->
                            val selected = spec.id == uiState.modelSpec.id
                            val installed = !uiState.localModelsById[spec.id]?.absolutePath.isNullOrBlank()
                            Surface(
                                onClick = { benchmarkViewModel.assignModelToCurrentMode(spec.id) },
                                enabled = !uiState.isGenerating && !uiState.isTransferring,
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) BioluminescentCyan.copy(alpha = 0.14f) else Color(0xFF090D14),
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) BioluminescentCyan.copy(alpha = 0.6f) else TitaniumBorder,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_select_model_${spec.id}"),
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = spec.displayName,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (selected) TextPrimary else TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = when {
                                            !installed -> "Не скачана"
                                            ComputeBackend.GPU !in spec.supportedBackends -> "Только CPU"
                                            else -> "CPU / GPU"
                                        },
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = if (installed) EmeraldReady else TextMuted,
                                    )
                                }
                            }
                        }
                    }

                    ModelSectionCard(
                        modelSpec = uiState.modelSpec,
                        localModel = uiState.localModel,
                        availableStorageBytes = uiState.availableStorageBytes,
                        transferState = uiState.transferState,
                        onStartOrResumeDownload = benchmarkViewModel::startOrResumeDownload,
                        onPauseDownload = benchmarkViewModel::pauseDownload,
                        onImportClick = { modelFilePicker.launch(arrayOf("*/*")) },
                        onDeleteModel = benchmarkViewModel::deleteModelFile,
                        onDeletePartial = benchmarkViewModel::deletePartialFile,
                        onCancelImport = benchmarkViewModel::cancelTransfer,
                    )

                    OutlinedButton(
                        onClick = benchmarkViewModel::unloadEngine,
                        enabled = uiState.isEngineLoaded && !uiState.isGenerating,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, TitaniumBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("settings_unload_ram_button"),
                    ) {
                        Icon(Icons.Rounded.Memory, contentDescription = null, modifier = Modifier.size(18.dp), tint = TextPrimary)
                        Spacer(Modifier.width(8.dp))
                        Text("Выгрузить из RAM", color = if (uiState.isEngineLoaded) TextPrimary else TextMuted)
                    }

                    ModelsFolderCard(
                        folderState = uiState.folderState,
                        transferState = uiState.transferState,
                        isTransferring = uiState.isTransferring,
                        onChooseFolder = { folderPicker.launch(null) },
                        onRefreshFolder = benchmarkViewModel::refreshModelsFolder,
                        onImportEntry = benchmarkViewModel::importFolderModel,
                        onCancelImport = benchmarkViewModel::cancelTransfer,
                    )

                    HorizontalDivider(color = TitaniumBorder)

                    SettingsToggleRow(
                        title = "Голосовой ввод (микрофон)",
                        subtitle = "Полное отключение STT на главном экране",
                        checked = prefs.voiceInputEnabled,
                        onCheckedChange = { updatePrefs(prefs.copy(voiceInputEnabled = it)) },
                        testTag = "toggle_voice_input_master",
                    )

                    if (prefs.voiceInputEnabled) {
                        SttSectionCard(
                            sttState = uiState.sttState,
                            onSelectEngine = benchmarkViewModel::selectSttEngine,
                            onToggleAutoSend = benchmarkViewModel::setAutoSendVoice,
                            onDownloadVosk = benchmarkViewModel::downloadVoskModel,
                            onCancelVoskDownload = benchmarkViewModel::cancelVoskDownload,
                            onDeleteVosk = benchmarkViewModel::deleteVoskModel,
                        )
                        OutlinedButton(
                            onClick = {
                                benchmarkViewModel.deleteVoskModel()
                                benchmarkViewModel.downloadVoskModel()
                            },
                            enabled = !uiState.sttState.isDownloadingVosk,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, TitaniumBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("settings_redownload_vosk_button"),
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp), tint = TextSecondary)
                            Spacer(Modifier.width(8.dp))
                            Text("Перекачать модель Vosk RU", color = TextSecondary)
                        }
                    }
                }

                // 2. Движок
                SettingsAccordionCard(
                    title = AccordionSection.ENGINE.title,
                    expanded = expandedState[AccordionSection.ENGINE] == true,
                    onToggle = {
                        expandedState[AccordionSection.ENGINE] = expandedState[AccordionSection.ENGINE] != true
                    },
                    testTag = "accordion_engine",
                ) {
                    val totalRamGb = remember(context) { DeviceRamHelper.getTotalRamGb(context) }

                    OutlinedButton(
                        onClick = {
                            val recommendedModel = if (totalRamGb >= 6) {
                                ModelSpec.GEMMA_4_E2B_IT.id
                            } else {
                                ModelSpec.QWEN_3_5_0_8B.id
                            }
                            if (!uiState.isGenerating && !uiState.isTransferring) {
                                benchmarkViewModel.assignModelToCurrentMode(recommendedModel)
                                benchmarkViewModel.selectBackend(ComputeBackend.CPU)
                            }
                            updatePrefs(prefsStore.applyRecommendedDefaults(prefs))
                            benchmarkViewModel.notifyMessage(
                                "Применены рекомендуемые параметры для $totalRamGb ГБ RAM (безопасный режим CPU).",
                            )
                        },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, BioluminescentCyan.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("apply_recommended_defaults_button"),
                    ) {
                        Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp), tint = BioluminescentCyan)
                        Spacer(Modifier.width(8.dp))
                        Text("Применить рекомендуемые ($totalRamGb ГБ RAM)", color = BioluminescentCyan)
                    }

                    BackendSectionCard(
                        selectedBackend = uiState.selectedBackend,
                        engineState = uiState.engineState,
                        canLoadModel = !uiState.localModel.absolutePath.isNullOrBlank() && !uiState.isTransferring,
                        onSelectBackend = benchmarkViewModel::selectBackend,
                        onLoadEngine = { benchmarkViewModel.loadEngine() },
                        onUnloadEngine = benchmarkViewModel::unloadEngine,
                        onSwitchToCpu = benchmarkViewModel::switchToCpuAndLoad,
                        allowedBackends = uiState.allowedBackends,
                        restrictionNote = uiState.backendRestrictionNote,
                    )

                    // Active mode generation parameters (read-only mirror of LiteRT-LM config)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF090D14))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Параметры режима «${uiState.activeMode.label}»",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                        )
                        val cfg = uiState.activeMode.generationConfig
                        Text(
                            text = "maxOutputToken: ${cfg.maxOutputToken} · thinking: ${if (cfg.enableThinking) "вкл (${cfg.thinkingTokenBudget} tok)" else "выкл (0 tok)"}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = TextSecondary,
                        )
                        Text(
                            text = "Режимы: ${ChatMode.entries.joinToString(" · ") { it.label }}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                        )
                    }

                    SettingsToggleRow(
                        title = "Отправлять голос сразу",
                        subtitle = "Автоотправка после паузы или повторного нажатия микрофона",
                        checked = uiState.sttState.autoSendVoice,
                        onCheckedChange = benchmarkViewModel::setAutoSendVoice,
                        testTag = "settings_toggle_auto_send_voice",
                    )
                }

                // 3. Промт
                SettingsAccordionCard(
                    title = AccordionSection.PROMPT.title,
                    expanded = expandedState[AccordionSection.PROMPT] == true,
                    onToggle = {
                        expandedState[AccordionSection.PROMPT] = expandedState[AccordionSection.PROMPT] != true
                    },
                    testTag = "accordion_prompt",
                ) {
                    PromptAccordionSectionContent(
                        prefs = prefs,
                        injectRagContext = uiState.injectRagContext,
                        lastRagChunkCount = uiState.lastRagChunkCount,
                        ragChunkCountInDb = memoryState.ragChunkCount,
                        onUpdatePrefs = updatePrefs,
                        onToggleRag = benchmarkViewModel::toggleInjectRagContext,
                        onPickAgentsFile = { agentsFilePicker.launch(arrayOf("text/*", "application/octet-stream")) },
                        onPickRagFile = { ragFilePicker.launch(arrayOf("text/*", "application/json", "application/xml")) },
                        onReindexHelp = memoryViewModel::reindexDefaultHelp,
                    )
                }

                // 4. Голос и звук
                SettingsAccordionCard(
                    title = AccordionSection.VOICE.title,
                    expanded = expandedState[AccordionSection.VOICE] == true,
                    onToggle = {
                        expandedState[AccordionSection.VOICE] = expandedState[AccordionSection.VOICE] != true
                    },
                    testTag = "accordion_voice",
                ) {
                    TtsSectionCard(
                        ttsState = uiState.ttsState,
                        onToggleEnabled = benchmarkViewModel::setTtsEnabled,
                        onSelectVoiceMode = benchmarkViewModel::requestTtsVoiceMode,
                        onRateChange = benchmarkViewModel::setTtsSpeechRate,
                        onPitchChange = benchmarkViewModel::setTtsPitch,
                        onTestVoice = benchmarkViewModel::testTtsVoice,
                        onOpenTtsSettings = benchmarkViewModel::openTtsSettings,
                    )

                    HorizontalDivider(color = TitaniumBorder)

                    SettingsToggleRow(
                        title = "Фоновый вызов по имени (Wake-Word)",
                        subtitle = "По умолчанию выключено. Конфиг для фонового сервиса Vosk.",
                        checked = prefs.wakeWordEnabled,
                        onCheckedChange = { updatePrefs(prefs.copy(wakeWordEnabled = it)) },
                        testTag = "toggle_wake_word",
                    )

                    if (prefs.wakeWordEnabled) {
                        OutlinedTextField(
                            value = prefs.wakeWordPhrase,
                            onValueChange = { updatePrefs(prefs.copy(wakeWordPhrase = it)) },
                            label = { Text("Позывной") },
                            singleLine = true,
                            colors = obsidianTextFieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("wake_word_phrase_input"),
                        )
                    }

                    SettingsToggleRow(
                        title = "Парящие ответы поверх окон (Overlay HUD)",
                        subtitle = "Компактная карточка ответа при вызове из фона",
                        checked = prefs.overlayHudEnabled,
                        onCheckedChange = { updatePrefs(prefs.copy(overlayHudEnabled = it)) },
                        testTag = "toggle_overlay_hud",
                    )
                }

                // 5. Память
                SettingsAccordionCard(
                    title = AccordionSection.MEMORY.title,
                    expanded = expandedState[AccordionSection.MEMORY] == true,
                    onToggle = {
                        expandedState[AccordionSection.MEMORY] = expandedState[AccordionSection.MEMORY] != true
                        if (expandedState[AccordionSection.MEMORY] == true) {
                            memoryViewModel.reloadEntries()
                        }
                    },
                    testTag = "accordion_memory",
                ) {
                    MemoryAccordionSectionContent(
                        uiState = memoryState,
                        autoDraftsEnabled = prefs.autoDraftsEnabled,
                        onToggleAutoDrafts = { updatePrefs(prefs.copy(autoDraftsEnabled = it)) },
                        onSyncMemory = memoryViewModel::onSyncMemory,
                        onSelectConflictMode = memoryViewModel::selectConflictMode,
                        onResolveConflict = memoryViewModel::resolveConflict,
                        onSearchQueryChange = memoryViewModel::updateSearchQuery,
                        onAddMemoryNote = memoryViewModel::addMemoryNote,
                        onConfirmStaging = memoryViewModel::confirmStagingEntry,
                        onDeleteStaging = memoryViewModel::deleteStagingEntry,
                        onDeleteEntry = memoryViewModel::deleteMemoryEntry,
                        onRunGc = memoryViewModel::runGarbageCollection,
                    )
                }

                // 6. Про-актив
                SettingsAccordionCard(
                    title = AccordionSection.PROACTIVE.title,
                    expanded = expandedState[AccordionSection.PROACTIVE] == true,
                    onToggle = {
                        expandedState[AccordionSection.PROACTIVE] = expandedState[AccordionSection.PROACTIVE] != true
                    },
                    testTag = "accordion_proactive",
                ) {
                    ProactiveAccordionContent(
                        prefs = prefs,
                        onUpdatePrefs = updatePrefs,
                    )
                }

                // 7. Сеть и интеграции
                SettingsAccordionCard(
                    title = AccordionSection.NETWORK.title,
                    expanded = expandedState[AccordionSection.NETWORK] == true,
                    onToggle = {
                        expandedState[AccordionSection.NETWORK] = expandedState[AccordionSection.NETWORK] != true
                    },
                    testTag = "accordion_network",
                ) {
                    PcAgentSectionCard(
                        chatTarget = uiState.chatTarget,
                        pcState = uiState.pcState,
                        isGenerating = uiState.isGenerating,
                        onSelectTarget = benchmarkViewModel::selectChatTarget,
                        onHostChange = benchmarkViewModel::updatePcHost,
                        onTokenDraftChange = benchmarkViewModel::updatePcTokenDraft,
                        onSaveToken = benchmarkViewModel::savePcToken,
                        onClearToken = benchmarkViewModel::clearPcToken,
                        onTestConnection = benchmarkViewModel::testPcConnection,
                    )
                }

                // 8. Экспериментальные функции
                SettingsAccordionCard(
                    title = AccordionSection.EXPERIMENTAL.title,
                    expanded = expandedState[AccordionSection.EXPERIMENTAL] == true,
                    onToggle = {
                        expandedState[AccordionSection.EXPERIMENTAL] = expandedState[AccordionSection.EXPERIMENTAL] != true
                    },
                    testTag = "accordion_experimental",
                ) {
                    ExperimentalAccordionContent(
                        prefs = prefs,
                        onUpdatePrefs = updatePrefs,
                        onDisableAll = {
                            updatePrefs(prefsStore.disableAllExperimental(prefs))
                            benchmarkViewModel.notifyMessage("Все экспериментальные функции отключены.")
                        },
                    )
                }

                // 9. О программе
                SettingsAccordionCard(
                    title = AccordionSection.ABOUT.title,
                    expanded = expandedState[AccordionSection.ABOUT] == true,
                    onToggle = {
                        expandedState[AccordionSection.ABOUT] = expandedState[AccordionSection.ABOUT] != true
                    },
                    testTag = "accordion_about",
                ) {
                    AboutAccordionContent(
                        onCopyDiagnostics = {
                            val report = benchmarkViewModel.buildDiagnosticReport()
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("Sovereign Shell S Report", report))
                            benchmarkViewModel.notifyMessage(reportCopiedMsg)
                        },
                    )
                }

                Spacer(Modifier.height(24.dp))
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        )
    }
}

@Composable
private fun SettingsTopHeader(
    isPcMode: Boolean,
    onBack: () -> Unit,
) {
    val badgeColor = if (isPcMode) AmberWarmup else EmeraldReady
    val badgeText = if (isPcMode) "PC AGENT" else "OFF-GRID"

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .background(OledBlack)
            .padding(horizontal = 6.dp),
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .testTag("settings_back_button"),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Назад",
                tint = TextPrimary,
                modifier = Modifier.size(22.dp),
            )
        }

        Text(
            text = "Настройки",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = TextPrimary,
            modifier = Modifier.align(Alignment.Center),
        )

        Row(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(badgeColor),
            )
            Text(
                text = badgeText,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 11.sp,
                    letterSpacing = 0.6.sp,
                ),
                color = badgeColor,
            )
        }
    }
}
