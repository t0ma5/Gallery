package gallery.app

import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.RectF
import android.provider.MediaStore.MediaColumns
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.exifinterface.media.ExifInterface
import gallery.app.data.Crop
import gallery.app.data.Edit
import gallery.app.data.Painter
import gallery.app.data.SaveResult
import gallery.app.data.Tone
import gallery.app.data.saveEdit
import gallery.app.ui.Look
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorTest : ScreenTest() {
    @Test
    fun `the editor crops, tunes, draws and saves a copy`() {
        waitForPhotos()
        rule.onNodeWithContentDescription("Photo, IMG_5.jpg").performClick()
        rule.onNodeWithContentDescription("Edit").performClick()
        waitFor(5_000) { rule.onAllNodesWithText("1200 × 900").fetchSemanticsNodes().isNotEmpty() }
        picture("editor")
        rule.onNodeWithContentDescription("Crop").performClick()
        rule.onNodeWithText("1:1").performClick()
        rule.onNodeWithContentDescription("Rotate").performClick()
        picture("editor-crop")
        rule.onNodeWithContentDescription("Colors").performClick()
        rule.onNodeWithContentDescription("Saturation").performTouchInput { click(centerLeft + Offset(20f, 0f)) }
        picture("editor-colors")
        rule.onNodeWithContentDescription("Filters").performClick()
        waitFor(5_000) { rule.onAllNodesWithText("STRUCK").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("STRUCK").performClick()
        picture("editor-filters")
        rule.onNodeWithContentDescription("Draw").performClick()
        rule.onNodeWithContentDescription("Red").performClick()
        rule.onAllNodesWithContentDescription("Photo, IMG_5.jpg").onLast().performTouchInput { swipe(center - Offset(200f, 200f), center + Offset(200f, 100f)) }
        picture("editor-draw")
        rule.onNodeWithContentDescription("Text").performClick()
        rule.onNodeWithContentDescription("Your text").performTextInput("Hello")
        rule.onAllNodesWithText("ADD").onLast().performClick()
        picture("editor-text")
        rule.onNodeWithContentDescription("Emoji").performClick()
        rule.onNodeWithText("ADD").performClick()
        picture("editor-emoji")
        rule.onNodeWithText("🔥").performClick()
        rule.onNodeWithContentDescription("Undo").performClick()
        rule.onNodeWithContentDescription("Redo").assertIsEnabled()
        rule.onNodeWithContentDescription("Save").performClick()
        rule.onNodeWithText("Save a copy").performClick()
        waitFor(20_000) { app.library.photos?.size == 22 }
        val copy = media.rows.last()
        assertEquals("IMG_5_edited.jpg", copy[MediaColumns.DISPLAY_NAME])
        val image = BitmapFactory.decodeFile(media.file(copy[MediaColumns._ID] as Long).path)
        assertEquals(900 to 900, image.width to image.height)
    }

    @Test
    fun `two fingers zoom while drawing`() {
        waitForPhotos()
        rule.onNodeWithContentDescription("Photo, IMG_5.jpg").performClick()
        rule.onNodeWithContentDescription("Edit").performClick()
        waitFor(5_000) { rule.onAllNodesWithText("1200 × 900").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Draw").performClick()
        rule.onNodeWithText("ZOOM WITH TWO FINGERS").assertIsDisplayed()
        rule.onNodeWithContentDescription("Red").performClick()
        val canvas = rule.onAllNodesWithContentDescription("Photo, IMG_5.jpg").onLast()
        canvas.performTouchInput { pinch(center - Offset(40f, 0f), center - Offset(160f, 0f), center + Offset(40f, 0f), center + Offset(160f, 0f)) }
        rule.onNodeWithText("SHOW THE WHOLE PHOTO", substring = true).assertIsDisplayed()
        // The fingers drew nothing
        rule.onNodeWithContentDescription("Undo").assertIsNotEnabled()
        canvas.performTouchInput { swipe(center - Offset(100f, 0f), center + Offset(100f, 0f)) }
        picture("editor-zoom")
        rule.onNodeWithText("SHOW THE WHOLE PHOTO", substring = true).performClick()
        rule.onNodeWithText("ZOOM WITH TWO FINGERS").assertIsDisplayed()
        picture("editor-zoomed-out")
        rule.onNodeWithContentDescription("Save").performClick()
        rule.onNodeWithText("Save a copy").performClick()
        waitFor(20_000) { app.library.photos?.size == 22 }
        val image = BitmapFactory.decodeFile(media.file(media.rows.last()[MediaColumns._ID] as Long).path)
        fun isRed(x: Int, y: Int) = image.getPixel(x, y).let { Color.red(it) > Color.blue(it) + 80 }
        // Where the finger was, and only a fourth as long as without the zoom
        assertTrue(isRed(600, 450))
        val length = (0 until 1200).count { isRed(it, 450) }
        val canvasWidth = canvas.fetchSemanticsNode().size.width
        assertEquals(1200f * 200 / canvasWidth / 4, length.toFloat(), 40f)
    }

    @Test
    fun `blocks hide a part`() {
        waitForPhotos()
        rule.onNodeWithContentDescription("Photo, IMG_5.jpg").performClick()
        rule.onNodeWithContentDescription("Edit").performClick()
        waitFor(5_000) { rule.onAllNodesWithText("1200 × 900").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Hide with blocks").performClick()
        rule.onAllNodesWithContentDescription("Photo, IMG_5.jpg").onLast().performTouchInput { swipe(center - Offset(250f, 120f), center + Offset(150f, 100f)) }
        picture("editor-blocks")
        rule.onNodeWithContentDescription("Undo").performClick()
        rule.onNodeWithContentDescription("Save").assertDoesNotExist()
    }

    @Test
    fun `the look stays on the photo`() {
        val photo = RectF(0f, 100f, 400f, 300f)
        // Twice as large around the left edge
        val look = Look().moved(photo, 400f, 400f, 2f, Offset(0f, 200f), Offset.Zero)
        assertEquals(Look(2f, 0.25f, 0.5f), look)
        // Not further than its edge, and never smaller than whole
        assertEquals(Look(2f, 0.25f, 0.5f), look.moved(RectF(0f, 0f, 800f, 400f), 400f, 400f, 1f, Offset(200f, 200f), Offset(500f, 0f)))
        assertEquals(Look(), look.moved(RectF(0f, 0f, 800f, 400f), 400f, 400f, 0.1f, Offset(200f, 200f), Offset(50f, 0f)))
    }

    @Test
    fun `only turned and mirrored is saved without touching the pixels`() {
        waitForPhotos()
        val photo = app.library.photos!!.first { it.name == "IMG_5.jpg" }
        var result: SaveResult? = null
        inApp { result = saveEdit(app, app.changes, photo, Edit(turns = 1, isMirrored = true), Painter(null), isCopy = false) }
        waitFor(20_000) { result != null }
        assertEquals(SaveResult.SAVED, result)
        assertEquals(ExifInterface.ORIENTATION_TRANSVERSE, ExifInterface(media.file(photo.id)).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0))
        val image = BitmapFactory.decodeFile(media.file(photo.id).path)
        assertEquals(1200 to 900, image.width to image.height)
    }

    @Test
    fun `replacing the original keeps its details`() {
        waitForPhotos()
        val photo = app.library.photos!!.first { it.name == "IMG_5.jpg" }
        ExifInterface(media.file(photo.id)).apply {
            setAttribute(ExifInterface.TAG_MODEL, "Camera 1")
            setLatLong(60.0, 24.0)
            saveAttributes()
        }
        var result: SaveResult? = null
        val edit = Edit(turns = 1, crop = Crop(0f, 0f, 1f, 0.5f), scale = 0.5f, tone = Tone(saturation = -1f))
        inApp { result = saveEdit(app, app.changes, photo, edit, Painter(null), isCopy = false) }
        waitFor(20_000) { result != null }
        assertEquals(SaveResult.SAVED, result)
        val file = media.file(photo.id)
        val image = BitmapFactory.decodeFile(file.path)
        assertEquals(450 to 300, image.width to image.height)
        val exif = ExifInterface(file)
        assertEquals("Camera 1", exif.getAttribute(ExifInterface.TAG_MODEL))
        assertEquals(60.0, exif.latLong!![0], 0.001)
        assertEquals(21, app.library.photos?.size)
    }
}
