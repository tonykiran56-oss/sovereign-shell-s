package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.BenchmarkScreen
import com.example.ui.BenchmarkViewModel
import com.example.ui.theme.SovereignShellSTheme

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      SovereignShellSTheme {
        val benchmarkViewModel: BenchmarkViewModel = viewModel()
        BenchmarkScreen(viewModel = benchmarkViewModel)
      }
    }
  }
}
