package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.BenchmarkScreen
import com.example.ui.BenchmarkViewModel
import com.example.ui.screens.MemoryScreen
import com.example.ui.theme.SovereignShellSTheme
import com.example.viewmodel.MemoryViewModel

private enum class AppRootTab(val label: String) {
  BENCHMARK("Чат"),
  MEMORY("Память")
}

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      SovereignShellSTheme {
        val benchmarkViewModel: BenchmarkViewModel = viewModel()
        val memoryViewModel: MemoryViewModel = viewModel()
        val memoryUiState by memoryViewModel.uiState.collectAsStateWithLifecycle()
        val memorySnackbarHostState = remember { SnackbarHostState() }
        var activeTab by rememberSaveable { mutableStateOf(AppRootTab.BENCHMARK) }

        BackHandler(enabled = activeTab == AppRootTab.MEMORY) {
          activeTab = AppRootTab.BENCHMARK
        }

        LaunchedEffect(activeTab) {
          if (activeTab == AppRootTab.MEMORY) {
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

        Scaffold(
          modifier = Modifier.fillMaxSize(),
          containerColor = MaterialTheme.colorScheme.background,
          contentWindowInsets = WindowInsets.safeDrawing,
          snackbarHost = {
            if (activeTab == AppRootTab.MEMORY) {
              SnackbarHost(hostState = memorySnackbarHostState)
            }
          },
          bottomBar = {
            NavigationBar(
              containerColor = MaterialTheme.colorScheme.surface,
              contentColor = MaterialTheme.colorScheme.onSurface
            ) {
              NavigationBarItem(
                selected = activeTab == AppRootTab.BENCHMARK,
                onClick = { activeTab = AppRootTab.BENCHMARK },
                icon = {
                  Icon(
                    imageVector = if (activeTab == AppRootTab.BENCHMARK) {
                      Icons.Rounded.ChatBubble
                    } else {
                      Icons.Outlined.ChatBubbleOutline
                    },
                    contentDescription = "Чат"
                  )
                },
                label = { Text(AppRootTab.BENCHMARK.label) },
                modifier = Modifier.testTag("tab_benchmark")
              )
              NavigationBarItem(
                selected = activeTab == AppRootTab.MEMORY,
                onClick = { activeTab = AppRootTab.MEMORY },
                icon = {
                  Icon(
                    imageVector = if (activeTab == AppRootTab.MEMORY) {
                      Icons.Rounded.Psychology
                    } else {
                      Icons.Outlined.Psychology
                    },
                    contentDescription = "Память"
                  )
                },
                label = { Text(AppRootTab.MEMORY.label) },
                modifier = Modifier.testTag("tab_memory")
              )
            }
          }
        ) { innerPadding ->
          Box(
            modifier = Modifier
              .fillMaxSize()
              .padding(innerPadding)
          ) {
            when (activeTab) {
              AppRootTab.BENCHMARK -> BenchmarkScreen(
                viewModel = benchmarkViewModel,
                respectSafeDrawingInsets = false
              )
              AppRootTab.MEMORY -> MemoryScreen(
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
                onSearchQueryChange = memoryViewModel::updateSearchQuery
              )
            }
          }
        }
      }
    }
  }
}
