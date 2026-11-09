package it.triplette.polygenscroll

import androidx.test.platform.app.InstrumentationRegistry
import it.triplette.polygenscroll.data.BackupUnreadable
import it.triplette.polygenscroll.data.ProjectStore
import it.triplette.polygenscroll.model.Box
import it.triplette.polygenscroll.model.Item
import it.triplette.polygenscroll.model.Look
import it.triplette.polygenscroll.model.Project
import it.triplette.polygenscroll.model.ProjectJson
import it.triplette.polygenscroll.model.Ratio
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random

/** Backups out and back in, and what a damaged or hostile zip is not allowed to do. */
class BackupTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = ProjectStore(context)
    private val made = ArrayList<String>()
    private val root get() = File(context.filesDir, "projects")

    @After
    fun tearDown() {
        made.forEach(store::delete)
        File(context.filesDir, "evil").delete()
    }

    private fun bytes(seed: Int, n: Int = 50_000) = Random(seed).nextBytes(n)

    private fun sample(): Project {
        val id = store.newId().also(made::add)
        val photos = store.photosDir(id)
        File(photos, "a.jpg").writeBytes(bytes(1))
        File(photos, "b.png").writeBytes(bytes(2))
        File(photos, "c.mp4").writeBytes(bytes(3, 400_000))
        File(photos, "stray.jpg").writeBytes(bytes(4))
        store.thumb(id).writeBytes(bytes(5, 2_000))
        val project = Project(
            id, "Backup test", Ratio.PORTRAIT, 2, look = Look.PRESETS.first { it.leak > 0f },
            items = listOf(
                Item.Photo("p1", Box(500f, 600f, 400f, 500f), file = "a.jpg", pw = 10, ph = 10),
                Item.Photo("p2", Box(1500f, 600f, 400f, 500f), file = "b.png", pw = 10, ph = 10, cutout = true),
                Item.Photo("p3", Box(900f, 600f, 400f, 500f), file = "a.jpg", pw = 10, ph = 10, video = "c.mp4", videoMs = 3000, trimStart = 500),
            ),
        )
        store.save(project)
        return project
    }

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            entries.forEach { (name, data) ->
                z.putNextEntry(ZipEntry(name))
                z.write(data)
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun restore(data: ByteArray, existing: List<Project> = emptyList()) =
        store.readBackup(ByteArrayInputStream(data), existing).also { made += it.id }

    private fun noStaging() = assertTrue((root.list() ?: emptyArray()).none { it.startsWith(".restore") })

    @Test
    fun aBackupRestoresAsANewProjectWithEveryPhoto() {
        val original = sample()
        val out = ByteArrayOutputStream()
        store.writeBackup(original, out)
        val restored = restore(out.toByteArray(), listOf(original))

        assertNotEquals(original.id, restored.id)
        assertEquals("Backup test copy", restored.name)
        assertEquals(original.items, restored.items)
        assertEquals(original.look, restored.look)
        assertNotNull(store.load(restored.id))
        for (name in listOf("a.jpg", "b.png", "c.mp4")) {
            assertArrayEquals(name, store.photo(original.id, name).readBytes(), store.photo(restored.id, name).readBytes())
        }
        assertArrayEquals(store.thumb(original.id).readBytes(), store.thumb(restored.id).readBytes())
        assertFalse("unused files stay behind", store.photo(restored.id, "stray.jpg").exists())
        // On a phone without the original, the name comes back unchanged.
        assertEquals("Backup test", restore(out.toByteArray()).name)
        noStaging()
    }

    @Test
    fun aBackupNeedsEveryPhotoItUses() {
        val original = sample()
        store.photo(original.id, "b.png").delete()
        try {
            store.writeBackup(original, ByteArrayOutputStream())
            fail("wrote a backup without one of its photos")
        } catch (_: java.io.IOException) {
        }
        val json = ProjectJson.encode(original).toByteArray()
        try {
            restore(zip("project.json" to json, "photos/a.jpg" to bytes(1)))
            fail("restored a backup with photos missing")
        } catch (e: BackupUnreadable) {
            assertTrue(e.message!!.contains("missing"))
        }
        noStaging()
    }

    @Test
    fun pathsOutOfTheProjectAreRefused() {
        val project = Project("x", "Evil", Ratio.PORTRAIT, 1, items = listOf(Item.Photo("p", Box(1f, 1f, 1f, 1f), file = "a.jpg", pw = 1, ph = 1)))
        val before = store.list().size
        try {
            restore(
                zip(
                    "project.json" to ProjectJson.encode(project).toByteArray(),
                    "../evil" to bytes(1),
                    "photos/../../../evil" to bytes(1),
                    "photos/../project.json" to bytes(1),
                ),
            )
            fail("restored without its photo")
        } catch (_: BackupUnreadable) {
        }
        assertFalse(File(context.filesDir, "evil").exists())
        assertFalse(File(root, "evil").exists())

        // A project that itself points outside its folder is refused even when the file is there.
        val pointing = project.copy(items = listOf(Item.Photo("p", Box(1f, 1f, 1f, 1f), file = "../../evil", pw = 1, ph = 1)))
        try {
            restore(zip("project.json" to ProjectJson.encode(pointing).toByteArray()))
            fail("restored a project pointing outside itself")
        } catch (e: BackupUnreadable) {
            assertTrue(e.message!!.contains("damaged"))
        }
        assertEquals(before, store.list().size)
        noStaging()
    }

    @Test
    fun somethingElseIsNotABackup() {
        for (data in listOf(bytes(9, 3_000), zip("hello.txt" to "hi".toByteArray()), zip("project.json" to "{nope".toByteArray()))) {
            try {
                restore(data)
                fail("restored something that isn't a backup")
            } catch (e: BackupUnreadable) {
                assertTrue(e.message!!.contains("isn't a Polygen Scroll backup"))
            }
        }
        noStaging()
    }
}
