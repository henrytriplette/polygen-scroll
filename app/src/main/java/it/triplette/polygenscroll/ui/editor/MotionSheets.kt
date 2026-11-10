package it.triplette.polygenscroll.ui.editor

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.triplette.polygenscroll.data.SoundPreview
import it.triplette.polygenscroll.model.Item
import it.triplette.polygenscroll.model.MOTION_LENGTHS
import it.triplette.polygenscroll.model.Motion
import it.triplette.polygenscroll.ui.components.Caption
import it.triplette.polygenscroll.ui.components.Kicker
import it.triplette.polygenscroll.ui.components.PillButton
import it.triplette.polygenscroll.ui.components.Segmented
import it.triplette.polygenscroll.ui.components.ToolChip
import it.triplette.polygenscroll.ui.components.monoStyle
import it.triplette.polygenscroll.ui.theme.Pg
import java.io.File

// --- motion -------------------------------------------------------------------------------------

/** A slow zoom or slide for the selected photo, which turns its panel into a video. */
@Composable
fun MotionSheet(state: EditorState) {
    val photo = state.selected as? Item.Photo ?: return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            Motion.entries.forEach { m -> ToolChip(m.label, { state.setMotion(m) }, active = photo.motion == m) }
        }
        LengthRow(state)
        Caption(
            if (photo.motion == Motion.NONE) "A moving photo makes its panel export as a video. Play shows the move."
            else "Its panel exports as a video. The move runs once over the length, then holds. Play shows it.",
        )
    }
}

/** How long a move takes, which is also how long a panel without a clip runs as video. */
@Composable
private fun LengthRow(state: EditorState) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Kicker("Length", Modifier.width(62.dp))
        Segmented(MOTION_LENGTHS.map { it to "${it / 1000} s" }, state.project.motionMs, state::setMotionMs)
    }
}

// --- sound --------------------------------------------------------------------------------------

/** Music under the post, picked up from one video panel to the next as people swipe. */
@Composable
fun SoundSheet(state: EditorState, resolve: (String) -> File, onPickMusic: () -> Unit) {
    val c = Pg.colors
    val preview = remember { SoundPreview() }
    var listening by remember { mutableStateOf(false) }
    DisposableEffect(preview) { onDispose { preview.stop() } }
    val music = state.project.soundtrack
    if (music == null) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Caption("Music plays under the video panels and carries on from one to the next as people swipe. Clips keep their own sound too.")
            PillButton("Choose music", onPickMusic, primary = true)
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(music.name, Modifier.weight(1f).padding(end = 8.dp), style = monoStyle(c.text, 11.sp, bold = true), maxLines = 1)
            ToolChip(if (listening) "Stop" else "Listen", {
                if (listening) {
                    preview.stop()
                    listening = false
                } else {
                    listening = true
                    preview.play(resolve(music.file), music.startMs, music.volume) { listening = false }
                }
            }, active = listening)
            ToolChip("Replace", {
                preview.stop()
                listening = false
                onPickMusic()
            })
            ToolChip("Remove", {
                preview.stop()
                listening = false
                state.setSoundtrack(null)
            }, danger = true)
        }
        val last = (music.durationMs - 1_000).coerceAtLeast(0)
        SliderRow("Start", music.startMs.coerceAtMost(last).toFloat(), 0f..last.toFloat().coerceAtLeast(1f), {
            state.setSoundtrack(music.copy(startMs = it.toInt()), live = true)
        }, {
            state.endChange()
            if (listening) state.project.soundtrack?.let { s -> preview.play(resolve(s.file), s.startMs, s.volume) { listening = false } }
        })
        SliderRow("Volume", music.volume, 0f..1f, {
            state.setSoundtrack(music.copy(volume = it), live = true)
            preview.setVolume(it)
        }, state::endChange)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Kicker("Under", Modifier.width(62.dp))
            Segmented(listOf(true to "Every panel", false to "Video panels"), music.everyPanel, {
                state.setSoundtrack(music.copy(everyPanel = it))
            })
        }
        LengthRow(state)
        Caption(
            "Starts at %s of %s. ".format(clock(music.startMs), clock(music.durationMs)) +
                (if (music.everyPanel) "Photo panels become videos too, so the music never stops." else "Only panels with clips or motion carry it.") +
                " Mute a clip from its toolbar.",
        )
    }
}

private fun clock(ms: Int): String = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)
