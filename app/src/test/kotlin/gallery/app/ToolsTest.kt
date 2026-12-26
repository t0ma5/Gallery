package gallery.app

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.provider.MediaStore.MediaColumns
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.exifinterface.media.ExifInterface
import gallery.app.data.Clip
import gallery.app.data.Done
import gallery.app.data.Layout
import gallery.app.data.MotionPhoto
import gallery.app.data.Place
import gallery.app.data.cleanCopy
import gallery.app.data.collage
import gallery.app.data.findDuplicates
import gallery.app.data.load
import gallery.app.data.readBackup
import gallery.app.data.removeLocation
import gallery.app.data.tagsIn
import gallery.app.data.withoutGps
import gallery.app.data.writeBackup
import gallery.app.ui.largest
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

class ToolsTest : ScreenTest() {
    @Test
    fun `duplicates are found and one of each stays`() {
        waitForPhotos()
        // Byte for byte the same, and one that only has the same size
        val first = media.file(1).readBytes()
        media.file(2).writeBytes(first)
        media.file(9).writeBytes(first)
        media.file(4).writeBytes(first.clone().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() })
        val groups = runBlocking { findDuplicates(app.contentResolver, app.library.photos!!) }
        assertEquals(1, groups.size)
        assertEquals(listOf(9L, 1L, 2L), groups[0].map { it.id })
        menu("Duplicates")
        waitFor(20_000) { rule.onAllNodesWithText("Keep").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(2, rule.onAllNodesWithText("To the bin").fetchSemanticsNodes().size)
        picture("duplicates")
        rule.onNodeWithContentDescription("Delete").performClick()
        waitFor(5_000) { app.library.photos?.size == 19 }
        rule.waitForIdle()
        rule.onNodeWithText("No duplicates").assertIsDisplayed()
    }

    @Test
    fun `tags are found by the search and move along`() {
        waitForPhotos()
        longPress("Photo, IMG_5.jpg")
        menu("Tags")
        rule.onNodeWithContentDescription("New tag, commas make several").performTextInput("Lake, Summer 24")
        button("Add").performClick()
        picture("tags")
        button("Done").performClick()
        rule.onNodeWithContentDescription("Cancel").performClick()
        val photo = app.library.photos!!.first { it.name == "IMG_5.jpg" }
        assertEquals(setOf("Lake", "Summer 24"), app.tags.of(photo))
        rule.onNodeWithContentDescription("Search").performClick()
        rule.onNodeWithContentDescription("Search").performTextInput("lake")
        rule.onNodeWithContentDescription("Photo, IMG_5.jpg").assertIsDisplayed()
        rule.onNodeWithContentDescription("Photo, IMG_4.jpg").assertDoesNotExist()
        rule.runOnUiThread { app.tags.moved(photo, name = "Other.jpg") }
        assertTrue(app.tags.of(photo).isEmpty())
        assertEquals(2, app.tags.of(photo.copy(name = "Other.jpg")).size)
        assertEquals(listOf("a", "b c"), tagsIn(" a,, b c ,a"))
    }

    @Test
    fun `tags go where the photo really is, and away with it`() {
        media.add("IMG_5.jpg", "Pictures/Screenshots/", daysAgo(30))
        media.changed()
        waitForPhotos(22)
        val (moved, other) = app.library.photos!!.filter { it.name == "IMG_5.jpg" }.sortedBy { it.path }
        rule.runOnUiThread {
            app.tags.add(listOf(moved), listOf("Lake"))
            app.tags.add(listOf(other), listOf("City"))
        }
        inApp { app.changes.move(listOf(moved), Place(other.volume, other.path)) }
        waitFor(5_000) { app.library.photos!!.any { it.name == "IMG_5 (1).jpg" } }
        val now = app.library.photos!!.first { it.name == "IMG_5 (1).jpg" }
        assertEquals(setOf("Lake"), app.tags.of(now))
        assertEquals(setOf("City"), app.tags.of(other))
        // Renamed to a name that is taken
        val tower = app.library.photos!!.first { it.name == "Screenshot_0.png" }
        rule.runOnUiThread { app.tags.add(listOf(tower), listOf("Tower")) }
        inApp { app.changes.rename(tower, "IMG_5.jpg") }
        waitFor(5_000) { app.library.photos!!.any { it.name == "IMG_5 (2).jpg" } }
        assertEquals(setOf("Tower"), app.tags.of(app.library.photos!!.first { it.name == "IMG_5 (2).jpg" }))
        assertEquals(setOf("City"), app.tags.of(other))
        assertEquals(setOf("Lake"), app.tags.of(now))
        inApp { app.changes.delete(listOf(now)) }
        waitFor(5_000) { app.tags.of(now).isEmpty() }
        assertEquals(setOf("City"), app.tags.of(other))
        // One from the bin with the same place and name leaves the tags to the photo that is there
        rule.runOnUiThread { app.tags.forget(listOf(other.copy(id = 999)), listOf(other)) }
        assertEquals(setOf("City"), app.tags.of(other))
    }

    @Test
    fun `tags of a photo in the bin are not lost when its name is taken`() {
        waitForPhotos()
        val first = app.library.photos!!.first { it.name == "IMG_5.jpg" }
        val second = app.library.photos!!.first { it.name == "IMG_4.jpg" }
        rule.runOnUiThread {
            app.tags.add(listOf(first), listOf("Lake"))
            app.tags.add(listOf(second), listOf("City"))
        }
        inApp { app.changes.toBin(listOf(first)) }
        waitFor(5_000) { app.library.bin.any { it.id == first.id } }
        inApp { app.changes.rename(second, "IMG_5.jpg") }
        waitFor(5_000) { app.library.photos!!.any { it.id == second.id && it.name == "IMG_5.jpg" } }
        assertTrue(app.tags.of(second).isEmpty())
        inApp { app.changes.restore(listOf(first)) }
        waitFor(5_000) { app.library.photos!!.any { it.id == first.id } }
        val back = app.library.photos!!.first { it.id == first.id }
        assertEquals("IMG_5 (1).jpg", back.name)
        assertTrue("Lake" in app.tags.of(back))
        assertTrue("City" in app.tags.of(first))
        // Nobody is there any more: what comes there doesn't get those tags
        rule.runOnUiThread { app.tags.moved(second.copy(name = "Plain.jpg"), name = "IMG_5.jpg") }
        assertTrue(app.tags.of(first).isEmpty())
    }

    @Test
    fun `yes from Android is not believed when nothing happened`() {
        waitForPhotos()
        val photo = app.library.photos!!.first { it.name == "IMG_5.jpg" }
        rule.runOnUiThread { app.tags.add(listOf(photo), listOf("Lake")) }
        media.fails = true
        val results = ArrayList<Done>()
        inApp {
            results += app.changes.toBin(listOf(photo))
            results += app.changes.delete(listOf(photo))
            results += app.changes.favorite(listOf(photo), true)
            results += app.changes.restore(app.library.bin)
        }
        waitFor(10_000) { results.size == 4 }
        assertEquals(4, media.asked.size)
        for (done in results) assertTrue(done.hasFailed && done.photos.isEmpty())
        assertEquals(setOf("Lake"), app.tags.of(photo))
        assertEquals(21, app.library.photos!!.size)
        media.fails = false
        inApp { results += app.changes.delete(listOf(photo)) }
        waitFor(10_000) { results.size == 5 }
        assertFalse(results.last().hasFailed)
        assertTrue(app.tags.of(photo).isEmpty())
    }

    @Test
    fun `a clean copy tells nothing`() {
        waitForPhotos()
        val photo = app.library.photos!!.first { it.name == "IMG_5.jpg" }
        ExifInterface(media.file(photo.id)).apply {
            setAttribute(ExifInterface.TAG_MODEL, "Secret camera")
            setAttribute(ExifInterface.TAG_ORIENTATION, "6")
            setLatLong(60.0, 24.0)
            saveAttributes()
        }
        val folder = File(app.cacheDir, "test")
        val clean = cleanCopy(app, photo, folder)!!
        val exif = ExifInterface(clean)
        assertNull(exif.latLong)
        assertNull(exif.getAttribute(ExifInterface.TAG_MODEL))
        assertEquals(6, exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, 0))
        assertFalse("Secret" in String(clean.readBytes(), Charsets.ISO_8859_1))
        assertNotNull(cleanCopy(app, app.library.photos!!.first { it.mime == "image/png" }, folder))
        // A name from another app stays in the folder
        for (name in listOf("../../evil.jpg", "../..", "..", "")) {
            assertEquals(folder.canonicalFile, cleanCopy(app, photo.copy(name = name), folder)!!.canonicalFile.parentFile)
        }
        // The stand-in has a photo in it, which is no video
        val video = app.library.photos!!.first { it.isVideo }
        assertNull(cleanCopy(app, video, folder))
        media.file(video.id).writeBytes(Videos.make())
        val cleanVideo = cleanCopy(app, video, folder)!!
        assertEquals("VID_1.mp4", cleanVideo.name)
        assertEquals(folder.canonicalFile, cleanCopy(app, video.copy(name = "../../shared_prefs/settings.xml"), folder)!!.canonicalFile.parentFile)
        assertFalse("60.1" in String(cleanVideo.readBytes(), Charsets.ISO_8859_1))
        assertTrue("60.1" in String(media.file(video.id).readBytes(), Charsets.ISO_8859_1))
        assertEquals("<a  b=\"1\"/>", withoutGps("<a exif:GPSLatitude=\"60,1N\"  b=\"1\"/><exif:GPSLongitude>24</exif:GPSLongitude>"))
    }

    @Test
    fun `videos and the video of motion photos lose their place`() {
        waitForPhotos()
        fun textOf(id: Long) = String(media.file(id).readBytes(), Charsets.ISO_8859_1)
        val video = app.library.photos!!.first { it.isVideo }
        media.file(video.id).writeBytes(Videos.make())
        longPress("Video, VID_1.mp4, 1:15")
        menu("Remove details")
        rule.onNodeWithText("Only the location").performClick()
        waitFor(5_000) { rule.onAllNodesWithText("Removed from 1 file").fetchSemanticsNodes().isNotEmpty() }
        assertFalse("60.1" in textOf(video.id))
        assertTrue("Secret camera" in textOf(video.id))

        val photo = app.library.photos!!.first { it.name == "IMG_5.jpg" }
        val clip = Videos.make()
        ExifInterface(media.file(photo.id)).apply {
            setAttribute(ExifInterface.TAG_XMP, "<x:xmpmeta GCamera:MotionPhoto=\"1\" GCamera:MicroVideoOffset=\"${clip.size}\"/>")
            setLatLong(60.0, 24.0)
            saveAttributes()
        }
        media.file(photo.id).appendBytes(clip)
        assertTrue("60.1699" in textOf(photo.id))
        var isDone: Boolean? = null
        inApp { isDone = app.changes.changeExif(photo.uri, alsoClip = true, ::removeLocation) }
        waitFor(5_000) { isDone != null }
        assertEquals(true, isDone)
        assertNull(ExifInterface(media.file(photo.id)).latLong)
        assertFalse("60.1699" in textOf(photo.id))
        assertTrue(Videos.PICTURE in textOf(photo.id))
    }

    @Test
    fun `the largest files come first and go to the bin`() {
        waitForPhotos()
        media.add("Long.mp4", "DCIM/Camera/", daysAgo(9), "video/mp4", 600_000, size = 900_000_000)
        media.add("Big.jpg", "Pictures/Else/", daysAgo(9), size = 40_000_000)
        media.add("Unseen.jpg", "Pictures/Hidden/", daysAgo(9), size = 990_000_000)
        media.changed()
        waitForPhotos(24)
        rule.runOnUiThread { app.settings.hidden = setOf("external_primary:Pictures/Hidden/") }
        assertEquals(listOf("Long.mp4", "Big.jpg"), largest(app.library.photos!!, app.settings.hidden).take(2).map { it.name })
        menu("Large files")
        rule.onNodeWithText("900.0 MB", substring = true).assertIsDisplayed()
        rule.onNodeWithContentDescription("Open Big.jpg").performClick()
        rule.onNodeWithContentDescription("Photo, Big.jpg").assertIsDisplayed()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Long.mp4").performClick()
        picture("large-files")
        rule.onNodeWithContentDescription("Delete").performClick()
        waitFor(5_000) { app.library.photos?.none { it.name == "Long.mp4" } == true }
        rule.waitForIdle()
        rule.onNodeWithText("Long.mp4").assertDoesNotExist()
        rule.onNodeWithText("Big.jpg").assertIsDisplayed()
    }

    @Test
    fun `share leaves the details out when it is set so`() {
        waitForPhotos()
        settings("Always share without details")
        longPress("Photo, IMG_5.jpg")
        rule.onNodeWithContentDescription("Share").performClick()
        var sent: Intent? = null
        waitFor(20_000) {
            sent = shadowOf(rule.activity).nextStartedActivity ?: sent
            sent != null
        }
        @Suppress("DEPRECATION")
        val inside = sent!!.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)
        assertEquals("${app.packageName}.files", inside!!.authority)
        // The other way is in the menu then
        menu("Share with details")
        @Suppress("DEPRECATION")
        val whole = shadowOf(rule.activity).nextStartedActivity.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)
        assertEquals("media", whole!!.authority)
    }

    @Test
    fun `a backup brings tags and folders back`() {
        waitForPhotos()
        val photo = app.library.photos!!.first { it.name == "Screenshot_3.png" }
        val key = "external_primary:Pictures/Screenshots/"
        rule.runOnUiThread {
            app.tags.add(listOf(photo), listOf("Lake"))
            app.settings.pinned = setOf(key)
            app.settings.hidden = setOf("external_primary:Pictures/Else/")
            app.settings.covers = setOf("${photo.id} $key")
            app.settings.columns = 6
            app.settings.lock = true
        }
        val text = writeBackup(app.settings, app.tags, app.library.photos!!)
        rule.runOnUiThread {
            app.tags.remove(listOf(photo), "Lake")
            app.tags.add(listOf(photo), listOf("Kept"))
            app.settings.pinned = emptySet()
            app.settings.hidden = setOf("external_primary:DCIM/Other/")
            app.settings.covers = emptySet()
            app.settings.columns = 4
            app.settings.lock = false
            readBackup(text).load(app.settings, app.tags, app.library.photos!!, seesAll = false)
        }
        assertEquals(setOf("Lake", "Kept"), app.tags.of(photo))
        assertEquals(setOf(key), app.settings.pinned)
        assertEquals(setOf("external_primary:Pictures/Else/", "external_primary:DCIM/Other/"), app.settings.hidden)
        assertEquals(setOf("${photo.id} $key"), app.settings.covers)
        assertEquals(6, app.settings.columns)
        assertFalse(app.settings.lock)
        // Sharing without details is never turned off by a file
        rule.runOnUiThread {
            app.settings.cleanShare = true
            readBackup(text).load(app.settings, app.tags, app.library.photos!!, seesAll = false)
        }
        assertTrue(app.settings.cleanShare)
        // Nothing that could hide everything, and no files of others
        assertTrue(readBackup("{\"app\":\"gallery.app\",\"version\":1,\"hidden\":[\"\",\"x\",5]}").hidden.isEmpty())
        for (other in listOf("", "[1]", "{}", "{\"app\":\"gallery.app\",\"version\":99}")) assertThrows(IOException::class.java) { readBackup(other) }
    }

    @Test
    fun `collages`() {
        val wide = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val high = Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        val side = collage(listOf(wide, high), Layout.SIDE, 400)
        assertEquals(800 + 4 + 200 to 400, side.width to side.height)
        assertEquals(Color.WHITE, side.getPixel(802, 200))
        assertEquals(Color.BLUE, side.getPixel(900, 200))
        val stack = collage(listOf(wide, high), Layout.STACK, 400)
        assertEquals(400 to 200 + 4 + 800, stack.width to stack.height)
        val grid = collage(listOf(wide, high, high), Layout.GRID, 400)
        assertEquals(804 to 804, grid.width to grid.height)
        assertEquals(Color.RED, grid.getPixel(402, 200))
        assertEquals(Color.BLUE, grid.getPixel(100, 700))
    }

    @Test
    fun `a collage is saved`() {
        waitForPhotos()
        longPress("Photo, IMG_5.jpg")
        rule.onNodeWithContentDescription("Photo, IMG_4.jpg").performClick()
        rule.onNodeWithContentDescription("Photo, IMG_3.jpg").performClick()
        menu("Collage")
        waitFor(20_000) { rule.onAllNodesWithText("Save").fetchSemanticsNodes().isNotEmpty() }
        picture("collage")
        button("Save").performClick()
        waitFor(20_000) { app.library.photos?.size == 22 }
        assertEquals("Pictures/Collages/", media.rows.last()[MediaColumns.RELATIVE_PATH])
    }

    @Test
    fun `shortcuts and the widget open the right place`() {
        waitForPhotos()
        fun open(intent: Intent) = rule.runOnUiThread { Instrumentation().callActivityOnNewIntent(rule.activity, intent) }
        open(Intent().putExtra(EXTRA_PLACE, "bin"))
        rule.onNodeWithContentDescription("Photo, Old.jpg").assertIsDisplayed()
        open(Intent().putExtra(EXTRA_PLACE, "favorites"))
        rule.onNodeWithContentDescription("Photo, IMG_2.jpg").assertIsDisplayed()
        rule.onNodeWithContentDescription("Photo, IMG_3.jpg").assertDoesNotExist()
        open(Intent().putExtra(EXTRA_PHOTO, 4L))
        rule.onNodeWithContentDescription("Details").assertIsDisplayed()
        rule.onNodeWithContentDescription("Photo, IMG_3.jpg").assertIsDisplayed()
        rule.onNodeWithContentDescription("Menu").performClick()
        picture("viewer-menu")
    }

    @Test
    fun `360° photos are known by their XMP`() {
        assertTrue(MotionPhoto.isPanorama("""<rdf:Description GPano:UsePanoramaViewer="True"/>"""))
        assertTrue(MotionPhoto.isPanorama("""<GPano:FullPanoWidthPixels>8000</GPano:FullPanoWidthPixels>"""))
        assertFalse(MotionPhoto.isPanorama("""<rdf:Description GCamera:MotionPhoto="1"/>"""))
    }

    @Test
    fun `the video of a motion photo is found and saved`() {
        waitForPhotos()
        val video = byteArrayOf(0, 0, 0, 24) + "ftypmp42".toByteArray() + ByteArray(5000) { 7 }
        val file = media.file(6)
        ExifInterface(file).apply {
            setAttribute(ExifInterface.TAG_XMP, "<x GCamera:MicroVideo=\"1\" GCamera:MicroVideoOffset=\"${video.size}\"/>")
            saveAttributes()
        }
        file.appendBytes(video)
        rule.onNodeWithContentDescription("Photo, IMG_5.jpg").performClick()
        waitFor(5_000) { rule.onAllNodesWithText("Play motion photo").fetchSemanticsNodes().isNotEmpty() }
        picture("motion")
        // To play it: the one from before goes
        val clip = Clip(file.length() - video.size, video.size.toLong())
        val uri = app.library.photos!!.first { it.name == "IMG_5.jpg" }.uri
        val first = MotionPhoto.takeOut(app, uri, clip)!!
        val second = MotionPhoto.takeOut(app, uri, clip)!!
        assertFalse(first.exists())
        assertArrayEquals(video, second.readBytes())
        menu("Save the motion video")
        waitFor(5_000) { app.library.photos?.size == 22 }
        val saved = media.rows.last()
        assertEquals("IMG_5_motion.mp4", saved[MediaColumns.DISPLAY_NAME])
        assertArrayEquals(video, media.file(saved[MediaColumns._ID] as Long).readBytes())
    }

    @Test
    fun `the slideshow hides the bars`() {
        waitForPhotos()
        rule.onNodeWithContentDescription("Photo, IMG_5.jpg").performClick()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        menuStill("Slideshow")
        rule.onNodeWithContentDescription("Details").assertDoesNotExist()
        rule.mainClock.autoAdvance = true
    }
}
