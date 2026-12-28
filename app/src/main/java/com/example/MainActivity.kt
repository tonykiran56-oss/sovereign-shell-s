package com.example

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.BenchmarkViewModel
import com.example.ui.screens.MainOrbScreen
import com.example.ui.screens.MemoryScreen
import com.example.ui.screens.SettingsAccordionScreen
import com.example.ui.screens.SettingsPrefsStore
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
        val context = LocalContext.current
        val benchmarkViewModel: BenchmarkViewModel = viewModel()
        val memoryViewModel: MemoryViewModel = viewModel()
        val memoryUiState by memoryViewModel.uiState.collectAsStateWithLifecycle()
        val memorySnackbarHostState = remember { SnackbarHostState() }
        val settingsStore = remember(context) { SettingsPrefsStore(context) }
        var settingsPrefs by remember { mutableStateOf(settingsStore.load()) }
        var destination by rememberSaveable { mutableStateOf(RootDestination.ORB) }

        BackHandler(enabled = destination != RootDestination.ORB) {
          destination = when (destination) {
            RootDestination.MEMORY -> RootDestination.SETTINGS
            RootDestination.SETTINGS -> RootDestination.ORB
            RootDestination.ORB -> RootDestination.ORB
          }
        }

        LaunchedEffect(destination) {
          if (destination == RootDestination.MEMORY || destination == RootDestination.SETTINGS) {
            memoryViewModel.reloadEntries()
            settingsPrefs = settingsStore.load()
          }
        }

        LaunchedEffect(memoryUiState.message) {
          val msg = memoryUiState.message
          if (!msg.isNullOrBlank() && destination != RootDestination.SETTINGS) {
            if (destination == RootDestination.ORB) {
              benchmarkViewModel.notifyMessage(msg)
              memoryViewModel.consumeMessage()
            } else {
              memorySnackbarHostState.showSnackbar(msg)
              memoryViewModel.consumeMessage()
            }
          }
        }

        when (destination) {
          RootDestination.ORB -> {
            MainOrbScreen(
              viewModel = benchmarkViewModel,
              voiceInputEnabled = settingsPrefs.voiceInputEnabled,
              onAttachRagFile = { fileName, content ->
                memoryViewModel.indexFileDocument(fileName, content)
              },
              onOpenSettings = { destination = RootDestination.SETTINGS },
            )
          }

          RootDestination.SETTINGS -> {
            SettingsAccordionScreen(
              benchmarkViewModel = benchmarkViewModel,
              memoryViewModel = memoryViewModel,
              onBack = { destination = RootDestination.ORB },
              onPrefsChanged = { updated -> settingsPrefs = updated },
            )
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
                      onClick = { destination = RootDestination.SETTINGS },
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
