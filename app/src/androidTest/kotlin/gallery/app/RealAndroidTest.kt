package gallery.app

import android.Manifest.permission.ACCESS_MEDIA_LOCATION
import android.Manifest.permission.READ_EXTERNAL_STORAGE
import android.Manifest.permission.READ_MEDIA_IMAGES
import android.Manifest.permission.READ_MEDIA_VIDEO
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import gallery.app.data.Crop
import gallery.app.data.Edit
import gallery.app.data.Painter
import gallery.app.data.Photo
import gallery.app.data.Place
import gallery.app.data.SaveResult
import gallery.app.data.editedCopy
import gallery.app.data.numberedNames
import gallery.app.data.saveEdit
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

// What the tests without a phone can only imitate: Android's own media index, its files and its questions. Few on purpose, they are slow.
// In this order, because the access to all files that the later ones have can't be taken back without ending the app.
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class RealAndroidTest {
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val app = tools.targetContext.applicationContext as GalleryApp
    private val storage = Environment.getExternalStorageDirectory()

    // As the user of adb
    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(tools.uiAutomation.executeShellCommand(command)).use { it.readBytes().decodeToString() }

    private fun waitFor(what: String, seconds: Int = 20, isDone: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + seconds * 1000
        while (!isDone()) {
            if (SystemClock.uptimeMillis() > end) throw AssertionError("Waited too long: $what. There are: ${app.library.allPhotos.map { "${it.path}${it.name} ${it.taken}" }}")
            SystemClock.sleep(100)
        }
    }

    private fun <T> inApp(work: suspend () -> T): T = runBlocking { withContext(Dispatchers.Main) { work() } }

    @Before
    fun start() {
        app.settings.askedAll = true
        val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) listOf(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO) else listOf(READ_EXTERNAL_STORAGE)
        for (permission in permissions + ACCESS_MEDIA_LOCATION) tools.uiAutomation.grantRuntimePermission(app.packageName, permission)
        shell("mkdir -p $storage/$FOLDER")
    }

    @After
    fun clean() {
        for (folder in listOf(FOLDER, OTHER)) shell("rm -rf $storage/${folder.trimEnd('/')}")
    }

    private fun seeAll() {
        shell("appops set --uid ${app.packageName} MANAGE_EXTERNAL_STORAGE allow")
        waitFor("access to all files") { Environment.isExternalStorageManager() }
        inApp { app.library.refresh() }
        assertTrue(app.library.seesAll)
    }

    private fun scan(path: String) {
        val isDone = CountDownLatch(1)
        MediaScannerConnection.scanFile(app, arrayOf(path), null) { _, _ -> isDone.countDown() }
        assertTrue("$path was not scanned", isDone.await(20, TimeUnit.SECONDS))
        inApp { app.library.refresh() }
    }

    private fun find(name: String, path: String = FOLDER) = app.library.photos.orEmpty().find { it.name == name && it.path == path }

    private fun waitForPhoto(name: String, path: String = FOLDER): Photo {
        waitFor("$path$name") { find(name, path) != null }
        return find(name, path)!!
    }

    // Only with access to all files. changed: when the file was changed for the last time
    private fun addPhoto(name: String, changed: LocalDateTime = LocalDateTime.of(2024, 6, 15, 14, 30), details: ExifInterface.() -> Unit = {}): Photo {
        val path = "$storage/$FOLDER$name"
        val file = File(path)
        val image = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888)
        Canvas(image).drawColor(Color.rgb(200, 120, 40))
        file.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        ExifInterface(file).apply {
            details()
            saveAttributes()
        }
        val size = file.length()
        setTime(path, changed)
        scan(path)
        // Android already lists it while it is still being written
        waitFor("$name with $size bytes from $changed") { find(name)?.let { it.size == size && it.modified == millis(changed) / 1000 } == true }
        return find(name)!!
    }

    // Not a file of just now: Android 11 may still read it as empty, and no Android looks at one again that changes twice in the same second
    private fun setTime(path: String, time: LocalDateTime) {
        shell("sync")
        shell("touch -m -d ${Instant.ofEpochMilli(millis(time))} $path")
    }

    // So that the next change is in another second
    private fun nextSecond() = SystemClock.sleep(1_100)

    private fun millis(time: LocalDateTime) = time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun exif(photo: Photo) = app.changes.openOriginal(photo.uri).use { ExifInterface(it) }

    @Test
    fun `1 Android asks before photos of others are changed`() {
        assertFalse("This one has to be the first", Environment.isExternalStorageManager())
        ActivityScenario.launch(MainActivity::class.java).use {
            // Made by the user of adb, so it is not from this app
            val path = "$storage/${FOLDER}Asked.png"
            shell("screencap -p $path")
            scan(path)
            val photo = waitForPhoto("Asked.png")
            waitFor("the page") { app.changes.launch != null }
            val device = UiDevice.getInstance(tools)
            fun rename(button: String): Int? = runBlocking {
                val result = app.scope.async { app.changes.rename(photo, "Answered.png") }
                val found = withContext(Dispatchers.IO) { device.wait(Until.findObject(By.res("android", button)), 20_000) }
                assertNotNull("Android didn't ask", found)
                found.click()
                result.await()
            }
            assertNull(rename("button2"))
            assertTrue(File(storage, "${FOLDER}Asked.png").exists())
            assertEquals(1, rename("button1"))
            assertEquals(photo.id, waitForPhoto("Answered.png").id)
        }
    }

    @Test
    fun `2 the date comes back also without a time zone`() {
        seeAll()
        // As an older phone writes it: no time zone. Android guesses it by the time of the file.
        val time = LocalDateTime.of(2024, 6, 15, 14, 30)
        val photo = addPhoto("Date.jpg", time) {
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2024:06:15 14:30:00")
            setLatLong(61.5, 23.75)
        }
        assertEquals(millis(time), photo.taken)
        val new = millis(LocalDateTime.of(2019, 1, 2, 3, 4, 5))
        val change = app.oldDates.begin()
        assertEquals(1, inApp { app.changes.edit(listOf(photo)) { app.changes.setDate(it, new, change) } })
        waitFor("the new date") { find(photo.name)?.taken == new }
        nextSecond()
        val old = app.oldDates.find(setOf(photo.id), change).getValue(photo.id).single()
        assertEquals(1, inApp { app.changes.edit(listOf(photo)) { app.changes.restoreDate(it, old) } })
        waitFor("the old date") { find(photo.name)?.taken == photo.taken }
        // The place, which Android leaves out for most apps, is still there
        assertEquals(61.5, exif(photo).latLong!![0], 0.001)
        // Read again from the start, as after an update of Android
        scan("$storage/$FOLDER${photo.name}")
        SystemClock.sleep(2_000)
        assertEquals(photo.taken, find(photo.name)!!.taken)
    }

    @Test
    fun `3 a photo without a date gets back the one it was shown at`() {
        seeAll()
        val time = LocalDateTime.of(2021, 3, 4, 5, 6, 7)
        val photo = addPhoto("None.jpg", time)
        assertEquals(millis(time), photo.taken)
        val change = app.oldDates.begin()
        val new = millis(LocalDateTime.of(2019, 7, 2, 3, 4, 5))
        assertEquals(1, inApp { app.changes.edit(listOf(photo)) { app.changes.setDate(it, new, change) } })
        waitFor("the new date") { find(photo.name)?.taken == new }
        nextSecond()
        val old = app.oldDates.find(setOf(photo.id), change).getValue(photo.id).single()
        assertEquals(1, inApp { app.changes.edit(listOf(photo)) { app.changes.restoreDate(it, old) } })
        waitFor("the old date") { find(photo.name)?.taken == photo.taken }
    }

    @Test
    fun `4 the date of a video`() {
        seeAll()
        val path = "$storage/${FOLDER}Video.mp4"
        shell("screenrecord --time-limit 2 $path")
        setTime(path, LocalDateTime.of(2020, 1, 2, 3, 4))
        scan(path)
        val video = waitForPhoto("Video.mp4")
        assertTrue(video.isVideo)
        val new = millis(LocalDateTime.of(2019, 7, 2, 3, 4, 5))
        val change = app.oldDates.begin()
        assertEquals(1, inApp { app.changes.edit(listOf(video)) { app.changes.setDate(it, new, change) } })
        waitFor("the new date") { find(video.name)?.taken == new }
        nextSecond()
        val old = app.oldDates.find(setOf(video.id), change).getValue(video.id).single()
        assertEquals(1, inApp { app.changes.edit(listOf(video)) { app.changes.restoreDate(it, old) } })
        waitFor("the old date") { find(video.name)?.taken?.div(1000) == old.before / 1000 }
    }

    @Test
    fun `5 many names and one that is taken`() {
        seeAll()
        val photos = listOf("a.jpg", "b.jpg", "c.jpg").mapIndexed { i, name -> addPhoto(name, LocalDateTime.of(2024, 6, 15 - i, 12, 0)) }
        inApp { app.tags.add(listOf(photos[2]), listOf("Lake")) }
        val names = numberedNames(photos, "Trip", app.library.allPhotos)
        assertEquals(3, inApp { app.changes.edit(photos) { app.changes.renameOne(it, names.getValue(it.id)) } })
        // The oldest is the first
        val first = waitForPhoto("Trip 001.jpg")
        assertEquals(photos[2].id, first.id)
        assertEquals(setOf("Lake"), app.tags.of(first))
        assertEquals(photos[0].id, waitForPhoto("Trip 003.jpg").id)
        assertFalse(File(storage, "${FOLDER}a.jpg").exists())
        // Android gives another name when this one is taken, and writes over nothing
        assertEquals(1, inApp { app.changes.rename(first, "Trip 003.jpg") })
        waitFor("another name") { app.library.photos!!.find { it.id == first.id }?.name.let { it != null && it != "Trip 001.jpg" } }
        val other = app.library.photos!!.first { it.id == first.id }
        assertTrue(other.name, other.name.startsWith("Trip 003 "))
        assertEquals(setOf("Lake"), app.tags.of(other))
        assertEquals(photos[0].id, find("Trip 003.jpg")!!.id)
        // Back, while the app still thinks of the name it asked for
        assertEquals(1, inApp { app.changes.rename(first.copy(name = "Trip 003.jpg"), "c.jpg") })
        assertEquals(setOf("Lake"), app.tags.of(waitForPhoto("c.jpg")))
    }

    @Test
    fun `6 moving to a folder of any kind`() {
        seeAll()
        val photo = addPhoto("Moved.jpg")
        inApp { app.tags.add(listOf(photo), listOf("Lake")) }
        assertEquals(1, inApp { app.changes.move(listOf(photo), Place(photo.volume, OTHER)) })
        val moved = waitForPhoto("Moved.jpg", OTHER)
        assertEquals(photo.id, moved.id)
        assertEquals(photo.taken, moved.taken)
        assertEquals(setOf("Lake"), app.tags.of(moved))
        assertTrue(File(storage, "${OTHER}Moved.jpg").length() == photo.size)
        assertFalse(File(storage, "${FOLDER}Moved.jpg").exists())
        assertEquals(1, inApp { app.changes.copy(listOf(moved), Place(photo.volume, FOLDER)) })
        assertEquals(photo.taken, waitForPhoto("Moved.jpg").taken)
        assertTrue(File(storage, "${OTHER}Moved.jpg").exists())
    }

    @Test
    fun `9 changed photos without a date stay on their day`() {
        seeAll()
        val edited = addPhoto("Cut.jpg", LocalDateTime.of(2021, 3, 4, 5, 6, 7))
        assertEquals(SaveResult.SAVED, inApp { saveEdit(app, app.changes, edited, Edit(crop = Crop(0f, 0f, 0.5f, 1f)), Painter(null), isCopy = false) })
        waitFor("the new size") { find(edited.name)?.width == 320 }
        assertEquals(edited.taken, find(edited.name)!!.taken)
        val photo = addPhoto("Turned.jpg", LocalDateTime.of(2021, 3, 4, 5, 6, 7))
        assertEquals(1, inApp { app.changes.turn(listOf(photo), 90) })
        waitFor("the turned photo") { find(photo.name)?.modified != photo.modified }
        assertEquals(photo.taken, find(photo.name)!!.taken)
    }

    @Test
    fun `7 to the bin and back and then gone for good`() {
        seeAll()
        val photo = addPhoto("Bin.jpg")
        assertEquals(listOf(photo.id), inApp { app.changes.toBin(listOf(photo)) }.photos.map { it.id })
        waitFor("the bin") { app.library.bin.any { it.id == photo.id } && find("Bin.jpg") == null }
        val inBin = app.library.bin.first { it.id == photo.id }
        assertFalse(inApp { app.changes.restore(listOf(inBin)) }.hasFailed)
        assertEquals(photo.id, waitForPhoto("Bin.jpg").id)
        assertEquals(photo.size, File(storage, "${FOLDER}Bin.jpg").length())
        assertFalse(inApp { app.changes.toBin(listOf(photo)) }.hasFailed)
        waitFor("the bin") { app.library.bin.any { it.id == photo.id } }
        assertFalse(inApp { app.changes.delete(app.library.bin.filter { it.id == photo.id }) }.hasFailed)
        waitFor("an empty bin") { app.library.bin.none { it.id == photo.id } }
        assertTrue(File(storage, FOLDER).list().orEmpty().none { "Bin.jpg" in it })
    }

    @Test
    fun `8 an edited photo replaces the old one and keeps its day`() {
        seeAll()
        val time = LocalDateTime.of(2024, 6, 15, 14, 30)
        val photo = addPhoto("Edited.jpg", time) {
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2024:06:15 14:30:00")
            setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, "+03:00")
            setLatLong(61.5, 23.75)
        }
        val edit = Edit(crop = Crop(0f, 0f, 0.5f, 1f), sharpness = 0.5f, edges = 1f)
        assertEquals(SaveResult.SAVED, inApp { saveEdit(app, app.changes, photo, edit, Painter(null), isCopy = false) })
        waitFor("the new size") { find(photo.name)?.let { it.width to it.height } == 320 to 480 }
        assertEquals(photo.taken, find(photo.name)!!.taken)
        assertEquals(61.5, exif(photo).latLong!![0], 0.001)
        val image = BitmapFactory.decodeFile("$storage/$FOLDER${photo.name}")
        assertTrue(Color.red(image.getPixel(2, 2)) < 60)
        assertTrue(Color.red(image.getPixel(160, 240)) > 180)
    }

    @Test
    fun `91 sharing from the editor leaves nothing behind`() {
        seeAll()
        val photo = addPhoto("Shared.jpg") {
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2024:06:15 14:30:00")
            setLatLong(61.5, 23.75)
        }
        val original = File(storage, "$FOLDER${photo.name}").readBytes()
        for (isClean in listOf(false, true)) {
            val (result, file) = inApp { editedCopy(app, app.changes, photo, Edit(crop = Crop(0f, 0f, 0.5f, 1f)), Painter(null), isClean) }
            assertEquals(SaveResult.SAVED, result)
            // The way the other app gets it
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", file!!)
            assertEquals("image/jpeg", app.contentResolver.getType(uri))
            val image = app.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it) }
            assertEquals(320 to 480, image.width to image.height)
            val details = app.contentResolver.openInputStream(uri)!!.use { ExifInterface(it) }
            assertNull(details.latLong)
            assertEquals(!isClean, details.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) != null)
        }
        inApp { app.library.refresh() }
        SystemClock.sleep(1_500)
        assertEquals(listOf(photo.name), File(storage, FOLDER).list()!!.toList())
        assertEquals(1, app.library.photos!!.count { it.path == FOLDER })
        assertTrue(original.contentEquals(File(storage, "$FOLDER${photo.name}").readBytes()))
    }
}

private const val FOLDER = "DCIM/GalleryTest/"

// Apps without access to all files can't write there
private const val OTHER = "GalleryTest/Trip/"
