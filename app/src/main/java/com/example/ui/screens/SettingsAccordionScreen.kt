package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.model.ChatTarget
import com.example.model.EngineState
import com.example.model.SttEngine
import com.example.ui.BenchmarkViewModel
import com.example.ui.components.AboutSettingsSectionBody
import com.example.ui.components.BackendSectionCard
import com.example.ui.components.ChatModeSectionCard
import com.example.ui.components.GenerationParamsCard
import com.example.ui.components.MemorySettingsSectionBody
import com.example.ui.components.MetricsSectionCard
import com.example.ui.components.ModelSectionCard
import com.example.ui.components.ModelsFolderCard
import com.example.ui.components.PcAgentSectionCard
import com.example.ui.components.ProactiveSettingsCard
import com.example.ui.components.PromptSettingsSectionBody
import com.example.ui.components.SttSectionCard
import com.example.ui.components.TtsSectionCard
import com.example.ui.components.obsidianBevel
import com.example.ui.theme.BioluminescentCyan
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.OledBlack
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.viewmodel.MemoryViewModel

enum class SettingsSection(val title: String) {
    MODEL("Модель"),
    ENGINE("Движок"),
    PROMPT("Промт"),
    VOICE_AUDIO("Голос и звук"),
    MEMORY("Память"),
    NETWORK_PC("Сеть и интеграции (PC Agent)"),
    ABOUT("О программе"),
}

/**
 * Stage R3 single-open 7-section accordion Settings screen.
 * Preserves every existing setting/control without placeholders or new permissions.
 */
@Composable
fun SettingsAccordionScreen(
    benchmarkViewModel: BenchmarkViewModel,
    memoryViewModel: MemoryViewModel,
    onOpenMemory: () -> Unit,
    modifier: Modifier = Modifier,
    initialSection: SettingsSection = SettingsSection.MODEL,
) {
    val uiState by benchmarkViewModel.uiState.collectAsStateWithLifecycle()
    val memoryState by memoryViewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scrollState = rememberScrollState()
    val reportCopiedMsg = stringResource(R.string.msg_report_copied)

    var expandedSection by rememberSaveable(initialSection) {
        mutableStateOf<SettingsSection?>(initialSection)
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            benchmarkViewModel.importModel(uri)
        }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            benchmarkViewModel.onModelsFolderSelected(uri)
        }
    }

    val agentsFolderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            benchmarkViewModel.onAgentsFolderSelected(uri)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                benchmarkViewModel.refreshTtsIfUnavailable()
                memoryViewModel.reloadEntries()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(expandedSection) {
        if (expandedSection == SettingsSection.MEMORY) {
            memoryViewModel.reloadEntries()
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

    val modelInstalled = !uiState.localModel.absolutePath.isNullOrBlank()
    val modelSubtitle = "${uiState.modelSpec.displayName} · ${if (modelInstalled) "скачана" else "не скачана"}"
    val engineBaseSubtitle = when (val st = uiState.engineState) {
        EngineState.Unloaded -> "${uiState.selectedBackend.label} · выгружен"
        is EngineState.Loading -> "${st.backend.label} · загрузка…"
        is EngineState.Ready -> "${st.backend.label} · готов"
        is EngineState.Generating -> "${st.backend.label} · генерация"
        is EngineState.Error -> "${st.backend.label} · ошибка"
    }
    val engineSubtitle = if (uiState.proactiveSettings.enabled) {
        "$engineBaseSubtitle · Про-актив вкл."
    } else {
        engineBaseSubtitle
    }
    val promptSubtitle = buildString {
        if (uiState.systemPrompt.isBlank()) {
            append("По умолчанию · ${uiState.activeMode.label}")
        } else {
            append("Свой промт · ${uiState.systemPrompt.trim().length} симв.")
        }
        if (uiState.isAgentsMdActive) {
            append(" · AGENTS")
        }
    }
    val sttLabel = if (uiState.sttState.selectedEngine == SttEngine.VOSK_OFFLINE) "Vosk" else "Android STT"
    val voiceSubtitle = "${if (uiState.ttsState.enabled) "TTS вкл." else "TTS выкл."} · $sttLabel"
    val memorySubtitle = "${if (memoryState.fts5Ready) "FTS5" else "Okapi BM25"} · ${memoryState.memoryEntries.size} зап."
    val networkSubtitle = if (uiState.chatTarget == ChatTarget.PC) {
        if (uiState.pcState.isReachable) "ПК · на связи" else "ПК · не проверен"
    } else {
        "Телефон (офлайн)"
    }
    val aboutSubtitle = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"

    val copyToClipboard: (String, String) -> Unit = { label, text ->
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        benchmarkViewModel.notifyMessage(reportCopiedMsg)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(OledBlack),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .verticalScroll(scrollState)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SettingsSection.entries.forEach { section ->
                val isExpanded = expandedSection == section
                val (icon, subtitle) = when (section) {
                    SettingsSection.MODEL -> Icons.Rounded.AutoAwesome to modelSubtitle
                    SettingsSection.ENGINE -> Icons.Outlined.Memory to engineSubtitle
                    SettingsSection.PROMPT -> Icons.Rounded.Tune to promptSubtitle
                    SettingsSection.VOICE_AUDIO -> Icons.Rounded.GraphicEq to voiceSubtitle
                    SettingsSection.MEMORY -> Icons.Outlined.Psychology to memorySubtitle
                    SettingsSection.NETWORK_PC -> Icons.Rounded.Hub to networkSubtitle
                    SettingsSection.ABOUT -> Icons.Outlined.Info to aboutSubtitle
                }

                SettingsAccordionCard(
                    section = section,
                    icon = icon,
                    subtitle = subtitle,
                    expanded = isExpanded,
                    onToggle = {
                        expandedSection = if (isExpanded) null else section
                    },
                ) {
                    when (section) {
                        SettingsSection.MODEL -> Column(
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            ChatModeSectionCard(
                                catalog = uiState.modelCatalog,
                                activeMode = uiState.activeMode,
                                modeModelAssignments = uiState.modeModelAssignments,
                                localModelsById = uiState.localModelsById,
                                engineState = uiState.engineState,
                                isGenerating = uiState.isGenerating,
                                isTransferring = uiState.isTransferring,
                                onSelectMode = benchmarkViewModel::selectChatMode,
                                onAssignModel = benchmarkViewModel::assignModelToCurrentMode,
                                onDownloadActiveModel = { benchmarkViewModel.startOrResumeDownload(false) },
                                totalRamGb = uiState.totalRamGb,
                            )
                            ModelSectionCard(
                                modelSpec = uiState.modelSpec,
                                localModel = uiState.localModel,
                                availableStorageBytes = uiState.availableStorageBytes,
                                transferState = uiState.transferState,
                                onStartOrResumeDownload = benchmarkViewModel::startOrResumeDownload,
                                onPauseDownload = benchmarkViewModel::pauseDownload,
                                onImportClick = { documentPickerLauncher.launch(arrayOf("*/*")) },
                                onDeleteModel = benchmarkViewModel::deleteModelFile,
                                onDeletePartial = benchmarkViewModel::deletePartialFile,
                                onCancelImport = benchmarkViewModel::cancelTransfer,
                                totalRamGb = uiState.totalRamGb,
                            )
                            ModelsFolderCard(
                                folderState = uiState.folderState,
                                transferState = uiState.transferState,
                                isTransferring = uiState.isTransferring,
                                onChooseFolder = { folderPickerLauncher.launch(null) },
                                onRefreshFolder = benchmarkViewModel::refreshModelsFolder,
                                onImportEntry = benchmarkViewModel::importFolderModel,
                                onCancelImport = benchmarkViewModel::cancelTransfer,
                            )
                        }

                        SettingsSection.ENGINE -> Column(
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            BackendSectionCard(
                                selectedBackend = uiState.selectedBackend,
                                engineState = uiState.engineState,
                                canLoadModel = modelInstalled && !uiState.isTransferring,
                                onSelectBackend = benchmarkViewModel::selectBackend,
                                onLoadEngine = { benchmarkViewModel.loadEngine() },
                                onUnloadEngine = benchmarkViewModel::unloadEngine,
                                onSwitchToCpu = benchmarkViewModel::switchToCpuAndLoad,
                                allowedBackends = uiState.allowedBackends,
                                restrictionNote = uiState.backendRestrictionNote,
                            )
                            GenerationParamsCard(
                                params = uiState.generationParams,
                                activeMode = uiState.activeMode,
                                isGenerating = uiState.isGenerating,
                                onUpdateParams = benchmarkViewModel::updateGenerationParams,
                                onResetParams = benchmarkViewModel::resetGenerationParams,
                                autoContextTokens = com.example.model.DeviceRamHelper.autoContextSizeForModel(
                                    totalRamGb = uiState.totalRamGb,
                                    modelFileName = uiState.modelSpec.fileName,
                                    modelSizeBytes = uiState.modelSpec.expectedSizeBytes,
                                ),
                            )
                            MetricsSectionCard(
                                metrics = uiState.metrics,
                                onCopyReport = {
                                    copyToClipboard(
                                        "Sovereign Shell S Report",
                                        benchmarkViewModel.buildDiagnosticReport(),
                                    )
                                },
                            )
                            ProactiveSettingsCard(
                                settings = uiState.proactiveSettings,
                                onUpdateSettings = benchmarkViewModel::updateProactiveSettings,
                            )
                        }

                        SettingsSection.PROMPT -> PromptSettingsSectionBody(
                            activeMode = uiState.activeMode,
                            systemPrompt = uiState.systemPrompt,
                            injectRagContext = uiState.injectRagContext,
                            lastRagChunkCount = uiState.lastRagChunkCount,
                            isGenerating = uiState.isGenerating,
                            agentsMdEnabled = uiState.agentsMdEnabled,
                            agentsMdFolderName = uiState.agentsMdFolderName,
                            agentsMdContentLength = uiState.agentsMdContent.length,
                            agentsMdTruncated = uiState.agentsMdTruncated,
                            agentsMdStatusMessage = uiState.agentsMdStatusMessage,
                            autoCompressEnabled = uiState.autoCompressEnabled,
                            onSystemPromptChange = benchmarkViewModel::updateSystemPrompt,
                            onClearSystemPrompt = benchmarkViewModel::clearSystemPrompt,
                            onToggleAgentsMd = benchmarkViewModel::toggleAgentsMdEnabled,
                            onChooseAgentsFolder = { agentsFolderPickerLauncher.launch(null) },
                            onClearAgentsFolder = benchmarkViewModel::clearAgentsFolder,
                            onToggleAutoCompress = benchmarkViewModel::toggleAutoCompress,
                        )

                        SettingsSection.VOICE_AUDIO -> Column(
                            verticalArrangement = Arrangement.spacedBy(12.dp),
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
                            SttSectionCard(
                                sttState = uiState.sttState,
                                onSelectEngine = benchmarkViewModel::selectSttEngine,
                                onToggleAutoSend = benchmarkViewModel::setAutoSendVoice,
                                onDownloadVosk = benchmarkViewModel::downloadVoskModel,
                                onCancelVoskDownload = benchmarkViewModel::cancelVoskDownload,
                                onDeleteVosk = benchmarkViewModel::deleteVoskModel,
                            )
                        }

                        SettingsSection.MEMORY -> MemorySettingsSectionBody(
                            memoryState = memoryState,
                            injectRagContext = uiState.injectRagContext,
                            readmeIndexingEnabled = uiState.readmeIndexingEnabled,
                            onToggleInjectRag = benchmarkViewModel::toggleInjectRagContext,
                            onToggleReadmeIndexing = benchmarkViewModel::toggleReadmeIndexing,
                            onSelectConflictMode = memoryViewModel::selectConflictMode,
                            onSyncMemory = memoryViewModel::onSyncMemory,
                            onReindexHelp = memoryViewModel::reindexDefaultHelp,
                            onOpenMemoryScreen = onOpenMemory,
                            onDownloadEmbeddingModel = memoryViewModel::downloadEmbeddingModel,
                            onCancelEmbeddingDownload = memoryViewModel::cancelEmbeddingDownload,
                            onDeleteEmbeddingModel = memoryViewModel::deleteEmbeddingModel,
                            onStartEmbeddingIndex = { memoryViewModel.startEmbeddingIndexing(forceRebuild = false) },
                            onCancelEmbeddingIndex = memoryViewModel::cancelEmbeddingIndexing,
                        )

                        SettingsSection.NETWORK_PC -> PcAgentSectionCard(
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

                        SettingsSection.ABOUT -> AboutSettingsSectionBody(
                            catalog = uiState.modelCatalog,
                            onCopyAboutReport = {
                                copyToClipboard(
                                    "Sovereign Shell S",
                                    benchmarkViewModel.buildAboutDiagnosticReport(),
                                )
                            },
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(16.dp),
        )
    }
}

@Composable
private fun SettingsAccordionCard(
    section: SettingsSection,
    icon: ImageVector,
    subtitle: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .obsidianBevel(cornerRadius = 16.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 58.dp)
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onToggle)
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .testTag("settings_section_${section.name.lowercase()}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (expanded) BioluminescentCyan else TextSecondary,
                modifier = Modifier.size(22.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = section.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (expanded) BioluminescentCyan.copy(alpha = 0.85f) else TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "Свернуть" else "Развернуть",
                tint = if (expanded) BioluminescentCyan else TextSecondary,
                modifier = Modifier.size(22.dp),
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 14.dp)
                    .testTag("settings_section_content_${section.name.lowercase()}"),
            ) {
                content()
            }
        }
    }
}
