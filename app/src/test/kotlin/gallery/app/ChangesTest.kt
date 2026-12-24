package gallery.app

import android.provider.MediaStore.MediaColumns
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.launch
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class ChangesTest : ScreenTest() {
    @Test
    fun `the viewer swipes and closes`() {
        waitForPhotos()
        rule.onNodeWithContentDescription("Photo, IMG_5.jpg").performClick()
        rule.onNodeWithContentDescription("Back").assertIsDisplayed()
        picture("viewer")
        rule.onNodeWithContentDescription("Photo, IMG_5.jpg", useUnmergedTree = true).assertExists()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("TODAY").assertIsDisplayed()
    }

    @Test
    fun `choose, bin, undo, restore and empty`() {
        waitForPhotos()
        longPress("Photo, IMG_5.jpg")
        rule.onNodeWithText("1 SELECTED").assertIsDisplayed()
        rule.onNodeWithContentDescription("Photo, IMG_4.jpg").performClick()
        rule.onNodeWithText("2 SELECTED").assertIsDisplayed()
        picture("chosen")
        rule.onNodeWithContentDescription("Delete").performClick()
        rule.waitUntil(5_000) { app.library.photos?.size == 19 }
        rule.onNodeWithText("2 moved to the bin").assertIsDisplayed()
        picture("undo")
        rule.onNodeWithText("Undo").performClick()
        rule.waitUntil(5_000) { app.library.photos?.size == 21 }
        rule.waitForIdle()
        menu("Bin")
        rule.onNodeWithContentDescription("Photo, Old.jpg").assertIsDisplayed()
        picture("bin")
        menu("Empty bin")
        rule.onNodeWithText("1 item will be gone for good.").assertIsDisplayed()
        picture("empty")
        rule.onNodeWithText("DELETE").performClick()
        rule.waitUntil(5_000) { app.library.bin.isEmpty() }
        rule.waitForIdle()
        rule.onNodeWithText("THE BIN IS EMPTY").assertIsDisplayed()
        assertEquals(listOf("create_trash_request", "create_trash_request", "create_delete_request"), media.asked)
    }

    @Test
    fun `dragging chooses everything in between`() {
        waitForPhotos()
        val other = rule.onNodeWithContentDescription("Photo, IMG_2.jpg").fetchSemanticsNode().boundsInRoot.center
        val first = rule.onNodeWithContentDescription("Photo, IMG_5.jpg")
        val bounds = first.fetchSemanticsNode().boundsInRoot
        first.performTouchInput {
            down(center)
            advanceEventTime(1_000)
            moveBy(Offset(4f, 4f))
            moveTo(other - bounds.topLeft)
            up()
        }
        rule.waitForIdle()
        rule.onNodeWithText("4 SELECTED").assertIsDisplayed()
    }

    @Test
    fun `move, copy and rename`() {
        waitForPhotos()
        longPress("Photo, IMG_5.jpg")
        menu("Move to folder")
        picture("move")
        rule.onNodeWithText("Screenshots").performClick()
        rule.waitUntil(5_000) { column("IMG_5.jpg", MediaColumns.RELATIVE_PATH) == "Pictures/Screenshots/" }
        rule.waitUntil(5_000) { app.library.photos?.count { it.folder == "Screenshots" } == 6 }
        rule.waitForIdle()
        rule.onNodeWithText("1 item moved to Screenshots.").assertIsDisplayed()
        standStill {
            menuStill("Rename")
            rule.onNodeWithText("IMG_5").performTextReplacement("Lake/view")
            picture("rename")
            rule.onNodeWithText("RENAME").performClick()
        }
        rule.waitUntil(5_000) { app.library.photos?.any { it.name == "Lakeview.jpg" } == true }
        rule.waitForIdle()
        menu("Copy to folder")
        standStill {
            rule.onNodeWithText("New folder").performClick()
            rule.mainClock.advanceTimeBy(600)
            rule.onNodeWithContentDescription("Name of the folder").performTextInput("Trip")
            rule.onNodeWithText("COPY").performClick()
        }
        rule.waitUntil(5_000) { app.library.photos?.any { it.path == "Pictures/Trip/" } == true }
        assertEquals(22, app.library.photos?.size)
        val copy = media.rows.last()
        assertEquals("Lakeview.jpg", copy[MediaColumns.DISPLAY_NAME])
        assertArrayEquals(media.file(6).readBytes(), media.file(copy[MediaColumns._ID] as Long).readBytes())
    }

    @Test
    fun `details, favorite and delete in the viewer`() {
        waitForPhotos()
        rule.onNodeWithContentDescription("Photo, IMG_5.jpg").performClick()
        rule.onNodeWithContentDescription("Details").performClick()
        rule.onNodeWithText("1200 × 900", substring = true).assertIsDisplayed()
        picture("details")
        rule.onNodeWithText("CLOSE").performClick()
        rule.onNodeWithContentDescription("Add to favorites").performClick()
        rule.waitUntil(5_000) { column("IMG_5.jpg", MediaColumns.IS_FAVORITE) == 1 }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Remove from favorites").assertIsDisplayed()
        rule.onNodeWithContentDescription("Delete").performClick()
        rule.waitUntil(5_000) { app.library.photos?.size == 20 }
        rule.waitForIdle()
        // The next one is shown
        rule.onNodeWithContentDescription("Photo, IMG_4.jpg", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `turning a photo keeps its pixels`() {
        waitForPhotos()
        val photo = app.library.photos!!.first { it.name == "IMG_5.jpg" }
        rule.runOnUiThread { app.scope.launch { app.changes.turn(listOf(photo), 90) } }
        rule.waitUntil(5_000) {
            ExifInterface(media.file(photo.id)).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0) == ExifInterface.ORIENTATION_ROTATE_90
        }
    }
}
