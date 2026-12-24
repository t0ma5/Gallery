package gallery.app

import android.graphics.BitmapFactory
import android.provider.MediaStore.MediaColumns
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.exifinterface.media.ExifInterface
import gallery.app.data.Crop
import gallery.app.data.Edit
import gallery.app.data.Painter
import gallery.app.data.SaveResult
import gallery.app.data.Tone
import gallery.app.data.saveEdit
import org.junit.Assert.assertEquals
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
