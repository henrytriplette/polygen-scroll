package it.triplette.polygenscroll.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.triplette.polygenscroll.R
import it.triplette.polygenscroll.data.ProjectStore
import it.triplette.polygenscroll.data.ThemeMode
import it.triplette.polygenscroll.model.MAX_PANELS
import it.triplette.polygenscroll.model.PANEL_W
import it.triplette.polygenscroll.model.Project
import it.triplette.polygenscroll.model.Ratio
import it.triplette.polygenscroll.model.Template
import it.triplette.polygenscroll.model.Templates
import it.triplette.polygenscroll.render.PhotoSource
import it.triplette.polygenscroll.render.RenderMode
import it.triplette.polygenscroll.render.SceneRenderer
import it.triplette.polygenscroll.render.fitText
import it.triplette.polygenscroll.ui.components.Caption
import it.triplette.polygenscroll.ui.components.Glyph
import it.triplette.polygenscroll.ui.components.Hairline
import it.triplette.polygenscroll.ui.components.IconButton
import it.triplette.polygenscroll.ui.components.Kicker
import it.triplette.polygenscroll.ui.components.Layer
import it.triplette.polygenscroll.ui.components.Panel
import it.triplette.polygenscroll.ui.components.PgDialog
import it.triplette.polygenscroll.ui.components.PillButton
import it.triplette.polygenscroll.ui.components.SectionHeader
import it.triplette.polygenscroll.ui.components.Segmented
import it.triplette.polygenscroll.ui.components.SettingRow
import it.triplette.polygenscroll.ui.components.Stepper
import it.triplette.polygenscroll.ui.components.displayStyle
import it.triplette.polygenscroll.ui.components.monoStyle
import it.triplette.polygenscroll.ui.components.sansStyle
import it.triplette.polygenscroll.ui.theme.Pg
import it.triplette.polygenscroll.ui.theme.PgShapes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// --- 01 · scrolls ---------------------------------------------------------------------------

@Composable
fun ScrollsScreen(app: AppState) {
    var showBlank by rememberSaveable { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<Project?>(null) }

    LaunchedEffect(Unit) { app.refresh() }

    val pickPano = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let { app.createPanorama(it) }
    }
    val pickDump = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(40)) { uris ->
        app.createPhotoDump(uris)
    }
    val imageOnly = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
    // Kept here rather than in the menu, which is gone by the time the file picker answers.
    var backingUp by rememberSaveable { mutableStateOf<String?>(null) }
    val pickBackupFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ProjectStore.BACKUP_MIME)) { uri ->
        val project = app.projects.firstOrNull { it.id == backingUp }
        backingUp = null
        if (uri != null && project != null) app.backup(project, uri)
    }
    val pickRestore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(app::restore)
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column {
                SectionHeader("01", "Start")
                Spacer(Modifier.height(10.dp))
                StartRow("Blank canvas", "Choose a shape and number of panels", primary = true) { showBlank = true }
                Spacer(Modifier.height(8.dp))
                StartRow("Panorama", "One wide photo, split across swipes") { pickPano.launch(imageOnly) }
                Spacer(Modifier.height(8.dp))
                StartRow("Photo dump", "Up to 40 photos, flowed across the seams") { pickDump.launch(imageOnly) }
                Spacer(Modifier.height(8.dp))
                StartRow("From a template", "Pick a layout, then fill it") { app.tab = Tab.TEMPLATES }
                Spacer(Modifier.height(8.dp))
                StartRow("Restore a backup", "From this phone or another") {
                    pickRestore.launch(ZIP_TYPES)
                }
                Spacer(Modifier.height(14.dp))
                SectionHeader("02", "Your scrolls", note = if (app.projects.isEmpty()) null else "%02d".format(app.projects.size))
            }
        }
        if (app.loaded && app.projects.isEmpty()) {
            item { Caption("Nothing here yet. What you make is saved on this phone as you go.") }
        }
        items(app.projects, key = { it.id }) { project ->
            ProjectCard(app, project, onOpen = { app.open(project) }, onMenu = { menuFor = project })
        }
    }

    if (showBlank) BlankDialog(app, onDismiss = { showBlank = false })
    menuFor?.let { project ->
        ProjectMenu(app, project, onDismiss = { menuFor = null }, onBackup = {
            menuFor = null
            backingUp = project.id
            pickBackupFile.launch(ProjectStore.backupName(project))
        })
    }
}

/** What file managers and Drive call a zip. */
private val ZIP_TYPES = arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")

@Composable
private fun StartRow(title: String, caption: String, primary: Boolean = false, onClick: () -> Unit) {
    val c = Pg.colors
    Row(
        Modifier
            .fillMaxWidth()
            .clip(PgShapes.Card)
            .background(if (primary) c.accent else c.panel)
            .border(1.dp, if (primary) c.accent else c.line, PgShapes.Card)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            BasicText(title, style = sansStyle(if (primary) c.onAccent else c.text, 16.sp, bold = true))
            Spacer(Modifier.height(2.dp))
            BasicText(caption, style = monoStyle(if (primary) c.onAccent.copy(alpha = 0.85f) else c.textDim, 11.sp))
        }
        BasicText("→", style = monoStyle(if (primary) c.onAccent else c.textDim, 16.sp, bold = true))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ProjectCard(app: AppState, project: Project, onOpen: () -> Unit, onMenu: () -> Unit) {
    val c = Pg.colors
    val thumb by produceState<Bitmap?>(null, project.id, project.updatedAt, app.thumbnails) {
        value = withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeFile(app.store.thumb(project.id).path) }.getOrNull()
        }
    }
    Panel(
        Modifier
            .fillMaxWidth()
            .combinedClickable(onLongClick = onMenu, onClick = onOpen),
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(150.dp)
                    .clip(PgShapes.Small)
                    .background(c.well)
                    .clipToBounds(),
                contentAlignment = Alignment.CenterStart,
            ) {
                val image = thumb
                if (image != null) {
                    Image(image.asImageBitmap(), project.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                } else {
                    Kicker("%d panels".format(project.panels), Modifier.align(Alignment.Center))
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    BasicText(project.name, style = sansStyle(c.text, 15.sp), maxLines = 1)
                    Spacer(Modifier.height(2.dp))
                    val count = project.items.size
                    Kicker("%02d panels · %s · %d %s".format(project.panels, project.ratio.label, count, if (count == 1) "item" else "items"), size = 9.sp)
                }
                IconButton(Glyph.MORE, "More actions", onMenu)
            }
        }
    }
}

@Composable
private fun ProjectMenu(app: AppState, project: Project, onDismiss: () -> Unit, onBackup: () -> Unit) {
    val c = Pg.colors
    var renaming by remember { mutableStateOf(false) }
    var confirmingDelete by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf(project.name) }
    PgDialog(onDismiss) {
        when {
            renaming -> {
                Kicker("Rename")
                BasicTextField(
                    name, { name = it },
                    Modifier
                        .fillMaxWidth()
                        .border(1.dp, c.lineStrong, PgShapes.Small)
                        .padding(12.dp),
                    textStyle = sansStyle(c.text, 16.sp),
                    singleLine = true,
                    cursorBrush = SolidColor(c.accent),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton("Cancel", { renaming = false })
                    PillButton("Save", {
                        app.rename(project, name)
                        onDismiss()
                    }, primary = true)
                }
            }
            confirmingDelete -> {
                BasicText("Delete ${project.name}?", style = sansStyle(c.text, 18.sp, bold = true))
                Caption("This also deletes its copies of the photos. The originals in your gallery aren't touched, and anything you exported stays.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton("Keep", { confirmingDelete = false })
                    PillButton("Delete", {
                        app.delete(project)
                        onDismiss()
                    }, primary = true)
                }
            }
            else -> {
                BasicText(project.name, style = sansStyle(c.text, 18.sp, bold = true))
                PillButton("Open", { app.open(project); onDismiss() }, Modifier.fillMaxWidth(), primary = true)
                PillButton("Rename", { renaming = true }, Modifier.fillMaxWidth())
                PillButton("Duplicate", { app.duplicate(project); onDismiss() }, Modifier.fillMaxWidth())
                PillButton("Back up", onBackup, Modifier.fillMaxWidth())
                PillButton("Delete", { confirmingDelete = true }, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun BlankDialog(app: AppState, onDismiss: () -> Unit) {
    var ratio by rememberSaveable { mutableStateOf(app.settings.ratio) }
    var panels by rememberSaveable { mutableStateOf(3) }
    PgDialog(onDismiss) {
        Kicker("New canvas")
        StripPreview(ratio, panels)
        Segmented(Ratio.entries.map { it to it.label }, ratio, { ratio = it })
        Row(verticalAlignment = Alignment.CenterVertically) {
            Kicker("Panels", Modifier.weight(1f))
            Stepper(panels, 1..MAX_PANELS, { panels = it })
        }
        PillButton("Create", {
            onDismiss()
            app.settings.ratio = ratio
            app.createBlank(ratio, panels)
        }, Modifier.fillMaxWidth(), primary = true)
    }
}

/** The canvas shape as outlined panels, so the numbers above it have an immediate meaning. */
@Composable
private fun StripPreview(ratio: Ratio, panels: Int) {
    val c = Pg.colors
    Canvas(Modifier.fillMaxWidth().height(84.dp)) {
        val w = PANEL_W * panels
        val h = ratio.panelH
        val scale = minOf(size.width / w, size.height / h)
        val pw = PANEL_W * scale
        val ph = h * scale
        val left = (size.width - pw * panels) / 2
        val top = (size.height - ph) / 2
        drawRect(c.lineStrong, androidx.compose.ui.geometry.Offset(left, top), androidx.compose.ui.geometry.Size(pw * panels, ph), style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
        for (i in 1 until panels) {
            drawLine(c.accent, androidx.compose.ui.geometry.Offset(left + i * pw, top), androidx.compose.ui.geometry.Offset(left + i * pw, top + ph), 1.dp.toPx())
        }
    }
}

// --- 02 · templates -------------------------------------------------------------------------

@Composable
fun TemplatesScreen(app: AppState) {
    val c = Pg.colors
    var group by rememberSaveable { mutableStateOf(Templates.groups.first()) }
    var ratio by rememberSaveable { mutableStateOf(app.settings.ratio) }
    val shown = remember(group) { Templates.inGroup(group) }
    val renderer = remember { SceneRenderer() }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                Segmented(Templates.groups.map { it to it }, group, { group = it })
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Segmented(Ratio.entries.map { it to it.label }, ratio, { ratio = it; app.settings.ratio = it })
                Spacer(Modifier.weight(1f))
                Kicker("%d".format(shown.size), color = c.textMute)
            }
            Spacer(Modifier.height(8.dp))
        }
        Hairline()
        LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Fixed(2),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalItemSpacing = 10.dp,
        ) {
            items(
                shown,
                key = { it.id },
                span = { if (it.panels >= 3) StaggeredGridItemSpan.FullLine else StaggeredGridItemSpan.SingleLane },
            ) { template ->
                TemplateCard(template, ratio, renderer) { app.createFromTemplate(template, ratio) }
            }
        }
    }
}

@Composable
private fun TemplateCard(template: Template, ratio: Ratio, renderer: SceneRenderer, onClick: () -> Unit) {
    val c = Pg.colors
    val project = remember(template.id, ratio) { template.project("sample", template.name, ratio).fitText(renderer) }
    Column(
        Modifier
            .clip(PgShapes.Small)
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .aspectRatio(project.stripAspect)
                .clip(PgShapes.Small)
                .border(1.dp, c.line, PgShapes.Small),
        ) {
            val scale = size.width / project.width
            val seam = PANEL_W * scale
            drawContext.canvas.nativeCanvas.apply {
                save()
                scale(scale, scale)
                clipRect(0f, 0f, project.width, project.height)
                renderer.draw(this, project, NO_PHOTOS, RenderMode.SAMPLE)
                restore()
            }
            for (i in 1 until project.panels) {
                drawLine(c.accent.copy(alpha = 0.55f), androidx.compose.ui.geometry.Offset(i * seam, 0f), androidx.compose.ui.geometry.Offset(i * seam, size.height), 1.dp.toPx())
            }
        }
        Spacer(Modifier.height(5.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(template.name, Modifier.weight(1f), style = sansStyle(c.text, 13.sp), maxLines = 1)
            Kicker("%d · %d".format(template.panels, template.photoCount), size = 9.sp)
        }
        Spacer(Modifier.height(2.dp))
    }
}

private val NO_PHOTOS = PhotoSource { _, _, _ -> null }

// --- 03 · settings --------------------------------------------------------------------------

@Composable
fun SettingsScreen(app: AppState) {
    val c = Pg.colors
    var licenses by rememberSaveable { mutableStateOf(false) }
    var ratio by remember { mutableStateOf(app.settings.ratio) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        SectionHeader("03", "Settings")
        Spacer(Modifier.height(6.dp))
        SettingRow("Theme", "App chrome only") {
            Segmented(
                listOf(ThemeMode.DARK to "Dark", ThemeMode.LIGHT to "Light", ThemeMode.SYSTEM to "Auto"),
                app.theme, app::applyTheme,
            )
        }
        SettingRow("Starting ratio", "Panoramas and dumps") {
            Segmented(Ratio.entries.map { it to it.label }, ratio, {
                ratio = it
                app.settings.ratio = it
            })
        }
        SettingRow("Your work", "Stays on this phone unless you back it up. No account, no uploads") {}
        SettingRow("Fonts", "Open Font License") {
            PillButton("Licences", { licenses = true })
        }
        Spacer(Modifier.height(18.dp))
        val context = LocalContext.current
        val version = remember {
            runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: ""
        }
        BasicText("v$version", style = displayStyle(c.textGhost, 26.sp))
    }
    if (licenses) LicensesLayer(onBack = { licenses = false })
}

@Composable
private fun LicensesLayer(onBack: () -> Unit) {
    val c = Pg.colors
    val context = LocalContext.current
    val text = remember { context.resources.openRawResource(R.raw.licenses).bufferedReader().use { it.readText() } }
    Layer(onBack) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(Glyph.BACK, "Back", onBack)
                Spacer(Modifier.width(6.dp))
                Kicker("Licences")
            }
            Hairline()
            BasicText(
                text,
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                style = monoStyle(c.textDim, 10.sp),
            )
        }
    }
}
