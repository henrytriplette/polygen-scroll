package it.triplette.polygenscroll.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.triplette.polygenscroll.data.ExportFormat
import it.triplette.polygenscroll.data.PreviewPhotos
import it.triplette.polygenscroll.export.Exporter
import it.triplette.polygenscroll.export.ExportOptions
import it.triplette.polygenscroll.export.clipsIn
import it.triplette.polygenscroll.model.Bounds
import it.triplette.polygenscroll.model.PANEL_W
import it.triplette.polygenscroll.model.Project
import it.triplette.polygenscroll.render.RenderMode
import it.triplette.polygenscroll.render.SceneRenderer
import it.triplette.polygenscroll.ui.components.Caption
import it.triplette.polygenscroll.ui.components.Glyph
import it.triplette.polygenscroll.ui.components.Hairline
import it.triplette.polygenscroll.ui.components.IconButton
import it.triplette.polygenscroll.ui.components.Kicker
import it.triplette.polygenscroll.ui.components.Layer
import it.triplette.polygenscroll.ui.components.PillButton
import it.triplette.polygenscroll.ui.components.SectionHeader
import it.triplette.polygenscroll.ui.components.Segmented
import it.triplette.polygenscroll.ui.components.SettingRow
import it.triplette.polygenscroll.ui.components.displayStyle
import it.triplette.polygenscroll.ui.theme.Pg
import kotlinx.coroutines.launch

/** Swipes through the real panels at phone width, exactly as a follower would. */
@Composable
fun PreviewLayer(project: Project, photos: PreviewPhotos, onBack: () -> Unit, onExport: () -> Unit) {
    val c = Pg.colors
    val pager = rememberPagerState { project.panels }
    val renderer = remember { SceneRenderer() }
    var strip by rememberSaveable { mutableStateOf(false) }
    Layer(onBack) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            Row(Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(Glyph.CLOSE, "Close preview", onBack)
                Spacer(Modifier.weight(1f))
                Segmented(listOf(false to "Swipe", true to "Strip"), strip, { strip = it })
                Spacer(Modifier.width(8.dp))
                PillButton("Export", onExport, primary = true)
                Spacer(Modifier.width(4.dp))
            }
            Hairline()
            if (strip) {
                Box(
                    Modifier.weight(1f).fillMaxWidth().horizontalScroll(rememberScrollState()),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Canvas(Modifier.fillMaxHeight(0.7f).aspectRatio(project.stripAspect).clipToBounds()) {
                        photos.version
                        val scale = size.height / project.height
                        drawContext.canvas.nativeCanvas.apply {
                            save()
                            scale(scale, scale)
                            clipRect(0f, 0f, project.width, project.height)
                            renderer.draw(this, project, photos, RenderMode.EXPORT, outputScale = scale)
                            restore()
                        }
                    }
                }
            } else {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    HorizontalPager(pager, Modifier.fillMaxWidth(), beyondViewportPageCount = 1) { page ->
                        Canvas(Modifier.fillMaxWidth().aspectRatio(PANEL_W / project.height).clipToBounds()) {
                            photos.version
                            val scale = size.width / PANEL_W
                            drawContext.canvas.nativeCanvas.apply {
                                save()
                                scale(scale, scale)
                                translate(-page * PANEL_W, 0f)
                                clipRect(0f, 0f, project.width, project.height)
                                val thisPage = Bounds(page * PANEL_W, 0f, (page + 1) * PANEL_W, project.height)
                                renderer.draw(this, project, photos, RenderMode.EXPORT, outputScale = scale, visible = thisPage)
                                restore()
                            }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 16.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for (i in 0 until project.panels) {
                        val on = pager.currentPage == i
                        Box(
                            Modifier
                                .padding(horizontal = 3.dp)
                                .size(if (on) 7.dp else 5.dp)
                                .clip(CircleShape)
                                .background(if (on) c.accent else c.lineStrong),
                        )
                    }
                }
            }
        }
    }
}

private sealed interface ExportStatus {
    data object Idle : ExportStatus
    data class Working(val panel: Int, val clip: Float? = null) : ExportStatus
    data class Saved(val count: Int, val folder: String) : ExportStatus
    data class Failed(val message: String) : ExportStatus
}

@Composable
fun ExportLayer(app: AppState, project: Project, onBack: () -> Unit) {
    val c = Pg.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var format by rememberSaveable { mutableStateOf(app.settings.exportFormat) }
    var width by rememberSaveable { mutableStateOf(app.settings.exportWidth) }
    var status by remember { mutableStateOf<ExportStatus>(ExportStatus.Idle) }
    val hasInstagram = remember {
        context.packageManager.getLaunchIntentForPackage(Exporter.INSTAGRAM) != null
    }
    val working = status is ExportStatus.Working
    val options = ExportOptions(format, width)

    fun fail(t: Throwable) {
        status = ExportStatus.Failed(
            if (t is OutOfMemoryError) "Ran out of memory. Try the 1080 size or JPG."
            else t.message ?: "Something went wrong while exporting.",
        )
    }

    fun save() {
        app.setExportDefaults(format, width)
        scope.launch {
            status = ExportStatus.Working(1)
            try {
                val saved = app.exporter.saveToGallery(project, options) { status = ExportStatus.Working(it.panel, it.clip) }
                status = ExportStatus.Saved(saved.size, "Pictures/Polygen Scroll")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                fail(t)
            }
        }
    }

    fun share(target: String?) {
        app.setExportDefaults(format, width)
        scope.launch {
            status = ExportStatus.Working(1)
            try {
                val shared = app.exporter.renderForSharing(project, options) { status = ExportStatus.Working(it.panel, it.clip) }
                val intent = app.exporter.shareIntent(shared, target)
                status = ExportStatus.Idle
                try {
                    if (target != null) context.startActivity(intent)
                    else context.startActivity(Intent.createChooser(intent, project.name))
                } catch (_: ActivityNotFoundException) {
                    context.startActivity(Intent.createChooser(app.exporter.shareIntent(shared), project.name))
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                fail(t)
            }
        }
    }

    Layer(onBack = { if (!working) onBack() }) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            Row(Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(Glyph.BACK, "Back", onBack, enabled = !working)
                Spacer(Modifier.width(6.dp))
                Kicker("Export", Modifier.weight(1f))
            }
            Hairline()
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            ) {
                SectionHeader("01", "Output", note = "%02d panels".format(project.panels))
                Spacer(Modifier.height(6.dp))
                SettingRow("Format", if (format == ExportFormat.JPEG) "Smaller, best for posting" else "Lossless, larger files") {
                    Segmented(ExportFormat.entries.map { it to it.label }, format, { format = it })
                }
                SettingRow("Panel width", "%d × %.0f px each".format(width, project.height * width / PANEL_W)) {
                    Segmented(listOf(1080 to "1080", 1440 to "1440"), width, { width = it })
                }
                val clipPanels = remember(project) {
                    (0 until project.panels).count { clipsIn(project, Bounds(it * PANEL_W, 0f, (it + 1) * PANEL_W, project.height)).isNotEmpty() }
                }
                if (clipPanels > 0) {
                    Spacer(Modifier.height(12.dp))
                    Caption(
                        (if (clipPanels == 1) "1 panel has video and" else "$clipPanels panels have video and") +
                            " will save as MP4: 1080 wide, silent, as long as its longest clip up to a minute. Shorter clips loop.",
                    )
                }
                val empties = project.emptyFrames.size
                if (empties > 0) {
                    Spacer(Modifier.height(12.dp))
                    Caption(
                        if (empties == 1) "1 empty frame won't appear in the export."
                        else "$empties empty frames won't appear in the export.",
                        color = c.accent,
                    )
                }
                Spacer(Modifier.height(24.dp))

                when (val s = status) {
                    is ExportStatus.Working -> {
                        Kicker(if (s.clip != null) "Encoding video panel" else "Rendering panel")
                        Spacer(Modifier.height(4.dp))
                        BasicText("%02d/%02d".format(s.panel, project.panels), style = displayStyle(c.text, 44.sp))
                        s.clip?.let {
                            Spacer(Modifier.height(4.dp))
                            Caption("%d%% of this panel's video".format((it * 100).toInt()))
                        }
                    }
                    is ExportStatus.Saved -> {
                        Kicker("Saved", color = c.accent)
                        Spacer(Modifier.height(4.dp))
                        BasicText("%02d/%02d".format(s.count, project.panels), style = displayStyle(c.text, 44.sp))
                        Spacer(Modifier.height(4.dp))
                        Caption("In ${s.folder}/${project.name}. Add them to a post in filename order.")
                    }
                    is ExportStatus.Failed -> {
                        Kicker("Export failed", color = c.accent)
                        Spacer(Modifier.height(4.dp))
                        Caption("${s.message} Nothing was left half-saved, so you can try again.")
                    }
                    ExportStatus.Idle -> Unit
                }
            }
            Hairline()
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hasInstagram) {
                    PillButton("Post to Instagram", { share(Exporter.INSTAGRAM) }, Modifier.fillMaxWidth(), primary = true, enabled = !working)
                }
                PillButton("Save to gallery", { save() }, Modifier.fillMaxWidth(), primary = !hasInstagram, enabled = !working)
                PillButton("Share", { share(null) }, Modifier.fillMaxWidth(), enabled = !working)
            }
        }
    }
}
