package com.example

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.BenchmarkViewModel
import com.example.ui.screens.MainOrbScreen
import com.example.ui.screens.MemoryScreen
import com.example.ui.screens.SettingsAccordionScreen
import com.example.ui.screens.SettingsSection
import com.example.ui.theme.BioluminescentCyan
import com.example.ui.theme.OledBlack
import com.example.ui.theme.SovereignShellSTheme
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TitaniumBorder
import com.example.viewmodel.MemoryViewModel

private enum class RootDestination {
  ORB,
  SETTINGS,
  MEMORY,
}

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
      navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
    )
    setContent {
      SovereignShellSTheme(darkTheme = true) {
        val benchmarkViewModel: BenchmarkViewModel = viewModel()
        val memoryViewModel: MemoryViewModel = viewModel()
        val memoryUiState by memoryViewModel.uiState.collectAsStateWithLifecycle()
        val memorySnackbarHostState = remember { SnackbarHostState() }
        val lifecycleOwner = LocalLifecycleOwner.current
        var destination by rememberSaveable { mutableStateOf(RootDestination.ORB) }
        var settingsInitialSection by rememberSaveable { mutableStateOf(SettingsSection.MODEL) }

        DisposableEffect(lifecycleOwner, benchmarkViewModel) {
          val observer = LifecycleEventObserver { _, event ->
            when (event) {
              Lifecycle.Event.ON_START -> benchmarkViewModel.onAppForegroundChanged(true)
              Lifecycle.Event.ON_STOP -> benchmarkViewModel.onAppForegroundChanged(false)
              else -> Unit
            }
          }
          lifecycleOwner.lifecycle.addObserver(observer)
          if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            benchmarkViewModel.onAppForegroundChanged(true)
          }
          onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            benchmarkViewModel.onAppForegroundChanged(false)
          }
        }

        BackHandler(enabled = destination != RootDestination.ORB) {
          destination = when (destination) {
            RootDestination.MEMORY -> RootDestination.ORB
            RootDestination.SETTINGS -> RootDestination.ORB
            RootDestination.ORB -> RootDestination.ORB
          }
        }

        LaunchedEffect(destination) {
          if (destination == RootDestination.MEMORY) {
            memoryViewModel.reloadEntries()
          }
        }

        LaunchedEffect(memoryUiState.message) {
          val msg = memoryUiState.message
          if (!msg.isNullOrBlank()) {
            memorySnackbarHostState.showSnackbar(msg)
            memoryViewModel.consumeMessage()
          }
        }

        when (destination) {
          RootDestination.ORB -> {
            MainOrbScreen(
              viewModel = benchmarkViewModel,
              onOpenSettings = {
                settingsInitialSection = SettingsSection.MODEL
                destination = RootDestination.SETTINGS
              },
              onOpenModelsSettings = {
                settingsInitialSection = SettingsSection.MODEL
                destination = RootDestination.SETTINGS
              },
              onOpenMemory = { destination = RootDestination.MEMORY },
            )
          }

          RootDestination.SETTINGS -> {
            Column(
              modifier = Modifier
                .fillMaxSize()
                .background(OledBlack)
                .windowInsetsPadding(WindowInsets.safeDrawing),
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .height(52.dp)
                  .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                IconButton(
                  onClick = { destination = RootDestination.ORB },
                  modifier = Modifier.testTag("settings_back_button"),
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
                  style = MaterialTheme.typography.titleMedium,
                  color = TextPrimary,
                )
                IconButton(
                  onClick = { destination = RootDestination.MEMORY },
                  modifier = Modifier.testTag("settings_open_memory_button"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Psychology,
                    contentDescription = "Память",
                    tint = BioluminescentCyan,
                    modifier = Modifier.size(22.dp),
                  )
                }
              }
              HorizontalDivider(color = TitaniumBorder)
              Box(modifier = Modifier.weight(1f)) {
                SettingsAccordionScreen(
                  benchmarkViewModel = benchmarkViewModel,
                  memoryViewModel = memoryViewModel,
                  initialSection = settingsInitialSection,
                  onOpenMemory = { destination = RootDestination.MEMORY },
                )
              }
            }
          }

          RootDestination.MEMORY -> {
            Scaffold(
              modifier = Modifier.fillMaxSize(),
              containerColor = OledBlack,
              contentWindowInsets = WindowInsets.safeDrawing,
              snackbarHost = { SnackbarHost(hostState = memorySnackbarHostState) },
              topBar = {
                Column(modifier = Modifier.background(OledBlack)) {
                  Row(
                    modifier = Modifier
                      .fillMaxWidth()
                      .height(52.dp)
                      .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    IconButton(
                      onClick = { destination = RootDestination.ORB },
                      modifier = Modifier.testTag("memory_back_button"),
                    ) {
                      Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Назад",
                        tint = TextPrimary,
                        modifier = Modifier.size(22.dp),
                      )
                    }
                    Text(
                      text = "Память (FTS5)",
                      style = MaterialTheme.typography.titleMedium,
                      color = TextPrimary,
                    )
                  }
                  HorizontalDivider(color = TitaniumBorder)
                }
              },
            ) { innerPadding ->
              Box(
                modifier = Modifier
                  .fillMaxSize()
                  .padding(innerPadding),
              ) {
                MemoryScreen(
                  uiState = memoryUiState,
                  onSyncMemory = memoryViewModel::onSyncMemory,
                  onReindexHelp = memoryViewModel::reindexDefaultHelp,
                  onSelectConflictMode = memoryViewModel::selectConflictMode,
                  onResolveConflict = memoryViewModel::resolveConflict,
                  onAddMemoryNote = memoryViewModel::addMemoryNote,
                  onDeleteMemory = memoryViewModel::deleteMemoryEntry,
                  onConfirmStaging = memoryViewModel::confirmStagingEntry,
                  onDeleteStaging = memoryViewModel::deleteStagingEntry,
                  onShowMessage = memoryViewModel::notifyMessage,
                  onSearchQueryChange = memoryViewModel::updateSearchQuery,
                )
              }
            }
          }
        }
      }
    }
  }
}
