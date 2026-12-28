package gallery.app

import android.graphics.Bitmap
import android.graphics.Color
import android.provider.MediaStore.MediaColumns
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.exifinterface.media.ExifInterface
import gallery.app.data.Crop
import gallery.app.data.Edit
import gallery.app.data.OldDate
import gallery.app.data.OldDates
import gallery.app.data.Painter
import gallery.app.data.Photo
import gallery.app.data.Source
import gallery.app.data.keepDay
import gallery.app.data.numberedNames
import gallery.app.data.onThisDay
import gallery.app.data.render
import gallery.app.data.sharpen
import gallery.app.data.videoDate
import gallery.app.data.writtenDate
import java.io.File
import java.io.RandomAccessFile
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Undo for dates, many names at once, on this day, sharpening and dark edges
class ManyTest : ScreenTest() {
    private fun photo(name: String) = app.library.photos!!.first { it.name == name }

    private fun exif(photo: Photo) = ExifInterface(media.file(photo.id))

    private fun written(millis: Long) = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss"))

    private fun shows(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    // As Android reads the files again
    private fun readAgain(photo: Photo, taken: Long) {
        media.rows.first { it[MediaColumns._ID] == photo.id }[MediaColumns.DATE_TAKEN] = taken
        media.changed()
        waitFor(5_000) { app.library.photos!!.first { it.id == photo.id }.taken == taken }
    }

    @Test
    fun `a changed date can be taken back at once and later`() {
        waitForPhotos()
        val with = photo("IMG_5.jpg")
        val without = photo("IMG_4.jpg")
        exif(with).apply {
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2019:03:04 05:06:07")
            setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, "+05:30")
            setAttribute(ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, "123")
            saveAttributes()
        }
        fun original(photo: Photo) = exif(photo).getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
        val first = LocalDateTime.of(2024, 6, 15, 14, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        longPress("Photo, IMG_5.jpg")
        rule.onNodeWithContentDescription("Photo, IMG_4.jpg").performClick()
        menu("Change date")
        rule.onNodeWithText("Back to the date before").assertDoesNotExist()
        rule.onNodeWithText("The same date for all").performClick()
        rule.waitForIdle()
        button("Change").performClick()
        waitFor(10_000) { shows("Date of 2 changed") }
        assertFalse(original(with) == "2019:03:04 05:06:07")
        rule.onNodeWithText("Undo").performClick()
        waitFor(10_000) { shows("The old dates of 2 are back") }
        assertEquals("2019:03:04 05:06:07", original(with))
        assertEquals("+05:30", exif(with).getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL))
        assertEquals("123", exif(with).getAttribute(ExifInterface.TAG_SUBSEC_TIME_ORIGINAL))
        // It had none, so it gets the one it was shown at
        assertEquals(written(without.taken), original(without))

        // Later, from the box. Twice changed, twice back.
        rule.onNodeWithContentDescription("Cancel").performClick()
        // Not from the background, where the test tool refuses it
        val (changes, oldDates) = app.changes to app.oldDates
        val batches = listOf(first, first + 86_400_000)
        for (millis in batches) {
            var isDone: Int? = null
            inApp { isDone = changes.edit(listOf(with)) { changes.setDate(it, millis, oldDates.begin()) } }
            waitFor(10_000) { isDone == 1 }
        }
        assertEquals(written(batches[1]), original(with))
        readAgain(with, batches[1])
        rule.onNodeWithContentDescription("Search").performClick()
        rule.onNodeWithContentDescription("Search").performTextInput("IMG_5")
        rule.waitForIdle()
        longPress("Photo, IMG_5.jpg")
        menu("Change date")
        waitFor(5_000) { shows("Back to the date before") }
        picture("date-before")
        rule.onNodeWithText("Back to the date before").performClick()
        waitFor(10_000) { original(with) == written(first) }
        readAgain(with, first)
        menu("Change date")
        waitFor(5_000) { shows("Back to the date before") }
        rule.onNodeWithText("Back to the date before").performClick()
        waitFor(10_000) { original(with) == "2019:03:04 05:06:07" }
    }

    @Test
    fun `a date without a time zone keeps the day Android showed`() {
        waitForPhotos()
        val taken = LocalDateTime.of(2015, 7, 1, 10, 0)
        val photo = photo("IMG_5.jpg").copy(taken = taken.toInstant(ZoneOffset.ofHours(9)).toEpochMilli())
        exif(photo).apply {
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2015:07:01 10:00:00")
            saveAttributes()
        }
        fun back(photo: Photo): ExifInterface {
            val change = app.oldDates.begin()
            assertTrue(app.changes.setDate(photo, 1_600_000_000_000, change))
            assertTrue(app.changes.restoreDate(photo, app.oldDates.find(setOf(photo.id), change).getValue(photo.id).single()))
            return exif(photo)
        }
        val first = back(photo)
        assertEquals("2015:07:01 10:00:00 +09:00", "${first.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)} ${first.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL)}")
        // Android had shown the time of the file: then the zone of the phone
        exif(photo).apply {
            setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, null)
            saveAttributes()
        }
        val zone = ZoneId.systemDefault().rules.getOffset(taken).id.let { if (it == "Z") "+00:00" else it }
        assertEquals(zone, back(photo.copy(taken = 1_700_000_000_000)).getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL))
    }

    @Test
    fun `only what is missing of a date is added`() {
        waitForPhotos()
        val taken = LocalDateTime.of(2015, 7, 1, 10, 0).toInstant(ZoneOffset.ofHours(9)).toEpochMilli()
        fun kept(date: String?, offset: String?): Pair<Boolean, String> {
            val exif = exif(photo("IMG_5.jpg"))
            exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, date)
            exif.setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, offset)
            return exif.keepDay(taken) to exif.writtenDate()
        }
        assertEquals(false to "2019:03:04 05:06:07 +05:30", kept("2019:03:04 05:06:07", "+05:30"))
        assertEquals(true to "2015:07:01 10:00:00 +09:00", kept("2015:07:01 10:00:00", null))
        // Some cameras write one that means nothing
        for (none in listOf(null, "0000:00:00 00:00:00", "    :  :     :  :  ")) {
            val (isAdded, date) = kept(none, null)
            assertTrue(isAdded)
            assertTrue(date, date.startsWith(written(taken)))
        }
    }

    @Test
    fun `the first date is found again when one was given twice`() {
        waitForPhotos()
        val photo = photo("IMG_5.jpg")
        val (changes, oldDates) = app.changes to app.oldDates
        val (one, two) = 1_600_000_000_000 to 1_650_000_000_000
        for (millis in listOf(one, two, one)) assertTrue(changes.setDate(photo, millis, oldDates.begin()))
        for (millis in listOf(two, one, photo.taken)) {
            val actions = oldDates.find(setOf(photo.id)).getValue(photo.id)
            val used = actions.first { changes.restoreDate(photo, it) }
            oldDates.forget(listOf(used))
            assertEquals(written(millis), exif(photo).getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
        }
        assertTrue(oldDates.find(setOf(photo.id)).isEmpty())
    }

    @Test
    fun `tags are found under the name Android really gave`() {
        waitForPhotos()
        val photo = photo("IMG_3.jpg")
        // A file this app doesn't know of has the name
        media.add("Trip 001.jpg", "DCIM/Camera/", daysAgo(1))
        rule.runOnUiThread { app.tags.add(listOf(photo), listOf("Lake")) }
        assertTrue(app.changes.renameOne(photo, "Trip 001.jpg"))
        assertEquals("Trip 001 (1).jpg", column("Trip 001 (1).jpg", MediaColumns.DISPLAY_NAME))
        // Undone before the list was read again: the app still thinks of the name it asked for
        assertTrue(app.changes.renameOne(photo.copy(name = "Trip 001.jpg"), "IMG_3.jpg"))
        assertEquals(setOf("Lake"), app.tags.of(photo))
    }

    @Test
    fun `the date of a video comes back too, but not over another one`() {
        waitForPhotos()
        val video = app.library.photos!!.first { it.isVideo }
        val file = media.file(video.id).apply { writeBytes(Videos.make()) }
        fun date() = RandomAccessFile(file, "r").use { videoDate(it.channel) }
        // In the test video it is long before 1970, which counts as none
        assertNull(date())
        val new = LocalDateTime.of(2024, 6, 15, 14, 30).toInstant(ZoneOffset.UTC).toEpochMilli()
        val change = app.oldDates.begin()
        assertTrue(app.changes.setDate(video, new, change))
        assertEquals(new, date())
        val old = app.oldDates.find(setOf(video.id)).getValue(video.id).single()
        assertEquals(video.taken, old.before)
        assertTrue(app.changes.restoreDate(video, old))
        assertEquals(video.taken / 1000, date()!! / 1000)
        assertFalse(app.changes.restoreDate(video, old))
        assertEquals(video.taken / 1000, date()!! / 1000)
    }

    @Test
    fun `old dates are kept for the last changes, also when a line is broken`() {
        val dates = OldDates(app)
        val files = (1..25).map { i -> dates.begin().also { dates.add(it, OldDate(i.toLong(), i * 1000L, "$i", 5, listOf("a", null))) } }
        assertEquals(25, files.distinct().size)
        val left = dates.find((1L..25L).toSet())
        assertEquals((6L..25L).toSet(), left.keys)
        assertEquals(listOf("a", null), left.getValue(25).single().tags)
        files.last().appendText("[7,")
        assertEquals(setOf(25L), dates.find((1L..25L).toSet(), only = files.last()).keys)
        assertTrue(File(app.noBackupFilesDir, "olddates").list()!!.size <= 20)
    }

    @Test
    fun `many get a name and a number`() {
        waitForPhotos()
        rule.runOnUiThread { app.tags.add(listOf(photo("IMG_3.jpg")), listOf("Lake")) }
        longPress("Photo, IMG_5.jpg")
        rule.onNodeWithContentDescription("Photo, IMG_3.jpg").performClick()
        rule.onNodeWithContentDescription("Photo, IMG_4.jpg").performClick()
        menu("Rename")
        rule.onNodeWithContentDescription("Name").performTextInput("Lapland")
        rule.onNodeWithText("Lapland 001.jpg to Lapland 003.jpg").assertIsDisplayed()
        picture("rename-many")
        button("Rename").performClick()
        waitFor(10_000) { shows("3 renamed") }
        // The oldest is the first
        val names = listOf(4L, 5L, 6L).map { id -> media.rows.first { it[MediaColumns._ID] == id }[MediaColumns.DISPLAY_NAME] }
        assertEquals(listOf("Lapland 001.jpg", "Lapland 002.jpg", "Lapland 003.jpg"), names)
        waitFor(5_000) { app.library.photos!!.any { it.name == "Lapland 001.jpg" } }
        assertEquals(setOf("Lake"), app.tags.of(photo("Lapland 001.jpg")))
        rule.onNodeWithText("Undo").performClick()
        waitFor(10_000) { media.rows.count { it[MediaColumns.DISPLAY_NAME] in listOf("IMG_3.jpg", "IMG_4.jpg", "IMG_5.jpg") } == 3 }
        waitFor(5_000) { app.library.photos!!.any { it.name == "IMG_3.jpg" } }
        assertEquals(setOf("Lake"), app.tags.of(photo("IMG_3.jpg")))
    }

    @Test
    fun `numbers go on where names are taken`() {
        waitForPhotos()
        val all = app.library.photos!!
        fun named(photo: Photo, name: String) = photo.copy(name = name)
        val three = listOf("IMG_1.jpg", "IMG_2.jpg", "IMG_3.jpg").map(::photo)
        assertEquals(listOf("Trip 001.jpg", "Trip 002.jpg", "Trip 003.jpg"), numberedNames(three.reversed(), "Trip", all).values.toList())
        // Another one has the second name, written in other letters
        val other = named(photo("IMG_4.jpg"), "trip 002.JPG")
        val more = named(photo("IMG_5.jpg"), "Trip 7.jpg")
        assertEquals(listOf("Trip 008.jpg", "Trip 009.jpg", "Trip 010.jpg"), numberedNames(three, "Trip", all + other + more).values.toList())
        // In another folder it is not in the way
        assertEquals("Trip 001.jpg", numberedNames(three, "Trip", all + other.copy(path = "Pictures/")).values.first())
        // The same again changes nothing
        val done = three.mapIndexed { i, photo -> named(photo, "Trip 00${i + 1}.jpg") }
        assertEquals(done.map { it.name }, numberedNames(done, "Trip", done).values.toList())
        val many = (0 until 1200).map { all[0].copy(id = 1000L + it, name = "a$it.png", taken = it * 1000L) }
        assertEquals("Trip 0001.png", numberedNames(many, "Trip", many).values.first())
    }

    @Test
    fun `on this day in earlier years`() {
        val today = LocalDate.now()
        fun at(date: LocalDate) = date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        media.add("Year.jpg", "DCIM/Camera/", at(today.minusYears(1)))
        media.add("Beside.jpg", "DCIM/Camera/", at(today.minusYears(1).minusDays(2)))
        media.changed()
        waitForPhotos(23)
        menu("On this day")
        rule.onNodeWithContentDescription("Photo, Year.jpg").assertIsDisplayed()
        rule.onNodeWithContentDescription("Photo, Beside.jpg").assertDoesNotExist()
        rule.onNodeWithContentDescription("Photo, IMG_5.jpg").assertDoesNotExist()
        picture("this-day")
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithContentDescription("Photo, IMG_5.jpg").assertIsDisplayed()

        val leap = photo("Year.jpg").copy(taken = at(LocalDate.of(2024, 2, 29)))
        assertEquals(1, onThisDay(listOf(leap), LocalDate.of(2026, 2, 28)).size)
        assertEquals(1, onThisDay(listOf(leap), LocalDate.of(2028, 2, 29)).size)
        for (day in listOf(LocalDate.of(2028, 2, 28), LocalDate.of(2026, 3, 1), LocalDate.of(2024, 2, 29))) assertTrue("$day", onThisDay(listOf(leap), day).isEmpty())
    }

    private fun gray(width: Int, height: Int, shade: (Int) -> Int): Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
        val row = IntArray(width) { shade(it).let { light -> Color.rgb(light, light, light) } }
        for (y in 0 until height) setPixels(row, 0, width, 0, y, width, 1)
    }

    @Test
    fun `sharpening makes edges clearer and leaves the rest`() {
        for ((width, height) in listOf(60 to 40, 4200 to 12, 3 to 2)) {
            val half = width / 2
            val image = sharpen(gray(width, height) { if (it < half) 100 else 150 }, 1f)
            for (y in listOf(0, height / 2, height - 1)) {
                assertTrue("$width", Color.red(image.getPixel(half - 1, y)) < 90)
                assertTrue("$width", Color.red(image.getPixel(half, y)) > 160)
                if (width > 20) {
                    assertEquals(100, Color.red(image.getPixel(0, y)))
                    assertEquals(150, Color.red(image.getPixel(width - 1, y)))
                }
            }
        }
        assertEquals(100, Color.red(sharpen(gray(20, 20) { if (it < 10) 100 else 150 }, 0f).getPixel(9, 5)))
        // No colored lines
        val pixel = sharpen(gray(20, 20) { if (it < 10) 100 else 150 }, 0.5f).getPixel(9, 5)
        assertEquals(Color.red(pixel), Color.blue(pixel))
    }

    @Test
    fun `the corners of what is left get dark`() {
        val white = { Source(gray(400, 200) { 255 }, 400, 200, false) }
        fun corner(edit: Edit) = render(white(), edit, Painter(null)).let { Color.red(it.getPixel(2, 2)) to Color.red(it.getPixel(it.width / 2, it.height / 2)) }
        for (edit in listOf(Edit(edges = 1f), Edit(edges = 1f, crop = Crop(0.5f, 0.5f, 1f, 1f)), Edit(edges = 1f, turns = 1))) {
            val (dark, middle) = corner(edit)
            assertTrue("$dark", dark < 60)
            assertEquals(255, middle)
        }
        assertTrue(corner(Edit(edges = 0.3f)).first in 150..220)
        assertFalse(Edit(edges = 0.1f).isOnlyTurned)
        assertFalse(Edit(sharpness = 0.1f).isOnlyTurned)
        // Nothing is drawn where there is no photo
        val hole = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888)
        assertEquals(0, Color.alpha(render(Source(hole, 40, 40, false), Edit(edges = 1f), Painter(null)).getPixel(1, 1)))
    }

    @Test
    fun `sharpen and dark edges in the editor`() {
        waitForPhotos()
        rule.onNodeWithContentDescription("Photo, IMG_5.jpg").performClick()
        rule.onNodeWithContentDescription("Edit").performClick()
        waitFor(5_000) { shows("1200 × 900") }
        rule.onNodeWithContentDescription("Colors").performClick()
        for (name in listOf("Sharpen", "Dark edges")) rule.onNodeWithContentDescription(name).performScrollTo().performTouchInput { click(centerRight - Offset(12f, 0f)) }
        picture("editor-edges")
        rule.onNodeWithContentDescription("Save").performClick()
        rule.onNodeWithText("Save a copy").performClick()
        waitFor(20_000) { app.library.photos?.size == 22 }
        val copy = android.graphics.BitmapFactory.decodeFile(media.file(media.rows.last()[MediaColumns._ID] as Long).path)
        val before = android.graphics.BitmapFactory.decodeFile(media.file(6).path)
        assertTrue(Color.red(copy.getPixel(4, 4)) < Color.red(before.getPixel(4, 4)) / 2)
    }
}
