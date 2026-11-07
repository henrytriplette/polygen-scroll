package it.triplette.polygenscroll.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import it.triplette.polygenscroll.ui.components.Hairline
import it.triplette.polygenscroll.ui.components.Wordmark
import it.triplette.polygenscroll.ui.components.dotGrid
import it.triplette.polygenscroll.ui.components.monoStyle
import it.triplette.polygenscroll.ui.editor.EditorScreen
import it.triplette.polygenscroll.ui.theme.Pg
import it.triplette.polygenscroll.ui.theme.PgShapes
import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect

@Composable
fun ScrollApp(app: AppState) {
    val c = Pg.colors
    val open = app.openProject
    Box(Modifier.fillMaxSize().background(c.bg)) {
        if (open != null) {
            key(open.id) {
                BackHandler { app.closeEditor() }
                EditorScreen(app, open)
            }
        } else {
            BackHandler(enabled = app.tab != Tab.SCROLLS) { app.tab = Tab.SCROLLS }
            Column(Modifier.fillMaxSize().dotGrid(c.dot)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.statusBars)
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Wordmark("POLYGEN", "SCROLL", Modifier.weight(1f), size = 20.sp)
                }
                key(app.tab) {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        when (app.tab) {
                            Tab.SCROLLS -> ScrollsScreen(app)
                            Tab.TEMPLATES -> TemplatesScreen(app)
                            Tab.SETTINGS -> SettingsScreen(app)
                        }
                    }
                }
                TabBar(app.tab) { app.tab = it }
            }
        }

        app.notice?.let { message ->
            LaunchedEffect(message) {
                delay(4000)
                app.notice = null
            }
            BasicText(
                message,
                Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(bottom = 64.dp, start = 16.dp, end = 16.dp)
                    .clip(PgShapes.Small)
                    .background(c.panel3)
                    .border(1.dp, c.accent, PgShapes.Small)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                style = monoStyle(c.text, 11.sp),
            )
        }
        app.busy?.let { message ->
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)).clickable {},
                contentAlignment = Alignment.Center,
            ) {
                BasicText(message, style = monoStyle(Color.White, 13.sp, bold = true, tracking = 0.14.em))
            }
        }
    }
}

/** Index + name in tracked mono; the selected tab wears the red bar on its top edge. */
@Composable
private fun TabBar(selected: Tab, onSelect: (Tab) -> Unit) {
    val c = Pg.colors
    Column(Modifier.fillMaxWidth().background(c.bg)) {
        Hairline()
        Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars)) {
            Tab.entries.forEach { tab ->
                val on = tab == selected
                Column(
                    Modifier
                        .weight(1f)
                        .clickable(role = Role.Tab) { onSelect(tab) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.fillMaxWidth(0.5f).height(2.dp).background(if (on) c.accent else Color.Transparent))
                    Spacer(Modifier.height(10.dp))
                    BasicText(
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = if (on) c.accent else c.textGhost)) { append(tab.index) }
                            append(" ")
                            append(tab.title.uppercase())
                        },
                        style = monoStyle(if (on) c.text else c.textMute, 10.sp, bold = true, tracking = 0.14.em),
                    )
                    Spacer(Modifier.height(14.dp))
                }
            }
        }
    }
}
