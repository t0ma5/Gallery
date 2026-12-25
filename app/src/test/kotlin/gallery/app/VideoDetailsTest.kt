package gallery.app

import gallery.app.data.cleanVideo
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val PLACE = "+60.1699+024.9384/"

// Small videos made box by box
object Videos {
    fun box(type: String, vararg parts: ByteArray): ByteArray {
        val body = join(*parts)
        return join(ints(body.size + 8), type.toByteArray(Charsets.ISO_8859_1), body)
    }

    fun join(vararg parts: ByteArray) = ByteArrayOutputStream().apply { parts.forEach { write(it) } }.toByteArray()

    fun ints(vararg numbers: Int): ByteArray = ByteBuffer.allocate(numbers.size * 4).apply { numbers.forEach { putInt(it) } }.array()

    private fun letters(text: String) = text.toByteArray(Charsets.ISO_8859_1)

    // Two samples in the first chunk, one in the second
    private fun track(handler: String, format: String, chunks: IntArray, length: Int, vararg more: ByteArray) = box(
        "trak",
        box("tkhd", ints(0, 1234567, 1234567, 1)),
        box(
            "mdia",
            box("mdhd", ints(0, 1234567, 1234567, 1000, 3000)),
            box("hdlr", ints(0, 0), letters(handler), ints(0, 0, 0), letters("Secret name")),
            box(
                "minf",
                box(
                    "stbl",
                    box("stsd", ints(0, 1), box(format, ByteArray(42), letters("Secret encoder".padEnd(32)), ByteArray(4))),
                    box("stsz", ints(0, 0, 3, length, length, length)),
                    box("stsc", ints(0, 2, 1, 2, 1, 2, 1, 1)),
                    box("stco", ints(0, 2), ints(*chunks)),
                ),
            ),
        ),
        *more,
    )

    const val PICTURE = "picture!"

    fun make(measured: String = "GPS 60.1", handler: String = "meta", format: String = "gpmd"): ByteArray {
        val start = box("ftyp", letters("mp42"), ints(0))
        val media = box("mdat", letters(PICTURE + PICTURE + measured + measured + PICTURE + measured))
        val at = start.size + 8
        val names = listOf("com.apple.quicktime.make", "com.apple.quicktime.location.ISO6709")
        val spherical = ByteBuffer.allocate(16).putLong(-0x337d9c07aab56dL).putLong(-0x77eba785fdade023L).array()
        val movie = box(
            "moov",
            box("mvhd", ints(0, 1234567, 1234567, 1000, 3000)),
            track("vide", "avc1", intArrayOf(at, at + 32), 8, box("uuid", spherical, letters("round"))),
            track(handler, format, intArrayOf(at + 16, at + 40), 8),
            box("udta", box("\u00a9xyz", byteArrayOf(0, 18, 0x15, 0xc7.toByte()), letters(PLACE)), box("\u00a9mod", letters("Secret camera")), box("gps0", letters("numbers")), ints(0)),
            box(
                "meta",
                box("hdlr", ints(0, 0), letters("mdta"), ints(0, 0, 0)),
                box("keys", ints(0, names.size), *names.map { join(ints(it.length + 8), letters("mdta"), letters(it)) }.toTypedArray()),
                box("ilst", box("\u0000\u0000\u0000\u0001", box("data", ints(1, 0), letters("Secret maker"))), box("\u0000\u0000\u0000\u0002", box("data", ints(1, 0), letters(PLACE)))),
            ),
        )
        val xmp = box("uuid", ByteArray(16) { 7 }, letters("<x exif:GPSLatitude=\"60,10N\" b=\"kept\"/>"))
        return join(start, media, movie, xmp, box("free", letters("old $PLACE")))
    }
}

class VideoDetailsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun clean(bytes: ByteArray, everything: Boolean): ByteArray {
        val file = folder.newFile().apply { writeBytes(bytes) }
        cleanVideo(file, everything)
        return file.readBytes()
    }

    private fun text(bytes: ByteArray) = String(bytes, Charsets.ISO_8859_1)

    @Test
    fun `only the place goes`() {
        val old = Videos.make()
        val new = clean(old, everything = false)
        assertEquals(old.size, new.size)
        val text = text(new)
        for (gone in listOf("60.1", "024.9", "60,10", "\u00a9xyz", "gpmd", "numbers")) assertFalse(gone, gone in text)
        for (kept in listOf("Secret camera", "Secret maker", "Secret name", "Secret encoder", "b=\"kept\"", "avc1", "round", "ISO6709")) assertTrue(kept, kept in text)
        // Picture and sound are where they were
        val at = text(old).indexOf(Videos.PICTURE)
        assertEquals(Videos.PICTURE + Videos.PICTURE + "\u0000".repeat(16) + Videos.PICTURE + "\u0000".repeat(8), text.substring(at, at + 48))
        // Nothing more to do
        assertArrayEquals(new, clean(new, everything = false))
    }

    @Test
    fun `everything goes but picture and sound`() {
        val old = Videos.make()
        val new = clean(old, everything = true)
        assertEquals(old.size, new.size)
        val text = text(new)
        for (gone in listOf("60.1", "Secret", "exif", "udta", "gpmd", "\u0000\u0012\u00d6\u0087")) assertFalse(gone, gone in text)
        for (kept in listOf("ftyp", "avc1", "round", Videos.PICTURE)) assertTrue(kept, kept in text)
    }

    @Test
    fun `subtitles go only when they tell the place`() {
        assertTrue("Good day" in text(clean(Videos.make("Good day", "sbtl", "tx3g"), everything = true)))
        assertFalse("GPS(60.1" in text(clean(Videos.make("GPS(60.1", "sbtl", "tx3g"), everything = false)))
    }

    @Test
    fun `what a phone noted goes with the place only when it tells one`() {
        assertTrue("Focus 12" in text(clean(Videos.make("Focus 12", "meta", "mebx"), everything = false)))
        assertFalse("+60.1+24" in text(clean(Videos.make("+60.1+24", "meta", "gpmd"), everything = false)))
        assertFalse("Focus 12" in text(clean(Videos.make("Focus 12", "meta", "mebx"), everything = true)))
        // The time of day
        assertTrue("12:30:01" in text(clean(Videos.make("12:30:01", "tmcd", "tmcd"), everything = false)))
        assertFalse("12:30:01" in text(clean(Videos.make("12:30:01", "tmcd", "tmcd"), everything = true)))
    }

    @Test
    fun `places that may not be seen go unseen`() {
        val file = folder.newFile().apply { writeBytes(Videos.join(Videos.make(), Videos.box("uuid", ByteArray(40)))) }
        RandomAccessFile(file, "rw").use { cleanVideo(it.channel, it.channel, everything = false, isBlind = true) }
        // The 360° mark and the readable one are left
        assertEquals(2, text(file.readBytes()).split("uuid").size - 1)
    }

    @Test
    fun `a video inside a photo`() {
        val video = Videos.make()
        val file = folder.newFile().apply { writeBytes(Videos.join(ByteArray(500) { 5 }, video, ByteArray(30) { 6 })) }
        RandomAccessFile(file, "rw").use { cleanVideo(it.channel, it.channel, false, 500, 500L + video.size) }
        val new = file.readBytes()
        assertArrayEquals(clean(video, everything = false), new.copyOfRange(500, 500 + video.size))
        assertArrayEquals(ByteArray(500) { 5 }, new.copyOfRange(0, 500))
        assertArrayEquals(ByteArray(30) { 6 }, new.copyOfRange(500 + video.size, new.size))
    }

    @Test
    fun `what is not understood stays as it is`() {
        val whole = Videos.make()
        val strange = listOf(
            whole.copyOf(whole.size - 40),
            "no video at all, only some text".toByteArray(),
            // What was measured is said to be where the list is
            Videos.make().also { bytes ->
                val at = text(bytes).lastIndexOf("stco") + 12
                ByteBuffer.wrap(bytes).putInt(at, 120)
            },
            // The same for the picture
            Videos.make().also { bytes -> ByteBuffer.wrap(bytes).putInt(text(bytes).indexOf("stco") + 12, 120) },
        )
        for (bytes in strange) {
            val file: File = folder.newFile().apply { writeBytes(bytes) }
            assertThrows(IOException::class.java) { cleanVideo(file, everything = true) }
            assertArrayEquals(bytes, file.readBytes())
        }
    }
}
