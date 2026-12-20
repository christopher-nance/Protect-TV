package io.github.jezdd.protecttv

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

class MainActivity : ComponentActivity() {

    /** Video only plays while the app is on screen; leaving the app stops all streams. */
    private var inForeground by mutableStateOf(true)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A camera wall shouldn't let the TV fall asleep.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Certificate pins are persisted, so the console is recognised across restarts.
        ConsoleHttp.init(applicationContext)
        val store = SettingsStore(this)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = TvColors.Accent,
                    background = TvColors.Background,
                    surface = TvColors.Background,
                )
            ) {
                var settings by remember { mutableStateOf(store.load()) }
                val save: (AppSettings) -> Unit = {
                    store.save(it)
                    settings = it
                }

                Surface(modifier = Modifier.fillMaxSize(), color = TvColors.Background) {
                    if (!settings.isConfigured) {
                        // First-time setup: the only screen without the tab bar.
                        SettingsScreen(initial = settings, canCancel = false, onSave = save, onCancel = {})
                    } else {
                        // Tabs, sections and the shared camera list / network monitor. It stays
                        // composed in the background so nothing is refetched on return, but
                        // shows, plays and polls nothing while inForeground is false.
                        AppRoot(settings = settings, inForeground = inForeground, onSaveSettings = save)
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        inForeground = true
    }

    override fun onStop() {
        inForeground = false
        super.onStop()
    }
}
