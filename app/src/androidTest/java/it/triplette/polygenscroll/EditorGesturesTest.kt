package it.triplette.polygenscroll

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.test.platform.app.InstrumentationRegistry
import it.triplette.polygenscroll.data.PreviewPhotos
import it.triplette.polygenscroll.data.ThemeMode
import it.triplette.polygenscroll.model.Box
import it.triplette.polygenscroll.model.Item
import it.triplette.polygenscroll.model.Project
import it.triplette.polygenscroll.model.Ratio
import it.triplette.polygenscroll.render.Fonts
import it.triplette.polygenscroll.ui.editor.EditorCanvas
import it.triplette.polygenscroll.ui.editor.EditorState
import it.triplette.polygenscroll.ui.theme.PgTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File

/** Drives the real canvas with real pointer events, including the two-finger paths. */
class EditorGesturesTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var state: EditorState
    private var emptyTaps = 0
    private var textEdits = 0

    private val photo = Item.Photo("photo", Box(540f, 675f, 700f, 700f), file = "missing.jpg", pw = 2000, ph = 1000)
    private val slot = Item.Photo("slot", Box(1620f, 675f, 600f, 600f))
    private val text = Item.Text("text", Box(2700f, 300f, 600f, 120f), "Hello")

    @Before
    fun setUp() {
        Fonts.init(InstrumentationRegistry.getInstrumentation().targetContext)
        state = EditorState(Project("p", "Test", Ratio.PORTRAIT, 3, items = listOf(photo, slot, text))) {}
        rule.setContent {
            val scope = rememberCoroutineScope()
            PgTheme(ThemeMode.DARK) {
                EditorCanvas(
                    state,
                    PreviewPhotos(scope) { File(it) },
                    onTapEmptyFrame = { emptyTaps++ },
                    onEditText = { textEdits++ },
                    modifier = Modifier.fillMaxSize().testTag("canvas"),
                )
            }
        }
        rule.waitForIdle()
    }

    private fun touch(block: androidx.compose.ui.test.TouchInjectionScope.() -> Unit) {
        rule.onNodeWithTag("canvas").performTouchInput(block)
        rule.waitForIdle()
    }

    private fun screen(x: Float, y: Float) = state.view.toScreen(x, y)

    private fun item(id: String) = state.project.item(id)!!

    private fun drag(from: Offset, to: Offset) = touch {
        down(from)
        val steps = 12
        for (i in 1..steps) moveTo(from + (to - from) * (i / steps.toFloat()))
        up()
    }

    private fun tap(at: Offset) = touch {
        down(at)
        up()
    }

    @Test
    fun tapSelectsAndTapOnNothingClears() {
        tap(screen(540f, 675f))
        assertEquals("photo", state.selectedId)
        tap(screen(100f, 100f))
        assertNull(state.selectedId)
    }

    @Test
    fun tappingAnEmptyFrameAsksForAPhoto() {
        state.view.fitAll(state.project)
        rule.waitForIdle()
        tap(screen(1620f, 675f))
        assertEquals(1, emptyTaps)
        assertEquals("slot", state.selectedId)
    }

    @Test
    fun doubleTapOpensCropOrTextEdit() {
        tap(screen(540f, 675f))
        rule.mainClock.advanceTimeBy(50)
        tap(screen(540f, 675f))
        assertTrue(state.cropping)

        state.cropping = false
        state.select(null)
        state.view.fitAll(state.project)
        rule.waitForIdle()
        tap(screen(2700f, 300f))
        tap(screen(2700f, 300f))
        assertEquals(1, textEdits)
    }

    @Test
    fun draggingAnUnselectedItemPansInsteadOfMovingIt() {
        val before = state.view.x
        drag(screen(540f, 675f), screen(540f, 675f) + Offset(-300f, 0f))
        assertEquals(photo.box, item("photo").box)
        assertNotEquals(before, state.view.x)
    }

    @Test
    fun draggingTheSelectedItemMovesItAsOneUndoStep() {
        state.selectedId = "photo"
        rule.waitForIdle()
        val scale = state.view.scale
        val start = screen(540f, 675f)
        drag(start, start + Offset(0f, 130f))
        val moved = item("photo").box
        assertEquals(675f + 130f / scale, moved.cy, 12f)

        assertTrue(state.canUndo)
        state.undo()
        assertEquals(photo.box, item("photo").box)
        assertTrue(!state.canUndo)
        assertTrue(state.canRedo)
        state.redo()
        assertEquals(moved, item("photo").box)
    }

    @Test
    fun movingNearASeamSnapsOntoIt() {
        state.selectedId = "photo"
        rule.waitForIdle()
        val scale = state.view.scale
        // Bring the frame's right edge (890) to about a canvas pixel short of the seam at 1080.
        val start = screen(540f, 675f)
        drag(start, start + Offset((1080f - 890f - 3f) * scale, 0f))
        val bounds = item("photo").box.bounds()
        assertEquals(1080f, bounds.right, 0.5f)
        assertTrue("guides clear when the finger lifts", state.guides.xs.isEmpty())
    }

    @Test
    fun pinchOnTheSelectedItemScalesItNotTheView() {
        state.selectedId = "photo"
        rule.waitForIdle()
        val viewScale = state.view.scale
        val c = screen(540f, 675f)
        touch {
            pinch(c + Offset(-60f, 0f), c + Offset(-160f, 0f), c + Offset(60f, 0f), c + Offset(160f, 0f))
        }
        assertTrue("grew to ${item("photo").box.w}", item("photo").box.w > photo.box.w * 1.5f)
        assertEquals(viewScale, state.view.scale, 0.0001f)
        assertTrue(state.canUndo)
    }

    @Test
    fun pinchAwayFromTheSelectionZoomsTheView() {
        state.selectedId = "photo"
        rule.waitForIdle()
        val viewScale = state.view.scale
        val c = screen(540f, 1250f)
        touch {
            pinch(c + Offset(-50f, 0f), c + Offset(-150f, 0f), c + Offset(50f, 0f), c + Offset(150f, 0f))
        }
        assertEquals(photo.box, item("photo").box)
        assertTrue(state.view.scale > viewScale * 1.5f)
    }

    @Test
    fun cornerHandleScalesUniformly() {
        state.selectedId = "photo"
        rule.waitForIdle()
        val corner = screen(540f + 350f, 675f + 350f)
        drag(corner, corner + Offset(120f, 120f))
        val b = item("photo").box
        assertTrue(b.w > photo.box.w)
        assertEquals(b.w, b.h, 0.5f)
        assertEquals(photo.box.cx, b.cx, 0.01f)
    }

    @Test
    fun edgeHandleResizesOneSideAndKeepsTheOtherEdgeStill() {
        state.selectedId = "photo"
        rule.waitForIdle()
        val edge = screen(540f + 350f, 675f)
        drag(edge, edge + Offset(100f, 0f))
        val b = item("photo").box
        assertTrue(b.w > photo.box.w)
        assertEquals(photo.box.h, b.h, 0.01f)
        assertEquals(540f - 350f, b.bounds().left, 0.5f)
    }

    @Test
    fun rotateKnobRotates() {
        state.selectedId = "photo"
        rule.waitForIdle()
        val density = rule.density.density
        val knob = screen(540f, 675f - 350f) + Offset(0f, -34f * density)
        drag(knob, knob + Offset(200f, 60f))
        assertTrue("rot ${item("photo").box.rot}", item("photo").box.rot > 5f)
    }

    @Test
    fun cropDragPansThePhotoAndLeavesTheFrame() {
        state.selectedId = "photo"
        state.cropping = true
        rule.waitForIdle()
        val c = screen(540f, 675f)
        drag(c, c + Offset(-80f, 0f))
        val cropped = item("photo") as Item.Photo
        assertEquals(photo.box, cropped.box)
        assertTrue(cropped.panX < 0f)
    }

    @Test
    fun cropPinchZoomsThePhotoInsideTheFrame() {
        state.selectedId = "photo"
        state.cropping = true
        rule.waitForIdle()
        val c = screen(540f, 675f)
        touch {
            pinch(c + Offset(-60f, 0f), c + Offset(-160f, 0f), c + Offset(60f, 0f), c + Offset(160f, 0f))
        }
        val cropped = item("photo") as Item.Photo
        assertEquals(photo.box, cropped.box)
        assertTrue(cropped.zoom > 1.5f)
    }

    /** Press, hold past the long-press timeout, then drag and let go. */
    private fun holdAndDrag(from: Offset, to: Offset) = touch {
        down(from)
        advanceEventTime(700)
        val steps = 12
        for (i in 1..steps) moveTo(from + (to - from) * (i / steps.toFloat()))
        up()
    }

    @Test
    fun holdingAPhotoAndDroppingItOnAFrameMovesItThere() {
        state.view.fitAll(state.project)
        rule.waitForIdle()
        holdAndDrag(screen(540f, 675f), screen(1620f, 675f))
        assertEquals("missing.jpg", (item("slot") as Item.Photo).file)
        assertNull((item("photo") as Item.Photo).file)
        assertEquals("frames stay where they are", photo.box, item("photo").box)
        assertEquals(slot.box, item("slot").box)
        assertEquals("slot", state.selectedId)
        assertNull(state.swapFrom)

        state.undo()
        assertEquals("missing.jpg", (item("photo") as Item.Photo).file)
        assertNull((item("slot") as Item.Photo).file)
    }

    @Test
    fun droppingAPhotoOnNothingPutsItBack() {
        state.view.fitAll(state.project)
        rule.waitForIdle()
        holdAndDrag(screen(540f, 675f), screen(540f, 1300f))
        assertEquals(photo, item("photo"))
        assertEquals(slot, item("slot"))
        assertTrue(!state.canUndo)
    }

    @Test
    fun aQuickDragOnTheSelectedPhotoStillMovesIt() {
        state.selectedId = "photo"
        rule.waitForIdle()
        val start = screen(540f, 675f)
        drag(start, start + Offset(0f, 130f))
        assertNull(state.swapFrom)
        assertTrue(item("photo").box.cy > photo.box.cy)
        assertEquals("missing.jpg", (item("photo") as Item.Photo).file)
    }

    @Test
    fun lockedItemsCannotBeGrabbedOrSelectedByTapping() {
        state.commit(state.project.replace(photo.with(locked = true)))
        rule.waitForIdle()
        tap(screen(540f, 675f))
        assertNull(state.selectedId)
        drag(screen(540f, 675f), screen(540f, 675f) + Offset(100f, 0f))
        assertEquals(photo.box, item("photo").box)
    }
}
