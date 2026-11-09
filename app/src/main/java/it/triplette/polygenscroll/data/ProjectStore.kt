package it.triplette.polygenscroll.data

import android.content.Context
import android.util.AtomicFile
import it.triplette.polygenscroll.model.Project
import it.triplette.polygenscroll.model.ProjectJson
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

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

    /**
     * A whole project as one zip, for keeping elsewhere or moving to another phone: its
     * `project.json`, its thumbnail and the photos and clips it uses. Photos and clips are
     * already compressed, so they're stored as they are, which keeps a large backup quick.
     */
    fun writeBackup(project: Project, out: OutputStream) {
        ZipOutputStream(out.buffered()).use { zip ->
            zip.setComment(BACKUP_COMMENT)
            zip.putNextEntry(ZipEntry(BACKUP_JSON))
            zip.write(ProjectJson.encode(project).toByteArray())
            zip.closeEntry()
            thumb(project.id).takeIf { it.isFile }?.let { zip.putStored(BACKUP_THUMB, it) }
            for (name in project.photoFiles.sorted()) {
                val file = photo(project.id, name)
                if (!file.isFile) throw IOException("A photo of this project is missing.")
                zip.putStored("$BACKUP_PHOTOS$name", file)
            }
        }
    }

    /**
     * Unpacks a backup as a new project beside the others, never over one. Anything outside a
     * project's own files is ignored, and the backup must hold every photo it refers to.
     */
    fun readBackup(input: InputStream, existing: List<Project>): Project {
        val id = newId()
        val staging = File(root, ".restore-$id")
        try {
            File(staging, "photos").mkdirs()
            val json = unpack(input, staging)
            val decoded = json?.let { runCatching { ProjectJson.decode(it) }.getOrNull() }
                ?: throw BackupUnreadable("That isn't a Polygen Scroll backup.")
            val files = decoded.photoFiles
            if (files.any { !isSafeName(it) }) throw BackupUnreadable("That backup is damaged.")
            if (files.any { !File(staging, "photos/$it").isFile }) throw BackupUnreadable("That backup is missing some of its photos.")
            // Whatever else came along in photos/ is dropped, like a pruned project.
            File(staging, "photos").listFiles()?.forEach { if (it.name !in files) it.delete() }
            val names = existing.map { it.name }.toSet()
            val project = decoded.copy(
                id = id,
                name = if (decoded.name in names) "${decoded.name} copy" else decoded.name,
                updatedAt = System.currentTimeMillis(),
            )
            root.mkdirs()
            if (!staging.renameTo(dir(id))) throw IOException("Could not move the restored project into place.")
            try {
                save(project)
            } catch (t: Throwable) {
                delete(id)
                throw t
            }
            return project
        } finally {
            staging.deleteRecursively()
        }
    }

    /** Copies a backup's own files into `staging` and returns its project.json, if it had one. */
    private fun unpack(input: InputStream, staging: File): String? {
        var json: String? = null
        try {
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name
                    when {
                        entry.isDirectory -> Unit
                        name == BACKUP_JSON -> json = String(zip.readCapped(MAX_JSON_BYTES))
                        name == BACKUP_THUMB -> File(staging, "thumb.jpg").outputStream().use { zip.copyTo(it) }
                        name.startsWith(BACKUP_PHOTOS) && isSafeName(name.removePrefix(BACKUP_PHOTOS)) ->
                            File(staging, name).outputStream().use { zip.copyTo(it) }
                    }
                }
            }
        } catch (_: ZipException) {
            // Includes Android 14 and up refusing entry names that climb out with "..".
            throw BackupUnreadable("That isn't a Polygen Scroll backup.")
        }
        return json
    }

    /** "Scroll 007": one past the highest number in use, so deleting never reuses a name. */
    fun nextName(existing: List<Project>): String {
        val highest = existing.mapNotNull { Regex("""^Scroll (\d+)$""").find(it.name)?.groupValues?.get(1)?.toIntOrNull() }
            .maxOrNull() ?: 0
        return "Scroll %03d".format(highest + 1)
    }

    companion object {
        const val BACKUP_MIME = "application/zip"
        private const val BACKUP_COMMENT = "Polygen Scroll project backup, format 1"
        private const val BACKUP_JSON = "project.json"
        private const val BACKUP_THUMB = "thumb.jpg"
        private const val BACKUP_PHOTOS = "photos/"
        private const val MAX_JSON_BYTES = 8 shl 20

        /** Photo files are named by the app, so anything else, a path above all, is refused. */
        fun isSafeName(name: String) = name.matches(Regex("""[A-Za-z0-9][A-Za-z0-9._-]{0,127}""")) && ".." !in name

        fun backupName(project: Project) =
            project.name.replace(Regex("""[\\/:*?"<>|]"""), "_").trim().ifEmpty { "Scroll" } + ".zip"
    }
}

/** Not a backup, or not a whole one; the message is meant for the person restoring it. */
class BackupUnreadable(message: String) : IOException(message)

/** A stored (uncompressed) entry: the CRC and size have to be known before it's written. */
private fun ZipOutputStream.putStored(name: String, file: File) {
    val crc = CRC32()
    file.inputStream().buffered().use { input ->
        val buf = ByteArray(64 shl 10)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            crc.update(buf, 0, n)
        }
    }
    val entry = ZipEntry(name).apply {
        method = ZipEntry.STORED
        size = file.length()
        compressedSize = file.length()
        this.crc = crc.value
    }
    putNextEntry(entry)
    file.inputStream().use { it.copyTo(this) }
    closeEntry()
}

private fun InputStream.readCapped(max: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(16 shl 10)
    while (true) {
        val n = read(buf)
        if (n < 0) break
        out.write(buf, 0, n)
        if (out.size() > max) throw BackupUnreadable("That isn't a Polygen Scroll backup.")
    }
    return out.toByteArray()
}
