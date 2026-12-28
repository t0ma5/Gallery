package gallery.app

import android.app.KeyguardManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.SystemClock
import android.provider.MediaStore.MediaColumns
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.exifinterface.media.ExifInterface
import gallery.app.data.VideoPlaces
import gallery.app.data.dateInName
import gallery.app.data.datesInNames
import gallery.app.data.findSimilar
import gallery.app.data.foldersOf
import gallery.app.data.isAlike
import gallery.app.data.lookOf
import gallery.app.data.movedDates
import gallery.app.data.openBranches
import gallery.app.data.sameDate
import gallery.app.data.setVideoDate
import gallery.app.data.treeOf
import gallery.app.data.typedDate
import gallery.app.ui.decisionsOf
import gallery.app.ui.monthsOf
import gallery.app.ui.tidiedUntil
import gallery.app.ui.withDecisions
import gallery.app.ui.withTidied
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

// Dates, similar photos, tidying up, long videos, folders inside folders, the lock of the hidden folders
class TidyTest : ScreenTest() {
    private val helsinki = ZoneId.of("Europe/Helsinki")

    private fun named(name: String) = dateInName(name, helsinki)?.let { "${it.day}" + (it.time?.let { time -> " $time" } ?: "") }

    @Test
    fun `dates in names`() {
        assertEquals("2024-06-15 14:30:05", named("IMG_20240615_143005.jpg"))
        assertEquals("2024-06-15 14:30:05", named("20240615_143005_100.jpg"))
        assertEquals("2024-06-15 14:30:05", named("20240615143005.jpg"))
        assertEquals("2024-06-15 14:30:05", named("Screenshot_2024-06-15-14-30-05-123_com.app.png"))
        assertEquals("2024-06-15 14:30:05", named("WhatsApp Image 2024-06-15 at 14.30.05.jpeg"))
        assertEquals("2024-06-15 14:30:05", named("signal-2024-06-15-14-30-05-123.jpg"))
        assertEquals("2024-06-15", named("IMG-20240615-WA0012.jpg"))
        // The day is right, 99 is no hour
        assertEquals("2024-06-15", named("20240615_99.jpg"))
        assertEquals("2024-06-15T11:30:05Z", java.time.Instant.ofEpochMilli(dateInName("PXL_20240615_113005123.jpg", helsinki)!!.millis).toString())
        // Those of one day stay in their order
        assertEquals(11_000L, dateInName("IMG-20240615-WA0012.jpg", helsinki)!!.millis - dateInName("IMG-20240615-WA0001.jpg", helsinki)!!.millis)
        assertEquals("2024-06-15", named("FB_IMG_1718450000000.jpg")!!.take(10))
        for (none in listOf("IMG_1234.jpg", "20241399.jpg", "received_102406151430051.jpg", "20990615_143005.jpg", "DSC00123.JPG", "2024.jpg")) assertNull(none, named(none))
    }

    @Test
    fun `typed dates, and many at once`() {
        val expected = LocalDateTime.of(2024, 6, 15, 14, 30).atZone(helsinki).toInstant().toEpochMilli()
        for ((day, time) in listOf("2024-06-15" to "14:30", "20240615" to "1430", "2024.6.15" to "14 30")) assertEquals(expected, typedDate(day, time, helsinki))
        for ((day, time) in listOf("2024-13-15" to "14:30", "15-06-2024" to "14:30", "2024-06-15" to "", "2024-06-15" to "25:00", "1950-06-15" to "14:30", "2099-06-15" to "14:30")) {
            assertNull("$day $time", typedDate(day, time, helsinki))
        }
        waitForPhotos()
        val photos = app.library.photos!!.filter { it.name in listOf("IMG_1.jpg", "IMG_3.jpg", "IMG_5.jpg") }
        val ids = photos.sortedBy { it.taken }.map { it.id }
        assertEquals(listOf(0L, 1000L, 2000L), sameDate(photos, expected).let { dates -> ids.map { dates.getValue(it) - expected } })
        assertEquals(listOf(0L, 7_200_000L, 14_400_000L), movedDates(photos, expected)!!.let { dates -> ids.map { dates.getValue(it) - expected } })
        assertNull(movedDates(photos, System.currentTimeMillis() + 80_000_000))
    }

    @Test
    fun `the date goes into the photo`() {
        media.add("IMG-20240615-WA0001.jpg", "DCIM/Camera/", daysAgo(0, 8))
        media.changed()
        waitForPhotos(22)
        longPress("Photo, IMG-20240615-WA0001.jpg")
        menu("Change date")
        rule.onNodeWithText("15 June 2024, 12:00").assertIsDisplayed()
        picture("date")
        rule.onNodeWithText("From the file name").performClick()
        val photo = app.library.photos!!.first { it.name == "IMG-20240615-WA0001.jpg" }
        waitFor(10_000) { ExifInterface(media.file(photo.id)).getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) == "2024:06:15 12:00:01" }
        assertNotNull(ExifInterface(media.file(photo.id)).getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL))
        assertNotNull(BitmapFactory.decodeFile(media.file(photo.id).path))
        waitFor(5_000) { rule.onAllNodesWithText("Date changed").fetchSemanticsNodes().isNotEmpty() }
        // Typed. This one has no date in its name, so the box asks at once.
        rule.onNodeWithContentDescription("Cancel").performClick()
        longPress("Photo, IMG_5.jpg")
        menu("Change date")
        // The old dates are read first
        waitFor(5_000) { rule.onAllNodesWithText(java.time.LocalDate.now().toString()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(java.time.LocalDate.now().toString()).performTextReplacement("2023-02-30")
        button("Change").assertDoesNotExist()
        rule.onNodeWithText("2023-02-30").performTextReplacement("20230228")
        picture("date-typed")
        button("Change").performClick()
        val typed = app.library.photos!!.first { it.name == "IMG_5.jpg" }
        waitFor(10_000) { ExifInterface(media.file(typed.id)).getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) == "2023:02:28 06:00:00" }
        // A photo that is on the right day already keeps its time
        assertTrue(datesInNames(listOf(photo.copy(taken = LocalDateTime.of(2024, 6, 15, 9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()))).isEmpty())
        // Neither does one from another time zone, or some seconds beside its name
        val right = LocalDateTime.of(2024, 6, 15, 14, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        fun isOffered(apart: Long) = datesInNames(listOf(photo.copy(name = "IMG_20240615_143000.jpg", taken = right + apart))).isNotEmpty()
        for (apart in listOf(0L, 2_000L, -1_500L, 11 * 3_600_000L, -5 * 3_600_000L - 1_800_000L + 1_000L)) assertFalse("$apart", isOffered(apart))
        for (apart in listOf(60_000L, 40 * 3_600_000L, 400 * 86_400_000L, -7 * 60_000L)) assertTrue("$apart", isOffered(apart))
        assertTrue(datesInNames(listOf(photo.copy(isNoMedia = true, taken = right + 60_000_000_000))).isEmpty())
    }

    @Test
    fun `the date goes into the video, and nothing else changes`() {
        val old = Videos.make()
        val file = File(app.cacheDir, "date.mp4").apply { writeBytes(old) }
        val millis = LocalDateTime.of(2024, 6, 15, 14, 30).toInstant(ZoneOffset.UTC).toEpochMilli()
        RandomAccessFile(file, "rw").use { setVideoDate(it.channel, it.channel, millis) }
        val new = file.readBytes()
        assertEquals(old.size, new.size)
        val text = String(new, Charsets.ISO_8859_1)
        val seconds = ByteBuffer.wrap(new).getInt(text.indexOf("mvhd") + 8).toLong() and 0xffffffffL
        assertEquals(millis / 1000, seconds - 2_082_844_800L)
        // The video and two tracks, with two times each
        val changed = old.indices.filter { old[it] != new[it] }
        assertTrue(changed.size in 5..20)
        val times = listOf("mvhd", "tkhd", "mdhd").flatMap { name -> Regex(name).findAll(text).map { it.range.first + 8 } }
        assertEquals(5, times.size)
        assertTrue(changed.all { at -> times.any { at in it until it + 4 } })
    }

    private fun drawn(seed: Int): Bitmap = Bitmap.createBitmap(180, 135, Bitmap.Config.ARGB_8888).apply {
        val random = java.util.Random(seed.toLong())
        val fields = IntArray(108) { 60 + random.nextInt(130) }
        for (y in 0 until height) for (x in 0 until width) fields[y / 15 * 12 + x / 15].let { setPixel(x, y, Color.rgb(it, it, it)) }
    }

    @Test
    fun `similar photos`() {
        val first = lookOf(drawn(1))!!
        val smaller = lookOf(Bitmap.createScaledBitmap(drawn(1), 90, 68, true))!!
        assertTrue(isAlike(first, smaller, Long.MAX_VALUE))
        assertFalse(isAlike(first, lookOf(drawn(2))!!, 0))
        val white = lookOf(Bitmap.createBitmap(180, 135, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) })!!
        assertFalse(isAlike(white, white, 0))

        waitForPhotos()
        fun write(id: Long, image: Bitmap) = media.file(id).outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        write(3, drawn(7))
        write(12, Bitmap.createScaledBitmap(drawn(7), 120, 90, true))
        write(5, drawn(8))
        val groups = runBlocking { findSimilar(app, app.library.photos!!) }
        assertEquals(setOf(3L, 12L), groups.first { group -> group.any { it.id == 3L } }.map { it.id }.toSet())
        assertTrue(groups.none { group -> group.any { it.id == 5L } })
        menu("Similar photos")
        waitFor(20_000) { rule.onAllNodesWithText("Tap the picture", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("To the bin").assertDoesNotExist()
        picture("similar")
        val name = app.library.photos!!.first { it.id == 12L }.name
        rule.onNodeWithText(name).performClick()
        rule.onNodeWithText("To the bin").assertIsDisplayed()
        rule.onNodeWithContentDescription("Delete").performClick()
        waitFor(5_000) { app.library.photos?.none { it.name == name } == true }
    }

    @Test
    fun `a month is tidied up`() {
        waitForPhotos()
        // A month of its own
        for (i in 0 until 3) media.add("Trip_$i.jpg", "DCIM/Trip/", daysAgo(100, 10 + i), size = 5_000_000)
        media.changed()
        waitForPhotos(24)
        val month = monthsOf(app.library.photos!!).first { month -> month.photos.any { it.name == "Trip_0.jpg" } }
        assertEquals(3, month.photos.size)
        menu("Tidy up")
        picture("tidy-months")
        rule.onNodeWithText(month.name).performClick()
        rule.onNodeWithText("1 of 3", substring = true).assertIsDisplayed()
        picture("tidy")
        button("To the bin").performClick()
        rule.onNodeWithText("2 of 3", substring = true).assertIsDisplayed()
        rule.onNodeWithContentDescription("Undo").performClick()
        rule.onNodeWithText("1 of 3", substring = true).assertIsDisplayed()
        button("To the bin").performClick()
        button("Keep").performClick()
        // In the middle: back shows what was chosen, and it can go on
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Not finished yet").assertIsDisplayed()
        // Left altogether, it goes on where it was
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Begun").assertIsDisplayed()
        rule.onNodeWithContentDescription("Back").performClick()
        menu("Tidy up")
        rule.onNodeWithText(month.name).performClick()
        rule.onNodeWithText("3 of 3", substring = true).assertIsDisplayed()
        button("To the bin").performClick()
        rule.onNodeWithText("You have seen them all").assertIsDisplayed()
        rule.onNodeWithText("2 items chosen for the bin, 10.0 MB", substring = true).assertIsDisplayed()
        picture("tidy-end")
        assertEquals(24, app.library.photos!!.size)
        button("To the bin").performClick()
        waitFor(5_000) { app.library.photos?.size == 22 }
        assertEquals(1, column("Trip_2.jpg", MediaColumns.IS_TRASHED))
        assertEquals(0, column("Trip_1.jpg", MediaColumns.IS_TRASHED))
        rule.waitForIdle()
        rule.onNodeWithText("Done").assertIsDisplayed()
        assertEquals(month.photos.maxOf { it.id }, tidiedUntil(app.settings.tidied, month.key))
        assertTrue(app.settings.tidying.isEmpty())
        assertEquals(listOf(5L, -7L), decisionsOf(withDecisions(setOf("2026-05 1"), "2026-06", listOf(5L, -7L)), "2026-06"))
        assertEquals(setOf("2026-06 9", "2026-05 4"), withTidied(setOf("2026-06 3", "2026-05 4"), "2026-06", 9))
    }

    @Test
    fun `what was kept is still known after a part went to the bin`() {
        waitForPhotos()
        for (i in 0 until 3) media.add("Trip_$i.jpg", "DCIM/Trip/", daysAgo(100, 10 + i))
        media.changed()
        waitForPhotos(24)
        val month = monthsOf(app.library.photos!!).first { month -> month.photos.any { it.name == "Trip_0.jpg" } }
        menu("Tidy up")
        rule.onNodeWithText(month.name).performClick()
        button("Keep").performClick()
        button("To the bin").performClick()
        rule.onNodeWithContentDescription("Back").performClick()
        button("To the bin").performClick()
        waitFor(5_000) { app.library.photos?.size == 23 }
        waitFor(5_000) { app.settings.tidying.single() == "${month.key} ${month.photos[0].id}" }
        rule.waitForIdle()
        rule.onNodeWithText(month.name).performClick()
        rule.onNodeWithText("2 of 2", substring = true).assertIsDisplayed()
    }

    @Test
    fun `long videos go on where they were stopped`() {
        waitForPhotos()
        val video = app.library.photos!!.first { it.isVideo }
        val hour = 3_600_000L
        val places = VideoPlaces(app)
        places.leave(video, 600_000, hour)
        assertEquals(600_000L, VideoPlaces(app).of(video))
        // Another video got its number
        assertEquals(0L, places.of(video.copy(size = 5)))
        places.leave(video, hour - 5_000, hour)
        assertEquals(0L, places.of(video))
        places.leave(video, 60_000, 75_000)
        assertEquals(0L, places.of(video))
        for (i in 1..250L) places.leave(video.copy(id = i), 600_000, hour, now = i)
        assertEquals(200, (1..250L).count { places.of(video.copy(id = it)) > 0 })
        assertEquals(0L, places.of(video.copy(id = 50)))
        assertEquals(600_000L, places.of(video.copy(id = 51)))
    }

    @Test
    fun `folders inside folders`() {
        waitForPhotos()
        media.add("Pine.jpg", "Pictures/", daysAgo(5))
        media.add("Ruka.jpg", "Pictures/Lapland/Ruka/", daysAgo(6))
        media.add("Levi.jpg", "Pictures/Lapland/Levi/", daysAgo(7))
        media.changed()
        waitForPhotos(24)
        val tree = treeOf(foldersOf(app.library.photos!!))
        // DCIM only holds Camera, so it is skipped
        assertEquals(listOf("Camera" to 16, "Pictures" to 8), tree.map { it.folder.name to it.folder.count })
        assertEquals(listOf("Lapland", "Screenshots"), tree[1].children.map { it.folder.name })
        // "Aa" and "BB" have the same number in Java, and still both can be shown
        val twins = listOf("Aa/x", "Aa/y", "BB/x", "BB/y").mapIndexed { i, path -> app.library.photos!![0].copy(path = "Pictures/$path/", folderId = i.toLong()) }
        assertEquals(2, treeOf(foldersOf(twins)).single().children.map { "${it.folder.id} ${it.folder.path}" }.distinct().size)
        assertEquals(listOf("Pictures"), openBranches(tree, listOf(tree[1].key, "gone")).map { it.folder.name })
        settings("Folders inside folders")
        button("Folders").performClick()
        rule.onNodeWithText("Screenshots").assertDoesNotExist()
        picture("tree")
        rule.onNodeWithText("Pictures").performClick()
        rule.onNodeWithText("In Pictures").assertIsDisplayed()
        picture("tree-inside")
        rule.onNodeWithText("Lapland").performClick()
        rule.onNodeWithText("Ruka").performClick()
        rule.onNodeWithContentDescription("Photo, Ruka.jpg").assertIsDisplayed()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Levi").assertIsDisplayed()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("In Pictures").performClick()
        rule.onNodeWithContentDescription("Photo, Pine.jpg").assertIsDisplayed()
        rule.onNodeWithContentDescription("Photo, Ruka.jpg").assertDoesNotExist()
        rule.onNodeWithContentDescription("Back").performClick()
        // A folder without photos of its own can be hidden with everything in it
        rule.onNodeWithText("Lapland").performClick()
        menu("Hide folder")
        rule.onNodeWithText("Lapland").assertDoesNotExist()
        rule.onNodeWithText("In Pictures").assertIsDisplayed()
        assertEquals(setOf("external_primary:Pictures/Lapland/"), app.settings.hidden)
    }

    @Test
    fun `hidden folders are locked without the app lock`() {
        waitForPhotos()
        val phone = shadowOf(app.getSystemService(KeyguardManager::class.java))
        rule.runOnUiThread { app.settings.hidden = setOf("external_primary:Pictures/Screenshots/") }
        phone.setIsDeviceSecure(true)
        settings("Lock hidden folders")
        assertTrue(app.settings.lockHidden)
        assertFalse(app.lock.isOn)
        // It asks, and nobody answers
        menu("Hidden folders")
        rule.onNodeWithText("Screenshots").assertDoesNotExist()
        assertFalse(app.lock.isPrivate)
        // Their names are not in the list of folders either
        longPress("Photo, IMG_5.jpg")
        menu("Copy to folder")
        rule.onNodeWithText("Camera").assertIsDisplayed()
        rule.onNodeWithText("Screenshots").assertDoesNotExist()
        button("Cancel").performClick()
        rule.onNodeWithContentDescription("Cancel").performClick()
        // Without a screen lock nobody can be asked
        phone.setIsDeviceSecure(false)
        menu("Hidden folders")
        rule.onNodeWithText("Screenshots").assertIsDisplayed()
        assertTrue(app.lock.isPrivate)
        phone.setIsDeviceSecure(true)
        fun away(millis: Long) = rule.runOnUiThread {
            app.lock.onActivityStopped(rule.activity)
            app.lock.comeBack(SystemClock.elapsedRealtime() + millis)
            app.lock.onActivityStarted(rule.activity)
        }
        away(30_000)
        rule.onNodeWithText("Screenshots").assertIsDisplayed()
        away(61_000)
        rule.onNodeWithText("Screenshots").assertDoesNotExist()
        picture("locked-hidden")
        button("Close hidden folders").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Photo, IMG_5.jpg").assertIsDisplayed()
        assertFalse(app.lock.isPrivate)
        // Where nothing hidden is open, nothing is locked
        away(61_000)
        rule.onNodeWithContentDescription("Photo, IMG_5.jpg").assertIsDisplayed()
    }
}
