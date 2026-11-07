package it.triplette.polygenscroll.data

import android.content.Context
import android.util.AtomicFile
import it.triplette.polygenscroll.model.Project
import it.triplette.polygenscroll.model.ProjectJson
import java.io.File
import java.util.UUID

/**
 * Each project is a folder: `project.json`, `thumb.jpg` and its own `photos/`. Photos are copied
 * in at import so a project never depends on a gallery permission or a file that later moves.
 */
class ProjectStore(context: Context) {
    private val root = File(context.filesDir, "projects")

    fun dir(id: String) = File(root, id)
    fun photosDir(id: String) = File(dir(id), "photos").apply { mkdirs() }
    fun photo(id: String, file: String) = File(File(dir(id), "photos"), file)
    fun thumb(id: String) = File(dir(id), "thumb.jpg")

    fun newId(): String = UUID.randomUUID().toString()

    /** Newest first. A project whose file cannot be read is skipped, not fatal to the list. */
    fun list(): List<Project> =
        (root.listFiles() ?: emptyArray())
            .mapNotNull { load(it.name) }
            .sortedByDescending { it.updatedAt }

    fun load(id: String): Project? = runCatching {
        val file = File(dir(id), "project.json")
        if (!file.exists()) return null
        ProjectJson.decode(String(AtomicFile(file).readFully()))
    }.getOrNull()

    /** Atomic: a kill mid-write leaves the previous version intact. */
    fun save(project: Project) {
        dir(project.id).mkdirs()
        val atomic = AtomicFile(File(dir(project.id), "project.json"))
        val out = atomic.startWrite()
        try {
            out.write(ProjectJson.encode(project).toByteArray())
            atomic.finishWrite(out)
        } catch (t: Throwable) {
            atomic.failWrite(out)
            throw t
        }
    }

    fun delete(id: String) {
        dir(id).deleteRecursively()
    }

    fun duplicate(project: Project): Project {
        val copy = project.copy(
            id = newId(),
            name = "${project.name} copy",
            updatedAt = System.currentTimeMillis(),
        )
        dir(project.id).copyRecursively(dir(copy.id), overwrite = true)
        save(copy)
        return copy
    }

    /** Removes photos nothing references. Only safe once the undo history is gone. */
    fun prunePhotos(project: Project) {
        val keep = project.photoFiles
        File(dir(project.id), "photos").listFiles()?.forEach { if (it.name !in keep) it.delete() }
    }

    /** "Scroll 007": one past the highest number in use, so deleting never reuses a name. */
    fun nextName(existing: List<Project>): String {
        val highest = existing.mapNotNull { Regex("""^Scroll (\d+)$""").find(it.name)?.groupValues?.get(1)?.toIntOrNull() }
            .maxOrNull() ?: 0
        return "Scroll %03d".format(highest + 1)
    }
}
