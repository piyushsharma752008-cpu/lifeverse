package com.lifeverse

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lifeverse.di.AppContainer
import com.lifeverse.ui.LifeverseViewModel
import com.lifeverse.ui.theme.LIFEVERSETheme
import com.lifeverse.ui.theme.resolveDarkTheme

class MainActivity : ComponentActivity() {
  private val appContainer: AppContainer by lazy { AppContainer(applicationContext) }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    enableEdgeToEdge()
    setContent {
      val lifeverseViewModel: LifeverseViewModel = viewModel(factory = appContainer.viewModelFactory())
      val uiState by lifeverseViewModel.uiState.collectAsStateWithLifecycle()
      val isDark = resolveDarkTheme(uiState.themeMode)

      LaunchedEffect(isDark) {
        val barStyle = if (isDark) {
          SystemBarStyle.dark(Color.TRANSPARENT)
        } else {
          SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
      }

      LIFEVERSETheme(darkTheme = isDark) {
        Surface(
          modifier = Modifier.fillMaxSize(),
          color = MaterialTheme.colorScheme.background,
        ) {
          MainNavigation(viewModel = lifeverseViewModel)
        }
      }
    }
  }
}
