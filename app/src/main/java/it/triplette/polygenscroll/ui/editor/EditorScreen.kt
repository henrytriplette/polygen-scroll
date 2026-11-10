package it.triplette.polygenscroll.ui.editor

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import it.triplette.polygenscroll.data.CutoutFailed
import it.triplette.polygenscroll.data.PreviewPhotos
import it.triplette.polygenscroll.data.ClipTarget
import it.triplette.polygenscroll.data.clipTargets
import it.triplette.polygenscroll.model.FrameShape
import it.triplette.polygenscroll.model.Item
import it.triplette.polygenscroll.model.Motion
import it.triplette.polygenscroll.model.hasMotion
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import it.triplette.polygenscroll.render.Stickers
import it.triplette.polygenscroll.model.Project
import it.triplette.polygenscroll.model.isOverlay
import it.triplette.polygenscroll.ui.AppState
import it.triplette.polygenscroll.ui.ExportLayer
import it.triplette.polygenscroll.ui.PreviewLayer
import it.triplette.polygenscroll.ui.components.Glyph
import it.triplette.polygenscroll.ui.components.Hairline
import it.triplette.polygenscroll.ui.components.IconButton
import it.triplette.polygenscroll.ui.components.Layer
import it.triplette.polygenscroll.ui.components.PillButton
import it.triplette.polygenscroll.ui.components.ToolChip
import it.triplette.polygenscroll.ui.components.monoStyle
import it.triplette.polygenscroll.ui.components.sansStyle
import it.triplette.polygenscroll.ui.theme.Pg
import it.triplette.polygenscroll.ui.theme.PgShapes
import kotlinx.coroutines.launch

/** What the next photo-picker result is for. Saved so it survives the app being killed behind the picker. */
private const val PICK_ADD = "add"
private const val PICK_FILL = "fill"
private const val PICK_FRAME = "frame:"

@Composable
fun EditorScreen(app: AppState, initial: Project) {
    val c = Pg.colors
    val scope = rememberCoroutineScope()
    val state = remember(initial.id) { EditorState(initial) { app.scheduleSave(it) } }
    val photos = remember(initial.id) { app.previewPhotos(initial.id) }
    var preview by rememberSaveable { mutableStateOf(false) }
    var export by rememberSaveable { mutableStateOf(false) }
    var pendingPick by rememberSaveable { mutableStateOf(PICK_ADD) }

    val player = remember(initial.id) { app.clipPlayer(initial.id) }
    // Its own player, so the editor's stopping as the preview opens can't stop the preview's.
    val previewPlayer = remember(initial.id) { app.clipPlayer(initial.id) }

    DisposableEffect(state) {
        app.attachEditor(state, photos)
        onDispose {
            app.detachEditor()
            player.stop()
        }
    }

    // While playing, the clips on screen move; panning brings others in. The short wait lets a
    // trim handle or a pan settle before decoders restart.
    LaunchedEffect(state, player) {
        snapshotFlow {
            if (state.playing && !preview && !export) {
                clipTargets(state.project, state.view.visible(), state.view.scale) to state.project.hasMotion
            } else emptyList<ClipTarget>() to false
        }
            .distinctUntilChanged()
            .collectLatest { (targets, motion) ->
                if (targets.isNotEmpty() && player.playing) delay(150)
                player.play(targets, motion)
            }
    }

    fun refreshPoster(clip: Item.Photo) {
        val video = clip.video ?: return
        scope.launch {
            val file = app.importer.posterAt(state.project.id, video, clip.trimStart) ?: return@launch
            state.setPoster(clip.id, video, clip.trimStart, file)
        }
    }

    fun cutOut(photo: Item.Photo) {
        val file = photo.file ?: return
        scope.launch {
            state.busy = "LIFTING THE SUBJECT"
            try {
                val cut = app.cutouts.cut(state.project.id, file, photo.pw, photo.ph) { state.busy = it }
                state.addCutout(state.project.item(photo.id) as? Item.Photo ?: photo, cut)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: CutoutFailed) {
                state.notice = e.message
            } catch (e: Exception) {
                state.notice = "The cut-out didn't work: ${e.message ?: "unknown error"}"
            } finally {
                state.busy = null
            }
        }
    }

    fun importInto(uris: List<Uri>, apply: (List<it.triplette.polygenscroll.data.Imported>) -> Unit) {
        if (uris.isEmpty()) return
        scope.launch {
            state.busy = "IMPORTING 01/%02d".format(uris.size)
            val result = app.importer.import(state.project.id, uris) { i ->
                state.busy = "IMPORTING %02d/%02d".format(i, uris.size)
            }
            state.busy = null
            apply(result.photos)
            if (result.failed > 0) {
                state.notice = if (result.failed == 1) "1 photo could not be read and was skipped."
                else "${result.failed} photos could not be read and were skipped."
            }
        }
    }

    fun handlePicked(uris: List<Uri>) {
        val target = pendingPick
        when {
            target == PICK_FILL -> importInto(uris) { state.fillFrames(it) }
            target.startsWith(PICK_FRAME) -> {
                val id = target.removePrefix(PICK_FRAME)
                importInto(uris.take(1)) { imported -> imported.firstOrNull()?.let { state.setPhoto(id, it) } }
            }
            else -> importInto(uris) { state.addPhotos(it) }
        }
    }

    val pickMusic = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            state.busy = "IMPORTING MUSIC"
            try {
                val picked = app.sounds.import(state.project.id, uri)
                // A replacement keeps how loud it was and where it played.
                val before = state.project.soundtrack
                state.setSoundtrack(before?.let { picked.copy(volume = it.volume, everyPanel = it.everyPanel) } ?: picked)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: it.triplette.polygenscroll.data.SoundUnreadable) {
                state.notice = e.message
            } catch (e: Exception) {
                state.notice = "That music could not be added: ${e.message ?: "unknown error"}"
            } finally {
                state.busy = null
            }
        }
    }

    val pickMany = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(40)) { handlePicked(it) }
    val pickOne = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { handlePicked(listOf(it)) } }
    // Frames take clips as well as photos; a clip shows its first frame until export.
    val photosOrClips = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)

    fun pickFor(frame: Item.Photo) {
        pendingPick = PICK_FRAME + frame.id
        pickOne.launch(photosOrClips)
    }

    BackHandler(enabled = state.sheet != null || state.selectedId != null || state.cropping) {
        when {
            state.cropping -> state.cropping = false
            state.sheet != null -> state.sheet = null
            else -> state.select(null)
        }
    }

    Box(Modifier.fillMaxSize().background(c.bg)) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(Glyph.BACK, "Back", { app.closeEditor() })
                BasicText(
                    state.project.name,
                    Modifier.weight(1f).padding(start = 4.dp, end = 4.dp),
                    style = sansStyle(c.text, 14.sp),
                    maxLines = 1,
                )
                IconButton(Glyph.UNDO, "Undo", state::undo, enabled = state.canUndo)
                IconButton(Glyph.REDO, "Redo", state::redo, enabled = state.canRedo)
                Spacer(Modifier.width(4.dp))
                PillButton("Preview", { state.select(null); preview = true })
                Spacer(Modifier.width(6.dp))
                PillButton("Export", { state.select(null); export = true }, primary = true)
                Spacer(Modifier.width(4.dp))
            }
            Hairline()

            Box(Modifier.weight(1f).fillMaxWidth().background(c.well)) {
                EditorCanvas(
                    state, photos,
                    onTapEmptyFrame = { pickFor(it) },
                    onEditText = { state.editingText = it.id },
                    modifier = Modifier.fillMaxSize(),
                    player = player,
                )
                ViewReadout(state, Modifier.align(Alignment.TopEnd).padding(8.dp))
                state.notice?.let { message ->
                    LaunchedEffect(message) {
                        kotlinx.coroutines.delay(3500)
                        state.notice = null
                    }
                    BasicText(
                        message,
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(12.dp)
                            .clip(PgShapes.Small)
                            .background(c.panel3)
                            .border(1.dp, c.accent, PgShapes.Small)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        style = monoStyle(c.text, 11.sp),
                    )
                }
                state.busy?.let { message ->
                    Box(
                        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).clickable(enabled = true) {},
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(message, style = monoStyle(Color.White, 13.sp, bold = true, tracking = 0.14.em))
                    }
                }
            }
            Hairline()

            val empties = state.project.emptyFrames.size
            if (empties > 0 && state.selected?.let { it is Item.Photo && it.file == null } != false && state.sheet == null) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        if (empties == 1) "1 EMPTY FRAME" else "$empties EMPTY FRAMES",
                        Modifier.weight(1f),
                        style = monoStyle(c.textDim, 10.sp, bold = true, tracking = 0.14.em),
                    )
                    PillButton("Fill with photos", {
                        pendingPick = PICK_FILL
                        pickMany.launch(photosOrClips)
                    }, primary = true)
                }
                Hairline()
            }

            state.sheet?.let { sheet ->
                Box(Modifier.fillMaxWidth().padding(14.dp)) {
                    SheetContent(
                        sheet, state, photos,
                        resolve = { app.store.photo(state.project.id, it) },
                        onTrimmed = ::refreshPoster,
                        onPickMusic = { pickMusic.launch(arrayOf("audio/*")) },
                    )
                }
                Hairline()
            }

            val selected = state.selected
            when {
                state.cropping -> CropBar(state)
                selected != null -> SelectionBar(
                    state, selected,
                    onReplace = { (selected as? Item.Photo)?.let { pickFor(it) } },
                    onCutOut = { (selected as? Item.Photo)?.let { cutOut(it) } },
                )
                else -> MainBar(
                    state,
                    onAddPhotos = {
                        pendingPick = PICK_ADD
                        pickMany.launch(photosOrClips)
                    },
                )
            }
        }

        state.editingText?.let { id ->
            TextEditLayer(
                initial = if (id == NEW_TEXT) "" else (state.project.item(id) as? Item.Text)?.text.orEmpty(),
                onDone = { text ->
                    state.editingText = null
                    when {
                        id != NEW_TEXT -> state.setText(id, text)
                        text.isNotBlank() -> state.addText(text)
                    }
                },
            )
        }
        if (preview) {
            PreviewLayer(state.project, photos, previewPlayer, onBack = { preview = false }, onExport = { preview = false; export = true })
        }
        if (export) {
            ExportLayer(app, state.project, onBack = { export = false })
        }
    }
}

private const val NEW_TEXT = "new"

@Composable
private fun ViewReadout(state: EditorState, modifier: Modifier) {
    val c = Pg.colors
    val v = state.view
    val project = state.project
    BasicText(
        "%02d/%02d · %s".format(v.currentPanel(project) + 1, project.panels, if (v.showingAll) "RESET VIEW" else "VIEW ALL"),
        modifier
            .clip(PgShapes.Small)
            .background(c.bg.copy(alpha = 0.8f))
            .border(1.dp, c.line, PgShapes.Small)
            .clickable(role = Role.Button) {
                if (v.showingAll) v.fitHeight(project) else v.fitAll(project)
            }
            .padding(horizontal = 8.dp, vertical = 5.dp),
        style = monoStyle(c.textDim, 9.sp, bold = true, tracking = 0.1.em),
    )
}

@Composable
private fun SheetContent(
    sheet: EditorSheet,
    state: EditorState,
    photos: PreviewPhotos,
    resolve: (String) -> java.io.File,
    onTrimmed: (Item.Photo) -> Unit,
    onPickMusic: () -> Unit,
) {
    val selected = state.selected
    when (sheet) {
        EditorSheet.TRIM -> TrimSheet(state, resolve, onTrimmed)
        EditorSheet.MOTION -> MotionSheet(state)
        EditorSheet.SOUND -> SoundSheet(state, resolve, onPickMusic)
        EditorSheet.LOOK -> LookSheet(state, photos)
        EditorSheet.SHAPE -> ShapeSheet(state)
        EditorSheet.STICKERS -> StickerSheet(state)
        EditorSheet.GROUND -> GroundSheet(state)
        EditorSheet.PANELS -> PanelsSheet(state, photos)
        EditorSheet.LAYERS -> LayersSheet(state)
        EditorSheet.FONT -> FontSheet(state)
        EditorSheet.COLOR -> ItemColorSheet(state)
        EditorSheet.OPACITY -> if (selected != null) {
            SliderRow("Opacity", selected.opacity, 0f..1f, state::setOpacityLive, state::endChange)
        }
        EditorSheet.CORNERS -> if (selected is Item.Photo) {
            val max = minOf(selected.box.w, selected.box.h) / 2
            SliderRow("Corners", selected.radius.coerceAtMost(max), 0f..max, state::setRadiusLive, state::endChange)
        }
        EditorSheet.BORDER -> if (selected is Item.Photo) {
            Column {
                // A cut-out's mat is an outline round the subject, which reads best kept thin.
                val max = minOf(selected.box.w, selected.box.h) / if (selected.cutout) 12 else 4
                SliderRow(if (selected.cutout) "Outline" else "Mat", selected.border.coerceAtMost(max), 0f..max, state::setBorderLive, state::endChange)
                Spacer(Modifier.height(6.dp))
                ItemColorSheet(state)
            }
        }
        EditorSheet.SPACING -> if (selected is Item.Text) {
            SliderRow("Spacing", selected.tracking, -0.05f..0.5f, state::setTrackingLive, state::endChange)
        }
    }
}

@Composable
private fun ToolRow(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
private fun SheetChip(state: EditorState, label: String, sheet: EditorSheet) {
    ToolChip(label, { state.sheet = if (state.sheet == sheet) null else sheet }, active = state.sheet == sheet)
}

@Composable
private fun MainBar(state: EditorState, onAddPhotos: () -> Unit) {
    ToolRow {
        ToolChip("Photos", onAddPhotos)
        ToolChip("Text", { state.sheet = null; state.editingText = NEW_TEXT })
        SheetChip(state, "Stickers", EditorSheet.STICKERS)
        ToolChip("Frame", { state.addFrame() })
        SheetChip(state, "Look", EditorSheet.LOOK)
        SheetChip(state, "Sound", EditorSheet.SOUND)
        SheetChip(state, "Ground", EditorSheet.GROUND)
        SheetChip(state, "Panels", EditorSheet.PANELS)
        SheetChip(state, "Layers", EditorSheet.LAYERS)
        if (state.project.hasVideo || state.project.hasMotion) PlayChip(state)
    }
}

@Composable
private fun PlayChip(state: EditorState) {
    ToolChip(if (state.playing) "Pause" else "Play", { state.playing = !state.playing }, active = state.playing)
}

@Composable
private fun SelectionBar(state: EditorState, item: Item, onReplace: () -> Unit, onCutOut: () -> Unit) {
    val c = Pg.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(Glyph.CHECK, "Done", { state.select(null); state.sheet = null }, Modifier.padding(start = 4.dp), tint = c.accent)
        Box(Modifier.width(1.dp).height(24.dp).background(c.line))
        ToolRow {
            when (item) {
                is Item.Photo -> if (item.cutout) {
                    SheetChip(state, "Outline", EditorSheet.BORDER)
                    ToolChip("Shadow", { state.toggleShadow() }, active = item.shadow)
                } else {
                    ToolChip(if (item.file == null) "Add photo" else "Replace", onReplace)
                    if (item.video != null) {
                        SheetChip(state, "Trim", EditorSheet.TRIM)
                        ToolChip("Sound", { state.toggleMuted() }, active = !item.muted)
                    }
                    if (item.file != null) SheetChip(state, "Motion", EditorSheet.MOTION)
                    if (item.video != null || item.motion != Motion.NONE) PlayChip(state)
                    if (item.file != null) ToolChip("Crop", { state.sheet = null; state.cropping = true })
                    if (item.file != null && item.video == null) ToolChip("Cut out", onCutOut)
                    SheetChip(state, "Shape", EditorSheet.SHAPE)
                    if (item.shape == FrameShape.RECT) SheetChip(state, "Corners", EditorSheet.CORNERS)
                    SheetChip(state, "Mat", EditorSheet.BORDER)
                    ToolChip("Shadow", { state.toggleShadow() }, active = item.shadow)
                }
                is Item.Text -> {
                    ToolChip("Edit", { state.editingText = item.id })
                    SheetChip(state, "Font", EditorSheet.FONT)
                    SheetChip(state, "Colour", EditorSheet.COLOR)
                    ToolChip("Align", { state.cycleAlign() })
                    SheetChip(state, "Spacing", EditorSheet.SPACING)
                    ToolChip("Label", { state.toggleLabel() }, active = item.background != null)
                }
                is Item.Sticker -> if (Stickers.get(item.sticker)?.tintable != false) SheetChip(state, "Colour", EditorSheet.COLOR)
            }
            SheetChip(state, "Opacity", EditorSheet.OPACITY)
            val overlay = item is Item.Sticker && isOverlay(item.sticker)
            if (!overlay) ToolChip("Duplicate", { state.duplicateSelected() })
            ToolChip("Front", { state.bringForward() })
            ToolChip("Back", { state.sendBackward() })
            if (!overlay) ToolChip(if (item.locked) "Unlock" else "Lock", { state.toggleLock(item.id) }, active = item.locked)
            ToolChip("Delete", { state.deleteSelected() }, danger = true)
        }
    }
}

@Composable
private fun CropBar(state: EditorState) {
    val c = Pg.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(Glyph.CHECK, "Done", { state.cropping = false }, Modifier.padding(start = 4.dp), tint = c.accent)
        Box(Modifier.width(1.dp).height(24.dp).background(c.line))
        BasicText(
            "DRAG AND PINCH THE PHOTO",
            Modifier.weight(1f).padding(horizontal = 12.dp),
            style = monoStyle(c.textDim, 10.sp, bold = true, tracking = 0.12.em),
            maxLines = 1,
        )
        ToolChip("Reset", { state.resetCrop() })
    }
}

@Composable
private fun TextEditLayer(initial: String, onDone: (String) -> Unit) {
    val c = Pg.colors
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Layer(onBack = { onDone(value.text) }) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicText("TEXT", Modifier.weight(1f), style = monoStyle(c.textMute, 11.sp, bold = true, tracking = 0.18.em))
                PillButton("Done", { onDone(value.text) }, primary = true)
            }
            Hairline()
            BasicTextField(
                value,
                { value = it },
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(18.dp)
                    .focusRequester(focus),
                textStyle = sansStyle(c.text, 26.sp),
                cursorBrush = SolidColor(c.accent),
            )
        }
    }
}
