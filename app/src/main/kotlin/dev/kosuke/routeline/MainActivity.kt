package dev.kosuke.routeline

import android.annotation.SuppressLint
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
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
    private companion object {
        // The scrims AndroidX uses behind a three-button navigation bar.
        val NAV_LIGHT_SCRIM = Color.argb(0xe6, 0xff, 0xff, 0xff)
        val NAV_DARK_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)
    }

    // Phones stay upright, as the iPhone app does; tablets and unfolded phones turn freely, as the iPad app does.
    @SuppressLint("SourceLockedOrientationActivity")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = if (resources.configuration.smallestScreenWidthDp < 600) {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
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
            // The bar icons have to contrast with the app's theme, which may differ from the phone's.
            LaunchedEffect(darkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { darkTheme },
                    navigationBarStyle = SystemBarStyle.auto(NAV_LIGHT_SCRIM, NAV_DARK_SCRIM) { darkTheme },
                )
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
