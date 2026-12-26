package gallery.app

import android.graphics.BitmapFactory
import android.provider.MediaStore.MediaColumns
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.exifinterface.media.ExifInterface
import gallery.app.data.FileJob
import gallery.app.data.Photo
import gallery.app.data.Place
import gallery.app.data.Unfinished
import gallery.app.data.isHidden
import gallery.app.data.replaceContent
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.launch
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ChangesTest : ScreenTest() {
    // The row of a job comes after half a second
    private fun waitForText(text: String) = waitFor(5_000) {
        rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() && rule.onNodeWithText(text).isDisplayed()
    }

    @Test
    fun `the viewer swipes and closes`() {
        waitForPhotos()
        rule.onNodeWithContentDescription("Photo, IMG_5.jpg").performClick()
        rule.onNodeWithContentDescription("Back").assertIsDisplayed()
        picture("viewer")
        rule.onNodeWithContentDescription("Photo, IMG_5.jpg").assertExists()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Today").assertIsDisplayed()
    }

    @Test
    fun `choose, bin, undo, restore and empty`() {
        waitForPhotos()
        longPress("Photo, IMG_5.jpg")
        rule.onNodeWithText("1 selected").assertIsDisplayed()
        rule.onNodeWithContentDescription("Photo, IMG_4.jpg").performClick()
        rule.onNodeWithText("2 selected").assertIsDisplayed()
        picture("chosen")
        rule.onNodeWithContentDescription("Delete").performClick()
        waitFor(5_000) { app.library.photos?.size == 19 }
        rule.onNodeWithText("2 moved to the bin").assertIsDisplayed()
        picture("undo")
        rule.onNodeWithText("Undo").performClick()
        waitFor(5_000) { app.library.photos?.size == 21 }
        rule.waitForIdle()
        menu("Bin")
        rule.onNodeWithContentDescription("Photo, Old.jpg").assertIsDisplayed()
        picture("bin")
        menu("Empty bin")
        rule.onNodeWithText("1 item will be gone for good.").assertIsDisplayed()
        picture("empty")
        button("Delete").performClick()
        waitFor(5_000) { app.library.bin.isEmpty() }
        rule.waitForIdle()
        rule.onNodeWithText("The bin is empty").assertIsDisplayed()
        assertEquals(listOf("create_trash_request", "create_trash_request", "create_delete_request"), media.asked)
    }

    @Test
    fun `it says so when Android can't delete`() {
        waitForPhotos()
        media.refuses = true
        longPress("Photo, IMG_5.jpg")
        rule.onNodeWithContentDescription("Delete").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("What could not be deleted is still there").assertIsDisplayed()
        assertEquals(21, app.library.photos?.size)
        // Whoever says no knows it
        media.refuses = false
        rule.runOnUiThread { app.changes.launch = { app.changes.answer(false) } }
        waitFor(20_000) { rule.onAllNodesWithText("What could not be deleted is still there").fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithContentDescription("Delete").performClick()
        rule.waitForIdle()
        assertEquals(listOf("create_trash_request"), media.asked)
        rule.onNodeWithText("What could not be deleted is still there").assertDoesNotExist()
        rule.onNodeWithText("Moved to the bin").assertDoesNotExist()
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
        rule.onNodeWithText("4 selected").assertIsDisplayed()
    }

    @Test
    fun `move, copy and rename`() {
        waitForPhotos()
        longPress("Photo, IMG_5.jpg")
        menu("Move to folder")
        picture("move")
        rule.onNodeWithText("Screenshots").performClick()
        waitFor(5_000) { column("IMG_5.jpg", MediaColumns.RELATIVE_PATH) == "Pictures/Screenshots/" }
        waitFor(5_000) { app.library.photos?.count { it.folder == "Screenshots" } == 6 }
        rule.waitForIdle()
        rule.onNodeWithText("1 item moved to Screenshots.").assertIsDisplayed()
        // The real size, a copy is compared with it
        media.rows.first { it[MediaColumns.DISPLAY_NAME] == "IMG_5.jpg" }[MediaColumns.SIZE] = media.file(6).length()
        menu("Rename")
        rule.onNodeWithText("IMG_5").performTextReplacement("Lake/view")
        picture("rename")
        button("Rename").performClick()
        waitFor(5_000) { app.library.photos?.any { it.name == "Lakeview.jpg" } == true }
        rule.waitForIdle()
        menu("Copy to folder")
        rule.onNodeWithText("New folder").performClick()
        rule.onNodeWithContentDescription("Name of the folder").performTextInput("Trip")
        button("Copy").performClick()
        waitFor(5_000) { app.library.photos?.any { it.path == "Pictures/Trip/" } == true }
        rule.waitForIdle()
        assertEquals(22, app.library.photos?.size)
        val copy = media.rows.last()
        assertEquals("Lakeview.jpg", copy[MediaColumns.DISPLAY_NAME])
        assertArrayEquals(media.file(6).readBytes(), media.file(copy[MediaColumns._ID] as Long).readBytes())
    }

    @Test
    fun `a new folder inside another, and the last used folder comes first`() {
        waitForPhotos()
        longPress("Photo, IMG_5.jpg")
        menu("Move to folder")
        rule.onNodeWithText("New folder").performClick()
        rule.onNodeWithContentDescription("Name of the folder").performTextInput("Best")
        rule.onNodeWithText("Pictures").performClick()
        rule.onNodeWithText("DCIM/Camera").performClick()
        picture("new-folder")
        button("Move").performClick()
        waitFor(5_000) { app.library.photos?.count { it.path == "DCIM/Camera/Best/" } == 1 }
        rule.waitForIdle()
        assertEquals("external_primary:DCIM/Camera/Best/", app.settings.lastPlaces)
        longPress("Photo, IMG_4.jpg")
        menu("Move to folder")
        rule.onNodeWithText("Last used").assertIsDisplayed()
        rule.onNodeWithText("Best").performClick()
        waitFor(5_000) { app.library.photos?.count { it.path == "DCIM/Camera/Best/" } == 2 }
    }

    @Test
    fun `a folder is renamed and moved, and stays pinned`() {
        waitForPhotos()
        rule.runOnUiThread { app.settings.pinned = setOf("external_primary:Pictures/Screenshots/") }
        val photo = app.library.photos!!.first { it.folder == "Screenshots" }
        rule.runOnUiThread { app.tags.add(listOf(photo), listOf("Lake")) }
        button("Folders").performClick()
        fun hold(folder: String, entry: String) {
            rule.onNodeWithText(folder).performTouchInput { longClick() }
            rule.onNodeWithText(entry).performClick()
            rule.waitForIdle()
        }
        hold("Screenshots", "Rename folder")
        rule.onNode(hasSetTextAction()).performTextReplacement("Shots")
        button("Rename").performClick()
        waitFor(5_000) { app.library.photos?.count { it.path == "Pictures/Shots/" } == 5 }
        waitFor(5_000) { app.settings.pinned == setOf("external_primary:Pictures/Shots/") }
        rule.waitForIdle()
        assertEquals(setOf("Lake"), app.tags.of(app.library.photos!!.first { it.id == photo.id }))
        // A hidden folder stays hidden all the way
        rule.runOnUiThread { app.settings.hidden = setOf("external_primary:Pictures/Shots/") }
        var wasSeen = false
        rule.runOnUiThread {
            app.scope.launch {
                snapshotFlow { app.library.photos.orEmpty().any { it.folder in setOf("Shots", "Secret") && !isHidden(it, app.settings.hidden) } }.collect { wasSeen = wasSeen || it }
            }
        }
        menu("Hidden folders")
        hold("Shots", "Rename folder")
        rule.onNode(hasSetTextAction()).performTextReplacement("Secret")
        button("Rename").performClick()
        waitFor(5_000) { app.settings.hidden == setOf("external_primary:Pictures/Secret/") }
        assertFalse(wasSeen)
        rule.waitForIdle()
        hold("Secret", "Rename folder")
        rule.onNode(hasSetTextAction()).performTextReplacement("Shots")
        button("Rename").performClick()
        waitFor(5_000) { app.settings.hidden == setOf("external_primary:Pictures/Shots/") }
        assertFalse(wasSeen)
        rule.runOnUiThread { app.settings.hidden = emptySet() }
        rule.onNodeWithContentDescription("Back").performClick()
        button("Folders").performClick()
        hold("Shots", "Move folder")
        picture("move-folder")
        rule.onNodeWithText("DCIM/Camera").performClick()
        waitFor(5_000) { app.library.photos?.count { it.path == "DCIM/Camera/Shots/" } == 5 }
        waitFor(5_000) { app.settings.pinned == setOf("external_primary:DCIM/Camera/Shots/") }
        rule.waitForIdle()
        // The name is taken: nothing happens
        media.add("Other.jpg", "DCIM/Camera/Taken/", daysAgo(4))
        media.changed()
        waitForPhotos(22)
        hold("Shots", "Rename folder")
        rule.onNode(hasSetTextAction()).performTextReplacement("taken")
        button("Rename").performClick()
        waitFor(5_000) { rule.onAllNodesWithText("There is already a folder with this name").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(5, app.library.photos?.count { it.path == "DCIM/Camera/Shots/" })
    }

    @Test
    fun `folders with a nomedia file are only in the folders`() {
        media.add("Secret.jpg", "Pictures/Private/", daysAgo(0, 20), noMedia = true)
        media.add("Small.jpg", "DCIM/.thumbnails/", daysAgo(0, 20), noMedia = true)
        waitForPhotos()
        setAllFiles(true)
        rule.runOnUiThread { app.library.refresh() }
        button("Folders").performClick()
        rule.onNodeWithText("Private").assertDoesNotExist()
        settings("Folders hidden by apps")
        waitFor(5_000) { app.library.noMedia.size == 1 }
        rule.waitForIdle()
        button("All").performClick()
        rule.onNodeWithContentDescription("Photo, Secret.jpg").assertDoesNotExist()
        button("Folders").performClick()
        rule.onNodeWithText("Private").performClick()
        rule.onNodeWithContentDescription("Photo, Secret.jpg").assertIsDisplayed()
        longPress("Photo, Secret.jpg")
        rule.onNodeWithContentDescription("Delete").performClick()
        waitFor(5_000) { app.library.noMedia.isEmpty() && app.library.bin.size == 2 }
        rule.waitForIdle()
        rule.onNodeWithText("Undo").performClick()
        waitFor(5_000) { app.library.noMedia.size == 1 }
        assertEquals(emptyList<String>(), media.asked)
    }

    @Test
    fun `undo is there for five seconds, with the same space on both sides`() {
        waitForPhotos()
        longPress("Photo, IMG_5.jpg")
        rule.onNodeWithContentDescription("Delete").performClick()
        waitFor(5_000) { rule.onAllNodesWithText("Undo").fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.autoAdvance = false
        val text = rule.onNodeWithText("Moved to the bin").fetchSemanticsNode().boundsInRoot
        // The part that can be tapped has its space inside
        val undo = rule.onNodeWithText("Undo", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val width = rule.onRoot().fetchSemanticsNode().size.width
        assertEquals(text.left, width - undo.right, 2f)
        rule.mainClock.advanceTimeBy(3_000)
        rule.onNodeWithText("Undo").assertIsDisplayed()
        rule.mainClock.advanceTimeBy(2_500)
        rule.onNodeWithText("Undo").assertDoesNotExist()
        rule.mainClock.autoAdvance = true
    }

    @Test
    fun `with access to all files nothing is asked and every folder is there`() {
        media.add("Saved.jpg", "Download/", daysAgo(5))
        media.changed()
        waitForPhotos(22)
        setAllFiles(true)
        rule.runOnUiThread { app.library.refresh() }
        waitForPhotos(22)
        longPress("Photo, IMG_5.jpg")
        menu("Move to folder")
        rule.onNodeWithText("Download").performClick()
        waitFor(5_000) { app.library.photos?.count { it.path == "Download/" } == 2 }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Delete").performClick()
        waitFor(5_000) { column("IMG_5.jpg", MediaColumns.IS_TRASHED) == 1 && app.library.photos?.size == 21 }
        rule.waitForIdle()
        rule.onNodeWithText("Undo").performClick()
        waitFor(5_000) { app.library.photos?.size == 22 }
        val photo = app.library.photos!!.first { it.name == "IMG_5.jpg" }
        inApp { app.changes.favorite(listOf(photo), true) }
        waitFor(5_000) { column("IMG_5.jpg", MediaColumns.IS_FAVORITE) == 1 }
        rule.waitForIdle()
        // Gone for good: the app itself must ask, Android doesn't
        menu("Bin")
        menu("Empty bin")
        rule.onNodeWithText("1 item will be gone for good.").assertIsDisplayed()
        assertEquals(1, app.library.bin.size)
        button("Delete").performClick()
        waitFor(5_000) { app.library.bin.isEmpty() }
        assertEquals(emptyList<String>(), media.asked)
    }

    @Test
    fun `details, favorite and delete in the viewer`() {
        waitForPhotos()
        rule.onNodeWithContentDescription("Photo, IMG_5.jpg").performClick()
        rule.onNodeWithContentDescription("Details").performClick()
        rule.onNodeWithText("1200 × 900", substring = true).assertIsDisplayed()
        picture("details")
        button("Close").performClick()
        rule.onNodeWithContentDescription("Add to favorites").performClick()
        waitFor(5_000) { app.library.photos!!.first { it.name == "IMG_5.jpg" }.isFavorite }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Remove from favorites").assertIsDisplayed()
        rule.onNodeWithContentDescription("Delete").performClick()
        waitFor(5_000) { app.library.photos?.size == 20 }
        rule.waitForIdle()
        // The next one is shown
        rule.onNodeWithContentDescription("Photo, IMG_4.jpg").assertIsDisplayed()
    }

    @Test
    fun `turning a photo keeps its pixels`() {
        waitForPhotos()
        val photo = app.library.photos!!.first { it.name == "IMG_5.jpg" }
        val before = BitmapFactory.decodeFile(media.file(photo.id).path)
        // It doesn't say which side is up
        assertEquals(0, ExifInterface(media.file(photo.id)).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0))
        inApp { app.changes.turn(listOf(photo), 90) }
        waitFor(5_000) {
            ExifInterface(media.file(photo.id)).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0) == ExifInterface.ORIENTATION_ROTATE_90
        }
        assertTrue(before.sameAs(BitmapFactory.decodeFile(media.file(photo.id).path)))
    }

    @Test
    fun `a copy that is not complete leaves nothing behind`() {
        waitForPhotos()
        // The index says it is larger than what can be read
        val photo = app.library.photos!!.first { it.name == "IMG_5.jpg" }
        var count: Int? = null
        inApp { count = app.changes.copy(listOf(photo), Place(photo.volume, "Pictures/Trip/")) }
        waitFor(5_000) { count != null }
        assertEquals(0, count)
        assertEquals(22, media.rows.size)
    }

    @Test
    fun `moving many shows how far it is and can be stopped`() {
        waitForPhotos()
        val slow = Semaphore(0)
        media.slowly = slow
        button("Folders").performClick()
        rule.onNodeWithText("Screenshots").performClick()
        longPress("Photo, Screenshot_0.png")
        menu("Select all")
        menu("Move to folder")
        rule.onNodeWithText("Camera").performClick()
        waitFor(5_000) { app.changes.running.isNotEmpty() }
        slow.release(2)
        waitFor(5_000) { app.changes.running.single().done == 2 }
        waitForText("Moving 3 of 5")
        picture("job")
        button("Cancel").performClick()
        rule.onNodeWithText("Stopping after this one").assertIsDisplayed()
        // The one it is at is finished, the others stay
        slow.release(10)
        waitFor(5_000) { app.changes.running.isEmpty() }
        waitFor(5_000) { rule.onAllNodesWithText("3 items moved to Camera. The others stayed where they were.").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Stopping after this one").assertDoesNotExist()
        assertEquals(2, media.rows.count { it[MediaColumns.RELATIVE_PATH] == "Pictures/Screenshots/" })
    }

    @Test
    fun `every long job has its row, in the viewer too`() {
        waitForPhotos()
        val slow = Semaphore(0)
        media.slowly = slow
        val photos = app.library.photos!!
        val screenshots = photos.filter { it.folder == "Screenshots" }
        val single = photos.filter { it.name == "IMG_5.jpg" }
        val counts = ArrayList<Int?>()
        inApp { counts += app.changes.move(screenshots, Place(single[0].volume, "Pictures/One/")) }
        inApp { counts += app.changes.move(single, Place(single[0].volume, "Pictures/Two/")) }
        waitFor(5_000) { app.changes.running.map { it.total } == listOf(5, 1) }
        rule.onNodeWithContentDescription("Photo, IMG_5.jpg").performClick()
        waitForText("Moving 1 of 5")
        waitForText("Moving one item")
        // Nothing to stop in a single one
        assertEquals(1, rule.onAllNodesWithText("Cancel").fetchSemanticsNodes().size)
        picture("job-viewer")
        slow.release(6)
        waitFor(5_000) { counts.size == 2 }
        assertEquals(setOf<Int?>(1, 5), counts.toSet())
        assertTrue(app.changes.running.isEmpty())
    }

    @Test
    fun `only one file is written at a time, and a long job lets others in between`() {
        waitForPhotos()
        val photos = app.library.photos!!.take(5)
        val now = AtomicInteger()
        val most = AtomicInteger()
        var ended = 0
        val order = ConcurrentLinkedQueue<String>()
        fun change(who: String) = { _: Photo ->
            order += who
            most.accumulateAndGet(now.incrementAndGet(), ::maxOf)
            Thread.sleep(50)
            now.decrementAndGet()
            true
        }
        // A job and an edit without one, such as turning
        inApp { if (app.changes.edit(photos, FileJob(R.plurals.moving), change("job")) == 5) ended++ }
        inApp { if (app.changes.edit(photos, change = change("other")) == 5) ended++ }
        waitFor(10_000) { ended == 2 }
        assertEquals(1, most.get())
        assertTrue("$order", order.indexOf("other") < order.lastIndexOf("job"))
    }

    // As if Android had closed the app after some bytes of the new photo were written. Returns the photo as it was.
    private fun cutOff(name: String, bytes: Int? = null): ByteArray {
        val photos = app.library.photos!!
        val photo = photos.first { it.name == name }
        val before = media.file(photo.id).readBytes()
        val new = File(app.cacheDir, "new.jpg").apply { writeBytes(before + ByteArray(5_000) { 7 }) }
        Unfinished.keep(app, app.changes, photo.uri, new)
        media.file(photo.id).writeBytes(new.readBytes().let { it.copyOf(bytes ?: it.size) })
        return before
    }

    private fun bytesOf(name: String) = media.file(app.library.photos!!.first { it.name == name }.id).readBytes()

    private val kept get() = File(app.noBackupFilesDir, "unfinished").listFiles().orEmpty().size

    @Test
    fun `a photo that was cut off is put back`() {
        waitForPhotos()
        val before = cutOff("IMG_5.jpg", 1_000)
        assertEquals(2, kept)
        rule.runOnUiThread { app.changes.findUnfinished() }
        waitForText("Repair photos?")
        picture("repair")
        // Not now: it stays safe for the next start
        button("Cancel").performClick()
        assertEquals(1_000, bytesOf("IMG_5.jpg").size)
        assertEquals(2, kept)
        // Until then nothing else is written into it, or the good copy would be of no use
        val uri = app.library.photos!!.first { it.name == "IMG_5.jpg" }.uri
        assertThrows(IOException::class.java) { replaceContent(app, app.changes, uri, File(app.cacheDir, "new.jpg")) }
        assertEquals(1_000, bytesOf("IMG_5.jpg").size)
        assertEquals(2, kept)
        rule.runOnUiThread { app.changes.findUnfinished() }
        waitForText("Repair photos?")
        button("Put back").performClick()
        waitFor(5_000) { kept == 0 }
        assertArrayEquals(before, bytesOf("IMG_5.jpg"))
        assertEquals(listOf("create_write_request"), media.asked)
    }

    @Test
    fun `with access to all files it is put back at once, and only what is broken`() {
        waitForPhotos()
        setAllFiles(true)
        rule.runOnUiThread { app.library.refresh() }
        waitFor(5_000) { app.library.seesAll }
        val empty = cutOff("IMG_5.jpg", 0)
        // Done, but the app was closed before it could forget it
        val old = cutOff("IMG_4.jpg")
        val new = bytesOf("IMG_4.jpg")
        assertFalse(old.contentEquals(new))
        // Not begun
        val same = cutOff("IMG_3.jpg", bytesOf("IMG_3.jpg").size)
        // Another photo has its number now
        cutOff("IMG_1.jpg", 1_000)
        media.rows.first { it[MediaColumns.DISPLAY_NAME] == "IMG_1.jpg" }[MediaColumns.DISPLAY_NAME] = "Other.jpg"
        assertEquals(8, kept)
        rule.runOnUiThread { app.changes.findUnfinished() }
        waitForText("The app was closed while it changed a photo. It is back as it was before.")
        assertArrayEquals(empty, bytesOf("IMG_5.jpg"))
        assertArrayEquals(new, bytesOf("IMG_4.jpg"))
        assertArrayEquals(same, bytesOf("IMG_3.jpg"))
        val other = media.rows.first { it[MediaColumns.DISPLAY_NAME] == "Other.jpg" }
        assertEquals(1_000, media.file(other["_id"] as Long).readBytes().size)
        assertEquals(2, kept)
        assertEquals(emptyList<String>(), media.asked)
    }

    @Test
    fun `closed again while it was put back`() {
        waitForPhotos()
        setAllFiles(true)
        rule.runOnUiThread { app.library.refresh() }
        waitFor(5_000) { app.library.seesAll }
        val photo = app.library.photos!!.first { it.name == "IMG_5.jpg" }
        val before = media.file(photo.id).readBytes()
        // The new one was much smaller than what is there of the old one
        Unfinished.keep(app, app.changes, photo.uri, File(app.cacheDir, "small.jpg").apply { writeBytes(ByteArray(100)) })
        media.file(photo.id).writeBytes(before.copyOf(before.size - 500))
        rule.runOnUiThread { app.changes.findUnfinished() }
        waitForText("The app was closed while it changed a photo. It is back as it was before.")
        assertEquals(0, kept)
        assertArrayEquals(before, bytesOf("IMG_5.jpg"))
    }

    @Test
    fun `a photo that can't be written stays as it is, without a copy`() {
        waitForPhotos()
        val before = bytesOf("IMG_5.jpg")
        val uri = app.library.photos!!.first { it.name == "IMG_5.jpg" }.uri
        media.isReadOnly = true
        assertThrows(IOException::class.java) { replaceContent(app, app.changes, uri, File(app.cacheDir, "new.jpg").apply { writeBytes(ByteArray(100)) }) }
        assertArrayEquals(before, bytesOf("IMG_5.jpg"))
        assertEquals(0, kept)
    }

    @Test
    fun `nothing is kept when all goes well`() {
        waitForPhotos()
        val photo = app.library.photos!!.first { it.name == "IMG_5.jpg" }
        val changes = app.changes
        var isDone = false
        inApp {
            changes.edit(listOf(photo)) { changes.changeExif(it.uri) { exif -> exif.setAttribute(ExifInterface.TAG_ARTIST, "Me") } }
            isDone = true
        }
        waitFor(5_000) { isDone }
        assertEquals("Me", ExifInterface(media.file(photo.id)).getAttribute(ExifInterface.TAG_ARTIST))
        assertEquals(0, kept)
    }
}
