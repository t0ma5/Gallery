package gallery.app

import android.net.Uri
import gallery.app.data.Cell
import gallery.app.data.Photo
import gallery.app.data.cellsOf
import gallery.app.data.clockTime
import gallery.app.data.dayName
import gallery.app.data.coversOf
import gallery.app.data.folderKey
import gallery.app.data.foldersOf
import gallery.app.data.withCover
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

fun testPhoto(id: Long, taken: LocalDateTime = LocalDateTime.of(2026, 12, 24, 12, 0), folder: String = "Camera", name: String = "IMG_$id.jpg", mime: String = "image/jpeg") = Photo(
    id, Uri.parse("content://media/external/images/media/$id"), name, folder.hashCode().toLong(), folder, "DCIM/$folder/", "external_primary", mime,
    taken.toInstant(ZoneOffset.UTC).toEpochMilli(), taken.toEpochSecond(ZoneOffset.UTC), 1000, 100, 100, 0, false,
)

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class PhotoTest {
    private val noon = LocalDateTime.of(2026, 12, 24, 12, 0)

    @Test
    fun `days stand above their photos`() {
        val photos = listOf(testPhoto(1, noon), testPhoto(2, noon.minusHours(2)), testPhoto(3, noon.minusDays(1)))
        val cells = cellsOf(photos, true, ZoneOffset.UTC)
        assertEquals(listOf("2026-12-24", 1L, 2L, "2026-12-23", 3L), cells.map { it.key })
        assertEquals(2, (cells.last() as Cell.Tile).place)
        assertEquals(3, cellsOf(photos, false, ZoneOffset.UTC).size)
    }

    @Test
    fun `20,000 photos are sorted into days quickly`() {
        val photos = List(20_000) { testPhoto(it + 1L, noon.minusHours(it.toLong())) }
        val start = System.nanoTime()
        val cells = cellsOf(photos, true, ZoneOffset.UTC)
        val millis = (System.nanoTime() - start) / 1_000_000
        assertEquals(cells.size, cells.map { it.key }.toSet().size)
        assertTrue("$millis ms", millis < 1000)
    }

    @Test
    fun `folders, newest first`() {
        val folders = foldersOf(listOf(testPhoto(1, noon), testPhoto(2, noon.minusDays(1)), testPhoto(3, noon.plusDays(1), "Trip")))
        assertEquals(listOf("Trip" to 1, "Camera" to 2), folders.map { it.name to it.count })
        assertEquals(1L, folders.last().cover.id)
        val camera = folders.last()
        assertEquals(testPhoto(1).size * 2, camera.size)
        val key = folderKey(camera.volume, camera.path)
        val two = listOf(testPhoto(1, noon), testPhoto(2, noon.minusDays(1)))
        val saved = withCover(withCover(emptySet(), key, 1), key, 2)
        assertEquals(2L to true, foldersOf(two, covers = coversOf(saved)).single().let { it.cover.id to it.hasOwnCover })
        // The chosen one is gone
        assertEquals(1L to false, foldersOf(two.take(1), covers = coversOf(saved)).single().let { it.cover.id to it.hasOwnCover })
        assertTrue(withCover(saved, key, null).isEmpty())
        val pinned = foldersOf(listOf(testPhoto(1, noon), testPhoto(3, noon.plusDays(1), "Trip")), setOf(folderKey(camera.volume, camera.path)))
        assertEquals(listOf("Camera" to true, "Trip" to false), pinned.map { it.name to it.isPinned })
    }

    @Test
    fun `names of days and times`() {
        val today = LocalDate.of(2026, 12, 24)
        assertEquals("Today", dayName(today, today, "Today", "Yesterday"))
        assertEquals("Yesterday", dayName(today.minusDays(1), today, "Today", "Yesterday"))
        assertEquals("Tuesday, 1 December", dayName(LocalDate.of(2026, 12, 1), today, "Today", "Yesterday"))
        assertEquals("1 December 2025", dayName(LocalDate.of(2025, 12, 1), today, "Today", "Yesterday"))
        assertEquals("1:15", clockTime(75_400))
        assertEquals("1:00:05", clockTime(3_605_000))
    }
}
