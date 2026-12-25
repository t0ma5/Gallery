package gallery.app

import gallery.app.data.Clip
import gallery.app.data.MotionPhoto
import gallery.app.data.Sort
import gallery.app.data.canChangeFolder
import gallery.app.data.canHold
import gallery.app.data.coversWithFolderMoved
import gallery.app.data.isFree
import gallery.app.data.isHidden
import gallery.app.data.matches
import gallery.app.data.parentsFor
import gallery.app.data.renameDirectory
import gallery.app.data.searchText
import gallery.app.data.sizeName
import gallery.app.data.sorted
import gallery.app.data.withFolderMoved
import gallery.app.ui.fileName
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class DataTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun find(bytes: ByteArray): Clip? {
        val file: File = folder.newFile().apply { writeBytes(bytes) }
        return RandomAccessFile(file, "r").use { MotionPhoto.find(it.channel) }
    }

    private val video = byteArrayOf(0, 0, 0, 24) + "ftypmp42".toByteArray() + ByteArray(100) { 7 }

    @Test
    fun `motion photos of Google cameras`() {
        val old = """<rdf:Description GCamera:MicroVideo="1" GCamera:MicroVideoOffset="${video.size}"/>"""
        assertEquals(Clip(200L + old.length, video.size.toLong()), find(ByteArray(200) + old.toByteArray() + video))
        val new = """
            <rdf:Description GCamera:MotionPhoto="1"><Container:Directory><rdf:Seq>
              <rdf:li><Container:Item Item:Semantic="Primary" Item:Mime="image/jpeg" Item:Length="0"/></rdf:li>
              <rdf:li><Container:Item Item:Semantic="MotionPhoto" Item:Mime="video/mp4" Item:Length="2222" Item:Padding="8"/></rdf:li>
            </rdf:Seq></Container:Directory></rdf:Description>
        """
        assertEquals(2230L, MotionPhoto.bytesFromEnd(new))
        assertNull(MotionPhoto.bytesFromEnd("""<rdf:Description Item:Semantic="MotionPhoto" Item:Length="10"/>"""))
    }

    @Test
    fun `motion photos of Samsung phones`() {
        val name = "MotionPhoto_Data".toByteArray()
        val block = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putShort(0).putShort(0x0a30).putInt(name.size).array() + name + video
        val list = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).put("SEFH".toByteArray()).putInt(106).putInt(1)
            .putShort(0).putShort(0x0a30).putInt(block.size).putInt(block.size).array()
        val end = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(list.size).put("SEFT".toByteArray()).array()
        assertEquals(Clip(300L + 8 + name.size, video.size.toLong()), find(ByteArray(300) + block + list + end))
    }

    @Test
    fun `a photo without its video is no motion photo`() {
        assertNull(find("""GCamera:MotionPhoto="1" GCamera:MotionPhotoVideoOffset="50" """.toByteArray() + ByteArray(300)))
        assertNull(find(ByteArray(5)))
        assertNull(find(ByteArray(0)))
    }

    @Test
    fun `names are sorted by their numbers`() {
        val photos = listOf("IMG_10.jpg", "img_9.jpg", "IMG_009b.jpg", "A.jpg").mapIndexed { i, name -> testPhoto(i + 1L).copy(name = name, size = i.toLong()) }
        assertEquals(listOf("A.jpg", "img_9.jpg", "IMG_009b.jpg", "IMG_10.jpg"), sorted(photos, Sort.NAME).map { it.name })
        assertEquals("A.jpg", sorted(photos, Sort.SIZE).first().name)
        assertEquals("A.jpg", sorted(photos, Sort.OLDEST).first().name)
    }

    @Test
    fun `search looks at name, folder, date and tags`() {
        // 2 August 2024
        val text = searchText(testPhoto(1).copy(name = "IMG_1.jpg", folder = "Holiday", taken = 1_722_600_000_000), listOf("Beach"), ZoneOffset.UTC)
        for (words in listOf("img", "holi 2024", "AUGUST beach", "2024-08-02", "")) {
            assertTrue(words, matches(text, words))
        }
        assertFalse(matches(text, "holiday 2023"))
    }

    @Test
    fun `hidden folders hide what is inside them`() {
        val photo = testPhoto(1).copy(volume = "external_primary", path = "Pictures/Secret/More/")
        assertTrue(isHidden(photo, setOf("external_primary:Pictures/Secret/")))
        assertFalse(isHidden(photo, setOf("external_primary:Pictures/Sec/")))
        assertFalse(isHidden(photo, setOf("1234-5678:Pictures/Secret/")))
        assertFalse(isHidden(photo, emptySet()))
    }

    @Test
    fun `whole folders`() {
        assertTrue(canChangeFolder("Pictures/Trip/", false))
        assertFalse(canChangeFolder("Download/Trip/", false))
        assertTrue(canChangeFolder("Download/Trip/", true))
        for (path in listOf("/", "", "Pictures/", "dcim/", "Android/media/com.whatsapp/WhatsApp/")) assertFalse(path, canChangeFolder(path, true))
        val paths = listOf("DCIM/Camera/", "Pictures/2024/Lake/", "Android/media/com.whatsapp/", "Download/")
        assertEquals(listOf("DCIM/", "DCIM/Camera/", "Pictures/", "Pictures/2024/", "Pictures/2024/Lake/"), parentsFor(paths, false, seesAll = false))
        assertEquals(
            listOf("", "DCIM/", "DCIM/Camera/", "Documents/", "Download/", "Movies/", "Pictures/", "Pictures/2024/", "Pictures/2024/Lake/"),
            parentsFor(paths, false, seesAll = true),
        )
        val keys = setOf("a:Pictures/Trip/", "a:Pictures/Trip/Lake/", "a:Pictures/Trips/", "b:Pictures/Trip/")
        assertEquals(setOf("a:DCIM/T/", "a:DCIM/T/Lake/", "a:Pictures/Trips/", "b:Pictures/Trip/"), withFolderMoved(keys, "a:Pictures/Trip/", "a:DCIM/T/"))
        assertEquals(setOf("5 a:New/", "6 a:Else/"), coversWithFolderMoved(setOf("5 a:Old/", "6 a:Else/"), "a:Old/", "a:New/"))
    }

    @Test
    fun `a directory is renamed with everything in it`() {
        val root = folder.newFolder()
        File(root, "Pictures/Trip/Lake").mkdirs()
        File(root, "Pictures/Trip/Lake/a.txt").writeText("a")
        assertTrue(renameDirectory(File(root, "Pictures/Trip"), File(root, "Pictures/New/Trip 2")))
        assertEquals("a", File(root, "Pictures/New/Trip 2/Lake/a.txt").readText())
        assertTrue(renameDirectory(File(root, "Pictures/New"), File(root, "Pictures/NEW")))
        assertEquals(listOf("NEW"), File(root, "Pictures").list()!!.toList())
        // An empty one is no obstacle
        File(root, "Pictures/Empty").mkdirs()
        assertTrue(isFree(File(root, "Pictures/Empty")))
        assertFalse(isFree(File(root, "Pictures/NEW")))
        // Never into one that is there already
        File(root, "Pictures/Other/More").mkdirs()
        assertFalse(renameDirectory(File(root, "Pictures/NEW"), File(root, "Pictures/Other")))
        assertFalse(renameDirectory(File(root, "Pictures/None"), File(root, "Pictures/Some")))
    }

    @Test
    fun `names and places`() {
        assertEquals("ab c", fileName(" ../a/b: c? ".replace("..", ".")))
        assertEquals("", fileName("..."))
        assertTrue(canHold("DCIM/Camera/", false))
        assertTrue(canHold("Movies/", true))
        assertFalse(canHold("Movies/", false))
        assertFalse(canHold("Download/", true))
        assertTrue(canHold("Download/", false, seesAll = true))
        assertTrue(canHold("Android/media/com.whatsapp/WhatsApp/Media/", false, seesAll = true))
        assertFalse(canHold("Android/data/some.app/files/", false, seesAll = true))
        assertFalse(canHold("/", false, seesAll = true))
        assertEquals("1.2 MB", sizeName(1_234_567))
        assertEquals("1 kB", sizeName(12))
    }
}
