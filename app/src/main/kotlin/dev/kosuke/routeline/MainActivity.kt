package dev.kosuke.routeline

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.kosuke.routeline.state.AppViewModel
import dev.kosuke.routeline.support.AppLanguage
import dev.kosuke.routeline.support.AppearanceMode
import dev.kosuke.routeline.ui.RootScreen
import dev.kosuke.routeline.ui.theme.RoutelineTheme

/**
 * Main launcher activity hosting Routeline's offline MapLibre map and live transit sheets.
 */
class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val appViewModel: AppViewModel = viewModel()
            val uiState by appViewModel.model.uiState.collectAsState()

            LaunchedEffect(Unit) {
                val activeTag = AppCompatDelegate.getApplicationLocales().toLanguageTags()
                val osLang = AppLanguage.fromTag(activeTag)
                if (osLang != appViewModel.model.preferencesStore.values.language) {
                    appViewModel.model.preferencesStore.update { it.copy(language = osLang) }
                }
            }

            val systemDark = isSystemInDarkTheme()
            val darkTheme = when (uiState.preferences.appearanceMode) {
                AppearanceMode.DARK -> true
                AppearanceMode.LIGHT -> false
                AppearanceMode.SYSTEM -> systemDark
            }
            RoutelineTheme(darkTheme = darkTheme) {
                RootScreen(model = appViewModel.model)
            }
        }
    }
}

/** Applies the selected per-app [AppLanguage] via AndroidX [AppCompatDelegate]. */
fun applyAppLanguage(language: AppLanguage) {
    val locales = if (language.localeTag.isEmpty()) {
        LocaleListCompat.getEmptyLocaleList()
    } else {
        LocaleListCompat.forLanguageTags(language.localeTag)
    }
    if (AppCompatDelegate.getApplicationLocales().toLanguageTags() != locales.toLanguageTags()) {
        AppCompatDelegate.setApplicationLocales(locales)
    }
}
