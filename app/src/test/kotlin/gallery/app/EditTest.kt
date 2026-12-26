package gallery.app

import android.graphics.Bitmap
import android.graphics.Color
import gallery.app.data.Crop
import gallery.app.data.Edit
import gallery.app.data.Painter
import gallery.app.data.PhotoFilter
import gallery.app.data.PhotoFilters
import gallery.app.data.Source
import gallery.app.data.Stroke
import gallery.app.data.Tone
import gallery.app.data.blockSize
import gallery.app.data.finalSize
import gallery.app.data.render
import gallery.app.ui.EditorState
import gallery.app.ui.moveCrop
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = android.app.Application::class)
class EditTest {
    // Red and green above, blue and white below
    private fun corners(): Source {
        val image = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888)
        for (y in 0 until 20) for (x in 0 until 40) {
            image.setPixel(x, y, if (y < 10) (if (x < 20) Color.RED else Color.GREEN) else (if (x < 20) Color.BLUE else Color.WHITE))
        }
        return Source(image, 40, 20, false)
    }

    // The colors in the four corners: above left, above right, below left, below right
    private fun look(image: Bitmap) = listOf(3 to 3, image.width - 4 to 3, 3 to image.height - 4, image.width - 4 to image.height - 4).map { (x, y) -> name(image.getPixel(x, y)) }

    private fun name(color: Int): String =
        listOf("red" to Color.RED, "green" to Color.GREEN, "blue" to Color.BLUE, "white" to Color.WHITE, "black" to Color.BLACK).minBy { (_, it) ->
            abs(Color.red(it) - Color.red(color)) + abs(Color.green(it) - Color.green(color)) + abs(Color.blue(it) - Color.blue(color))
        }.first

    private fun render(edit: Edit) = render(corners(), edit, Painter(null))

    @Test
    fun `turning and mirroring`() {
        assertEquals(listOf("red", "green", "blue", "white"), look(render(Edit())))
        val turned = render(Edit().turned())
        assertEquals(20 to 40, turned.width to turned.height)
        assertEquals(listOf("blue", "red", "white", "green"), look(turned))
        assertEquals(listOf("green", "red", "white", "blue"), look(render(Edit().mirrored())))
        // Mirrored as it is seen, although it was turned before
        assertEquals(listOf("red", "blue", "green", "white"), look(render(Edit().turned().mirrored())))
        assertEquals(Edit(), Edit().turned().turned().turned().turned())
        assertEquals(Edit(), Edit().turned().mirrored().mirrored().let { it.copy(turns = (it.turns + 3) % 4) })
        assertTrue(Edit().turned().mirrored().isOnlyTurned)
        assertFalse(Edit(scale = 0.5f).isOnlyTurned)
    }

    @Test
    fun `the crop goes along when the photo is turned`() {
        val edit = Edit(crop = Crop(0.5f, 0f, 1f, 0.5f))
        assertEquals("green", look(render(edit)).distinct().single())
        assertEquals("green", look(render(edit.turned())).distinct().single())
        assertEquals("green", look(render(edit.mirrored().turned().turned())).distinct().single())
        assertEquals(20 to 10, edit.finalSize(40, 20))
        assertEquals(10 to 5, edit.copy(scale = 0.5f).finalSize(40, 20))
    }

    @Test
    fun `a straightened photo has no empty corners`() {
        val red = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        for (angle in listOf(-15f, -3.2f, 0.4f, 15f)) {
            val image = render(Source(red.copy(Bitmap.Config.ARGB_8888, true), 400, 200, false), Edit(angle = angle), Painter(null))
            for (x in 0 until image.width step 3) for (y in listOf(1, image.height - 2)) assertEquals("$angle", "red", name(image.getPixel(x, y)))
            assertEquals(2f, image.width.toFloat() / image.height, 0.05f)
            assertTrue(image.width < 400)
        }
    }

    @Test
    fun `straightening goes along with turning and mirroring`() {
        assertEquals(-5f, Edit(angle = 5f).mirrored().angle)
        assertFalse(Edit(angle = 5f).isOnlyTurned)
        // To the right: what was above in the middle is more to the right
        val line = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
            for (y in 0 until 200) for (x in 94..106) setPixel(x, y, Color.BLACK)
        }
        fun blackAt(edit: Edit, x: Float, y: Float): Boolean {
            val image = render(Source(line.copy(Bitmap.Config.ARGB_8888, true), 200, 200, false), edit, Painter(null))
            return name(image.getPixel((x * image.width).toInt(), (y * image.height).toInt())) == "black"
        }
        val edit = Edit(angle = 10f)
        assertTrue(blackAt(edit, 0.57f, 0.1f))
        assertFalse(blackAt(edit, 0.43f, 0.1f))
        assertTrue(blackAt(edit.mirrored(), 0.43f, 0.1f))
        assertTrue(blackAt(edit.turned(), 0.9f, 0.57f))
        assertTrue(blackAt(edit.turned().mirrored(), 0.1f, 0.57f))
    }

    @Test
    fun `what is under the blocks can't be read any more`() {
        // Black and white lines, as fine as those of a text
        fun lines(hasHole: Boolean = false) = Bitmap.createBitmap(640, 320, Bitmap.Config.ARGB_8888).apply {
            for (y in 0 until 320) for (x in 0 until 640) setPixel(x, y, if (x / 4 % 2 == 0) Color.BLACK else if (hasHole) Color.TRANSPARENT else Color.WHITE)
            setHasAlpha(hasHole)
        }
        val line = Stroke(floatArrayOf(200f, 160f, 440f, 160f), 0, 80f)
        fun shades(image: Bitmap, y: Int) = (220 until 420).map { Color.red(image.getPixel(it, y)) }
        for (edit in listOf(Edit(blocks = listOf(line)), Edit(blocks = listOf(line), filter = 0, scale = 1f, isMirrored = true))) {
            val image = render(Source(lines(), 640, 320, false), edit, Painter(null))
            assertTrue("${shades(image, 160).distinct()}", shades(image, 160).all { it in 90..165 })
            // Beside them nothing changed
            assertTrue(shades(image, 40).all { it < 10 || it > 245 })
        }
        assertFalse(Edit(blocks = listOf(line)).isOnlyTurned)
        // Not through a transparent photo either
        val image = render(Source(lines(hasHole = true), 640, 320, false), Edit(blocks = listOf(line)), Painter(null))
        assertTrue((220 until 420).all { Color.alpha(image.getPixel(it, 160)) in 90..165 })
        assertEquals(125f, blockSize(4000, 3000, 10f))
        assertEquals(300f, blockSize(4000, 3000, 400f))
    }

    @Test
    fun `lines stay where they were drawn`() {
        val line = Stroke(floatArrayOf(2f, 3f, 5f, 3f), Color.BLACK, 6f)
        assertEquals(listOf("black", "green", "blue", "white"), look(render(Edit(strokes = listOf(line)))))
        assertEquals(listOf("blue", "black", "white", "green"), look(render(Edit(strokes = listOf(line)).turned())))
    }

    @Test
    fun `colors`() {
        val gray = render(Edit(tone = Tone(saturation = -1f))).getPixel(3, 3)
        assertEquals(Color.red(gray), Color.blue(gray))
        assertEquals("white", look(render(Edit(tone = Tone(brightness = 1f, contrast = 0f)))).last())
        val filter = PhotoFilter().toneCurve(rgb = listOf(0 to 0, 100 to 58, 255 to 255))
        assertEquals(58, Color.red(filter.apply(Color.rgb(100, 100, 100))))
        for ((name, preset) in PhotoFilters) {
            val levels = (0..255).map { Color.red(preset.apply(Color.rgb(it, it, it))) }
            assertTrue(name, levels.zipWithNext().all { (a, b) -> b >= a })
        }
    }

    @Test
    fun `the crop frame stays inside the photo`() {
        val start = Crop(0.2f, 0.2f, 0.8f, 0.8f)
        fun move(x: Float, y: Float, left: Boolean = false, top: Boolean = false, right: Boolean = false, bottom: Boolean = false, ratio: Float? = null) =
            moveCrop(start, x, y, left, top, right, bottom, 0.1f, 0.1f, ratio)
        same(Crop(0.4f, 0f, 1f, 0.6f), move(0.9f, -0.9f))
        same(Crop(0f, 0.2f, 0.8f, 0.8f), move(-0.5f, 0.3f, left = true))
        same(Crop(0.7f, 0.2f, 0.8f, 0.8f), move(0.9f, 0f, left = true))
        same(Crop(0.2f, 0.2f, 1f, 1f), move(0.9f, 0f, right = true, bottom = true, ratio = 1f))
        same(Crop(0.7f, 0.7f, 0.8f, 0.8f), move(0.9f, 0f, left = true, top = true, ratio = 1f))
        same(Crop(0.2f, 0.2f, 1f, 0.6f), move(0.9f, 0f, right = true, bottom = true, ratio = 2f))
    }

    private fun same(expected: Crop, actual: Crop) {
        assertEquals(expected.left, actual.left, 0.001f)
        assertEquals(expected.top, actual.top, 0.001f)
        assertEquals(expected.right, actual.right, 0.001f)
        assertEquals(expected.bottom, actual.bottom, 0.001f)
    }

    @Test
    fun `undo takes back a whole movement`() {
        val state = EditorState()
        state.change { it.turned() }
        for (i in 1..10) state.change("brightness") { it.copy(tone = Tone(brightness = i / 10f)) }
        state.change("contrast") { it.copy(tone = it.tone.copy(contrast = 0.5f)) }
        state.undo()
        assertEquals(Tone(brightness = 1f), state.edit.tone)
        state.undo()
        assertEquals(Edit().turned(), state.edit)
        state.redo()
        assertEquals(1f, state.edit.tone.brightness)
        state.undo()
        state.undo()
        assertEquals(Edit(), state.edit)
        assertFalse(state.canUndo)
    }
}
