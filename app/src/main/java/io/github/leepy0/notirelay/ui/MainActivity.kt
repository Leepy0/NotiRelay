package io.github.leepy0.notirelay.ui

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leepy0.notirelay.data.Prefs
import io.github.leepy0.notirelay.ui.theme.NotiRelayTheme

class MainActivity : ComponentActivity() {

    companion object {
        /** 새 버전 알림에서 들어오면 설정 화면을 연다 */
        const val EXTRA_OPEN_SETTINGS = "open_settings"
    }

    private val openSettings = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)
        val app = applicationContext
        setContent {
            val state by Prefs.flow(app).collectAsStateWithLifecycle()
            val dark = when (state.theme) {
                "light" -> false
                "dark" -> true
                else -> isSystemInDarkTheme()
            }
            // 테마를 직접 고른 경우에도 시스템 바 아이콘 색이 화면 밝기와 맞도록 다시 맞춘다
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                )
                onDispose {}
            }
            NotiRelayTheme(dark = dark) {
                AppRoot(
                    openSettings = openSettings.value,
                    onOpenSettingsHandled = { openSettings.value = false },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_SETTINGS, false) == true) openSettings.value = true
    }
}
