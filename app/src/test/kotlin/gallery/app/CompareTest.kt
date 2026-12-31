package gallery.app

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RectF
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.exifinterface.media.ExifInterface
import gallery.app.data.Crop
import gallery.app.data.Edit
import gallery.app.data.Painter
import gallery.app.data.SaveResult
import gallery.app.data.Stroke
import gallery.app.data.editedCopy
import gallery.app.data.saveEdit
import gallery.app.ui.Look
import gallery.app.ui.placeOf
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

// Two photos side by side, and sharing from the editor without saving
class CompareTest : ScreenTest() {
    private fun photo(name: String) = app.library.photos!!.first { it.name == name }

    private fun shows(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `both sides show the same part`() {
        // The same photo, once smaller: the same place on the screen
        val look = Look(4f, 0.3f, 0.7f)
        assertEquals(look.placeOf(4000, 3000, 400f, 300f), look.placeOf(1000, 750, 400f, 300f))
        // The whole photo in the middle
        assertEquals(RectF(0f, 50f, 400f, 350f), Look().placeOf(4000, 3000, 400f, 400f))
        // The middle of the area is that part of the photo
        val place = look.placeOf(4000, 3000, 400f, 300f)
        assertEquals(0.3f, (200f - place.left) / place.width(), 0.001f)
        assertEquals(0.7f, (150f - place.top) / place.height(), 0.001f)
        // No empty space beside a photo that is larger than its area
        val corner = Look(2f, 0f, 1f).placeOf(4000, 3000, 400f, 300f)
        assertEquals(0f, corner.left, 0.001f)
        assertEquals(300f, corner.bottom, 0.001f)
        // What is under the fingers stays under them
        val whole = Look().placeOf(4000, 3000, 400f, 300f)
        val near = Look().moved(whole, 400f, 300f, 3f, Offset(100f, 100f), Offset.Zero).placeOf(4000, 3000, 400f, 300f)
        assertEquals(0.25f, (100f - near.left) / near.width(), 0.001f)
        assertEquals(1f / 3, (100f - near.top) / near.height(), 0.001f)
    }

    @Test
    fun `two photos are compared, one goes to the bin`() {
        waitForPhotos()
        longPress("Photo, IMG_5.jpg")
        rule.onNodeWithContentDescription("Menu").performClick()
        // Not with one alone
        rule.onNodeWithText("Compare").assertDoesNotExist()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        if (!shows("1 selected")) longPress("Photo, IMG_5.jpg")
        rule.onNodeWithContentDescription("Photo, IMG_4.jpg").performClick()
        menu("Compare")
        rule.onNodeWithContentDescription("Photo, IMG_5.jpg").assertIsDisplayed()
        rule.onNodeWithContentDescription("Photo, IMG_4.jpg").assertIsDisplayed()
        rule.onNodeWithText("Next").assertDoesNotExist()
        val before = picture("compare")
        rule.onNodeWithContentDescription("Photo, IMG_5.jpg").performTouchInput { doubleClick(center - Offset(100f, 60f)) }
        rule.mainClock.advanceTimeBy(500)
        val after = picture("compare-zoomed")
        // The other one moved along
        fun lower(image: Bitmap) = Bitmap.createBitmap(image, 0, image.height * 6 / 10, image.width, image.height * 3 / 10)
        assertFalse(lower(before).sameAs(lower(after)))
        rule.onNodeWithContentDescription("Delete IMG_4.jpg").performClick()
        waitFor(5_000) { app.library.photos?.none { it.name == "IMG_4.jpg" } == true }
        rule.waitForIdle()
        // Nothing left to compare it with
        rule.onNodeWithContentDescription("Delete IMG_5.jpg").assertDoesNotExist()
        rule.onNodeWithContentDescription("Photo, IMG_3.jpg").assertIsDisplayed()
    }

    @Test
    fun `with more photos each side goes on to the next`() {
        waitForPhotos()
        longPress("Photo, IMG_5.jpg")
        for (i in listOf(4, 3)) rule.onNodeWithContentDescription("Photo, IMG_$i.jpg").performClick()
        menu("Compare")
        fun there() = (3..5).filter { i -> rule.onAllNodesWithText("IMG_$i.jpg").fetchSemanticsNodes().isNotEmpty() }
        val start = there()
        assertEquals(2, start.size)
        rule.onAllNodesWithText("Next").onFirst().performClick()
        rule.waitForIdle()
        val next = there()
        assertEquals(2, next.size)
        assertNotEquals(start, next)
        picture("compare-more")
        // One of three in the bin: the other two are compared
        rule.onNodeWithContentDescription("Delete IMG_${next[0]}.jpg").performClick()
        waitFor(5_000) { app.library.photos?.none { it.name == "IMG_${next[0]}.jpg" } == true }
        rule.waitForIdle()
        assertEquals((3..5).toList() - next[0], there())
        rule.onNodeWithText("Next").assertDoesNotExist()
    }

    private fun sharedFile(): File {
        var sent: Intent? = null
        waitFor(20_000) {
            sent = shadowOf(rule.activity).nextStartedActivity ?: sent
            sent != null
        }
        @Suppress("DEPRECATION")
        val inside = sent!!.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals("image/jpeg", inside.type)
        @Suppress("DEPRECATION")
        val uri = inside.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)!!
        assertEquals("${app.packageName}.files", uri.authority)
        return File(app.cacheDir, "share").walk().single { it.isFile && it.name == uri.lastPathSegment }
    }

    @Test
    fun `the editor shares without saving`() {
        waitForPhotos()
        rule.onNodeWithContentDescription("Photo, IMG_5.jpg").performClick()
        rule.onNodeWithContentDescription("Edit").performClick()
        waitFor(5_000) { shows("1200 × 900") }
        // Nothing to share yet
        rule.onNodeWithContentDescription("Share").assertDoesNotExist()
        rule.onNodeWithContentDescription("Crop").performClick()
        rule.onNodeWithText("1:1").performClick()
        picture("editor-share")
        rule.onNodeWithContentDescription("Share").performClick()
        val file = sharedFile()
        assertEquals("IMG_5_edited.jpg", file.name)
        val image = BitmapFactory.decodeFile(file.path)
        assertEquals(900 to 900, image.width to image.height)
        // No new photo, the old one is as it was, and the editor is still open with the change
        rule.waitForIdle()
        assertEquals(21, app.library.photos!!.size)
        assertEquals(1200, BitmapFactory.decodeFile(media.file(6).path).width)
        rule.onNodeWithContentDescription("Undo").performClick()
        waitFor(5_000) { rule.onAllNodesWithText("1:1").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun `turned copies of photos without a date stay on their day`() {
        waitForPhotos()
        val photo = photo("IMG_5.jpg").let { it.copy(taken = 1_600_000_000_000, size = media.file(it.id).length()) }
        inApp { assertEquals(SaveResult.SAVED, saveEdit(app, app.changes, photo, Edit().turned(), Painter(null), isCopy = true)) }
        waitFor(10_000) { app.library.photos?.size == 22 }
        val copy = app.library.photos!!.first { it.name == "IMG_5_edited.jpg" }
        assertTrue(ExifInterface(media.file(copy.id)).getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)!!.startsWith("2020:09:13"))
    }

    @Test
    fun `an edited copy has the details only when they are wanted`() {
        waitForPhotos()
        val photo = photo("IMG_5.jpg")
        ExifInterface(media.file(photo.id)).apply {
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2019:03:04 05:06:07")
            setAttribute(ExifInterface.TAG_MODEL, "Camera")
            setLatLong(61.5, 23.75)
            saveAttributes()
        }
        val edit = Edit(crop = Crop(0f, 0f, 0.5f, 1f), blocks = listOf(Stroke(floatArrayOf(100f, 100f, 300f, 100f), 0, 80f)))
        fun copy(isClean: Boolean, name: String = photo.name): File {
            val (result, file) = runBlocking { editedCopy(app, app.changes, photo.copy(name = name), edit, Painter(null), isClean) }
            assertEquals(SaveResult.SAVED, result)
            return file!!
        }
        val whole = ExifInterface(copy(isClean = false))
        assertEquals("2019:03:04 05:06:07", whole.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
        // Never the place, as Android hides it from most apps too
        assertNull(whole.latLong)
        // Or what is under the blocks could be seen there
        assertFalse(whole.hasThumbnail())
        val clean = ExifInterface(copy(isClean = true))
        assertNull(clean.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
        assertNull(clean.getAttribute(ExifInterface.TAG_MODEL))
        assertNull(clean.latLong)
        // Another app may give any name
        val share = File(app.cacheDir, "share").canonicalPath + File.separator
        assertTrue(copy(isClean = true, name = "../../shared_prefs/settings.xml").canonicalPath.startsWith(share))
        assertEquals(22, media.rows.size)
    }
}
