package dev.kosuke.routeline

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.kosuke.routeline.core.RoutelineCore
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

/**
 * Initial edge-to-edge placeholder screen retained for preview and compatibility.
 */
@Composable
fun RoutelinePlaceholderScreen(modifier: Modifier = Modifier) {
    Scaffold(modifier = modifier.fillMaxSize()) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = RoutelineCore.APP_NAME,
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = stringResource(R.string.app_tagline),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}
