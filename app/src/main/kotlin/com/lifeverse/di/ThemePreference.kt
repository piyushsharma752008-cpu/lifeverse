package com.lifeverse.di

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** User-selectable UI theme preference persisted across sessions. */
enum class ThemeMode(val label: String) {
  SYSTEM("System"),
  LIGHT("Light"),
  DARK("Dark"),
}

/** Abstraction for reading and persisting [ThemeMode] cleanly in tests and production. */
interface ThemePreferenceStore {
  val themeMode: StateFlow<ThemeMode>
  fun setThemeMode(mode: ThemeMode)
}

/** [ThemePreferenceStore] backed by Android [android.content.SharedPreferences]. */
class ThemePrefs(context: Context) : ThemePreferenceStore {
  private val prefs =
    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  private val _themeMode = MutableStateFlow(readStoredMode())
  override val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

  override fun setThemeMode(mode: ThemeMode) {
    prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
    _themeMode.value = mode
  }

  private fun readStoredMode(): ThemeMode {
    val raw = prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name) ?: ThemeMode.SYSTEM.name
    return ThemeMode.entries.firstOrNull { it.name == raw } ?: ThemeMode.SYSTEM
  }

  private companion object {
    const val PREFS_NAME = "lifeverse_preferences"
    const val KEY_THEME_MODE = "theme_mode"
  }
}
