package it.triplette.polygenscroll.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import it.triplette.polygenscroll.data.BackupUnreadable
import it.triplette.polygenscroll.data.ClipPlayer
import it.triplette.polygenscroll.data.CutoutMaker
import it.triplette.polygenscroll.data.ExportFormat
import it.triplette.polygenscroll.data.PhotoImporter
import it.triplette.polygenscroll.data.PreviewPhotos
import it.triplette.polygenscroll.data.ProjectStore
import it.triplette.polygenscroll.data.Settings
import it.triplette.polygenscroll.data.ThemeMode
import it.triplette.polygenscroll.export.Exporter
import it.triplette.polygenscroll.model.Bounds
import it.triplette.polygenscroll.model.Box
import it.triplette.polygenscroll.model.Item
import it.triplette.polygenscroll.model.MAX_PANELS
import it.triplette.polygenscroll.model.PANEL_W
import it.triplette.polygenscroll.model.Project
import it.triplette.polygenscroll.model.Ratio
import it.triplette.polygenscroll.model.Template
import it.triplette.polygenscroll.model.flowPhotos
import it.triplette.polygenscroll.model.panoramaPanels
import it.triplette.polygenscroll.render.PhotoSource
import it.triplette.polygenscroll.render.RenderMode
import it.triplette.polygenscroll.render.SceneRenderer
import it.triplette.polygenscroll.render.fitText
import it.triplette.polygenscroll.ui.editor.EditorState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

enum class Tab(val index: String, val title: String) {
    SCROLLS("01", "Scrolls"),
    TEMPLATES("02", "Templates"),
    SETTINGS("03", "Settings"),
}

@Stable
class AppState(context: Context) {
    val store = ProjectStore(context)
    val settings = Settings(context)
    val importer = PhotoImporter(context, store)
    val exporter = Exporter(context.applicationContext, store)
    val cutouts = CutoutMaker(context, store)
    val sounds = it.triplette.polygenscroll.data.SoundImporter(context, store)
    private val resolver = context.applicationContext.contentResolver
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Writes never overlap, and they outlive the screen that asked for them. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val writer = Dispatchers.IO.limitedParallelism(1)

    var theme by mutableStateOf(settings.theme)
        private set
    var tab by mutableStateOf(Tab.SCROLLS)
    var openProject by mutableStateOf<Project?>(null)
        private set
    var projects by mutableStateOf<List<Project>>(emptyList())
        private set
    var loaded by mutableStateOf(false)
        private set
    /**
     * Bumped whenever a thumbnail lands. The list can be read after a project's save but before
     * its thumbnail is written, and then `updatedAt` alone would never tell a card to look again.
     */
    var thumbnails by mutableStateOf(0)
        private set
    var busy by mutableStateOf<String?>(null)
    var notice by mutableStateOf<String?>(null)

    private var editor: EditorState? = null
    private var editorPhotos: PreviewPhotos? = null
    private var saveJob: Job? = null

    fun applyTheme(mode: ThemeMode) {
        theme = mode
        settings.theme = mode
    }

    fun refresh() {
        scope.launch {
            projects = withContext(Dispatchers.IO) { store.list() }
            loaded = true
        }
    }

    fun previewPhotos(id: String) = PreviewPhotos(scope) { store.photo(id, it) }

    fun clipPlayer(id: String) = ClipPlayer(scope) { store.photo(id, it) }

    // --- editor lifetime ----------------------------------------------------------------------

    fun attachEditor(state: EditorState, photos: PreviewPhotos) {
        editor = state
        editorPhotos = photos
    }

    fun detachEditor() {
        editor = null
        editorPhotos = null
    }

    fun scheduleSave(project: Project) {
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(350)
            write(project)
        }
    }

    private suspend fun write(project: Project) {
        val stamped = project.copy(updatedAt = System.currentTimeMillis())
        runCatching { withContext(writer) { store.save(stamped) } }
            .onFailure { notice = "Could not save your work: ${it.message}" }
    }

    /** Called when the app is backgrounded, in case the process doesn't come back. */
    fun flush() {
        val state = editor ?: return
        val photos = editorPhotos ?: return
        saveJob?.cancel()
        val project = state.project
        scope.launch {
            write(project)
            withContext(writer) { runCatching { writeThumbnail(project, photos) } }
        }
    }

    /** Goes through the writer, so a save still in flight from closing it lands first. */
    fun open(project: Project) {
        scope.launch {
            openProject = withContext(writer) { store.load(project.id) } ?: project
        }
    }

    /** Restores the open project after the system killed the process. */
    fun reopen(id: String) {
        openProject = store.load(id)
    }

    fun closeEditor() {
        val state = editor
        val photos = editorPhotos
        openProject = null
        if (state == null || photos == null) return
        saveJob?.cancel()
        val project = state.project
        scope.launch {
            write(project)
            withContext(writer) {
                runCatching {
                    writeThumbnail(project, photos)
                    store.prunePhotos(project)
                }
            }
            thumbnails++
            refresh()
        }
    }

    /** The project the thumbnail on disk shows, so backgrounding unchanged work costs nothing. */
    @Volatile
    private var thumbnailed: Project? = null

    private fun writeThumbnail(project: Project, photos: PreviewPhotos) {
        if (project === thumbnailed) return
        val h = 420f
        val scale = h / project.height
        val w = min(project.width * scale, 4096f)
        val bitmap = Bitmap.createBitmap(max(1, w.toInt()), h.toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(scale, scale)
        canvas.clipRect(0f, 0f, project.width, project.height)
        val source = PhotoSource { file, needW, needH -> photos.getBlocking(file, needW, needH) }
        val inThumb = Bounds(0f, 0f, bitmap.width / scale, project.height)
        SceneRenderer().draw(canvas, project, source, RenderMode.EDIT, scale, inThumb)
        store.thumb(project.id).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        bitmap.recycle()
        thumbnailed = project
    }

    // --- creating -----------------------------------------------------------------------------

    private fun newProject(ratio: Ratio, panels: Int): Project =
        Project(store.newId(), store.nextName(projects), ratio, panels.coerceIn(1, MAX_PANELS))

    private fun startEditing(project: Project) {
        val stamped = project.copy(updatedAt = System.currentTimeMillis())
        scope.launch { withContext(writer) { store.save(stamped) } }
        openProject = stamped
    }

    fun createBlank(ratio: Ratio, panels: Int) = startEditing(newProject(ratio, panels))

    fun createFromTemplate(template: Template, ratio: Ratio) {
        val id = store.newId()
        startEditing(template.project(id, store.nextName(projects), ratio).fitText())
    }

    /** One photo stretched across as many panels as it naturally fills. */
    fun createPanorama(uri: Uri) {
        val ratio = settings.ratio
        val id = store.newId()
        scope.launch {
            busy = "IMPORTING"
            val photo = importer.import(id, listOf(uri)).photos.firstOrNull()
            busy = null
            if (photo == null) {
                notice = "That photo could not be read."
                return@launch
            }
            val panels = panoramaPanels(photo.w / photo.h.toFloat().coerceAtLeast(1f), ratio)
            val base = Project(id, store.nextName(projects), ratio, panels)
            val frame = Item.Photo(
                shortId(), Box(base.width / 2, base.height / 2, base.width, base.height),
                file = photo.file, pw = photo.w, ph = photo.h,
            )
            startEditing(base.copy(items = listOf(frame)))
        }
    }

    /** Every photo, in order, in rows that flow across the seams. */
    fun createPhotoDump(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val ratio = settings.ratio
        val id = store.newId()
        scope.launch {
            busy = "IMPORTING 01/%02d".format(uris.size)
            val result = importer.import(id, uris) { i -> busy = "IMPORTING %02d/%02d".format(i, uris.size) }
            busy = null
            if (result.photos.isEmpty()) {
                notice = "Those photos could not be read."
                return@launch
            }
            val flow = flowPhotos(result.photos.map { it.w / it.h.toFloat().coerceAtLeast(1f) }, ratio)
            val base = Project(id, store.nextName(projects), ratio, flow.panels)
            val frames = flow.frames.map { placed ->
                val photo = result.photos[placed.index]
                Item.Photo(
                    shortId(), Box(placed.x + placed.w / 2, placed.y + placed.h / 2, placed.w, placed.h),
                    file = photo.file, pw = photo.w, ph = photo.h,
                )
            }
            startEditing(base.copy(items = frames))
            if (result.failed > 0) notice = "${result.failed} could not be read and were skipped."
        }
    }

    private fun shortId() = UUID.randomUUID().toString().take(8)

    // --- managing -----------------------------------------------------------------------------

    fun rename(project: Project, name: String) {
        if (name.isBlank()) return
        val next = project.copy(name = name.trim(), updatedAt = System.currentTimeMillis())
        scope.launch {
            withContext(writer) { store.save(next) }
            refresh()
        }
    }

    fun duplicate(project: Project) {
        scope.launch {
            withContext(writer) { store.duplicate(project) }
            refresh()
        }
    }

    fun delete(project: Project) {
        scope.launch {
            withContext(writer) { store.delete(project.id) }
            refresh()
        }
    }

    /** Writes the project, as last saved, to a file the person picked. A failed backup is removed. */
    fun backup(project: Project, uri: Uri) {
        scope.launch {
            busy = "BACKING UP"
            val result = runCatching {
                withContext(writer) {
                    val latest = store.load(project.id) ?: project
                    val out = resolver.openOutputStream(uri, "wt") ?: throw java.io.IOException("Could not open that file.")
                    out.use { store.writeBackup(latest, it) }
                }
            }
            busy = null
            result.onSuccess { notice = "Backed up ${project.name}." }
                .onFailure {
                    withContext(Dispatchers.IO) { runCatching { DocumentsContract.deleteDocument(resolver, uri) } }
                    notice = "The backup failed: ${it.message ?: "something went wrong"}"
                }
        }
    }

    fun restore(uri: Uri) {
        scope.launch {
            busy = "RESTORING"
            val result = runCatching {
                withContext(writer) {
                    val input = resolver.openInputStream(uri) ?: throw java.io.IOException("Could not open that file.")
                    input.use { store.readBackup(it, store.list()) }
                }
            }
            busy = null
            result.onSuccess {
                notice = "Restored ${it.name}."
                refresh()
            }.onFailure {
                notice = if (it is BackupUnreadable) it.message else "Could not restore that backup: ${it.message ?: "something went wrong"}"
            }
        }
    }

    fun setExportDefaults(format: ExportFormat, width: Int) {
        settings.exportFormat = format
        settings.exportWidth = width
    }
}

/** Panels are all the same shape, so a canvas fraction gives the on-screen aspect of the strip. */
val Project.stripAspect: Float get() = PANEL_W * panels / height
