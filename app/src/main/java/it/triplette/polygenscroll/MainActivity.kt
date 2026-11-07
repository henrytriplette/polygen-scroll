package it.triplette.polygenscroll

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import it.triplette.polygenscroll.render.Fonts
import it.triplette.polygenscroll.ui.AppState
import it.triplette.polygenscroll.ui.ScrollApp
import it.triplette.polygenscroll.ui.theme.PgTheme
import it.triplette.polygenscroll.ui.theme.isDark

class MainActivity : ComponentActivity() {
    private lateinit var app: AppState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Fonts.init(this)
        app = AppState(this)
        // The system may kill us behind the photo picker: come back to the same project.
        savedInstanceState?.getString(KEY_OPEN)?.let { app.reopen(it) }
        setContent {
            // System-bar icons follow the app theme, not the system one.
            val dark = isDark(app.theme)
            LaunchedEffect(dark) {
                val bars = if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
                else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(bars, bars)
            }
            PgTheme(app.theme) { ScrollApp(app) }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        app.openProject?.let { outState.putString(KEY_OPEN, it.id) }
    }

    override fun onStop() {
        super.onStop()
        app.flush()
    }

    private companion object {
        const val KEY_OPEN = "open_project"
    }
}
