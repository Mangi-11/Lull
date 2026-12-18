package io.github.mangi.lull.settings

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue

class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LullSettingsRepository.ensureInitialized()
        val page = SettingsPage.fromKey(intent.getStringExtra(EXTRA_PAGE))
        enableEdgeToEdge()
        setContent {
            val darkTheme = isSystemInDarkTheme()
            DisposableEffect(darkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(
                        Color.TRANSPARENT,
                        Color.TRANSPARENT,
                    ) { darkTheme },
                    navigationBarStyle = SystemBarStyle.auto(
                        Color.TRANSPARENT,
                        Color.TRANSPARENT,
                    ) { darkTheme },
                )
                onDispose {}
            }
            SettingsTheme(darkTheme = darkTheme) {
                val uiState by LullSettingsRepository.uiState.collectAsState()
                LullSettingsScreen(
                    page = page,
                    uiState = uiState,
                    onBack = ::finish,
                    onOpenPage = { target -> startActivity(createIntent(this, target)) },
                )
            }
        }
    }

    companion object {
        private const val EXTRA_PAGE = "lull_settings_page"

        fun createIntent(context: Context, page: SettingsPage): Intent =
            Intent(context, SettingsActivity::class.java).putExtra(EXTRA_PAGE, page.key)
    }
}

