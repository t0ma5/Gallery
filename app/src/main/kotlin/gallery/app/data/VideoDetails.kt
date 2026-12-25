// Takes the place, or everything besides picture and sound, out of MP4, MOV and 3GP videos.
// These files are made of boxes: length, type of four letters, content. Nothing in the file moves: a box that has to go gets
// the type "free", which every player skips, and zeros inside. So picture and sound stay as they are, whatever the length.
package gallery.app.data

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

private val VideoMimes = setOf("video/mp4", "video/quicktime", "video/3gpp", "video/3gpp2", "video/x-m4v")

fun Photo.canCleanVideo() = isVideo && mime in VideoMimes

private fun typeOf(name: String) = name.fold(0) { all, letter -> (all shl 8) or letter.code }

private fun typesOf(vararg names: String) = names.mapTo(HashSet(), ::typeOf)

private val Free = typeOf("free")
private val Unused = typesOf("free", "skip")
private val Movie = typeOf("moov")
private val Media = typeOf("mdat")
private val Fragment = typeOf("moof")
private val Track = typeOf("trak")
private val UserData = typeOf("udta")
private val Meta = typeOf("meta")
private val Uuid = typeOf("uuid")
private val Handler = typeOf("hdlr")
private val Text = typesOf("text", "sbtl", "subt", "clcp")

// The first box of files this understands
private val Beginnings = typesOf("ftyp", "moov", "mdat", "wide", "free", "skip", "pnot")

// Where a video has its place, besides the lists of names and values
private val Places = typesOf("\u00a9xyz", "loci")

// What players need, by where it is
private val NeededInFile = typesOf("ftyp", "styp", "moof", "mfra", "mdat", "sidx", "ssix", "wide", "pssh")
private val NeededInMovie = typesOf("mvex", "iods", "pssh", "clip", "ctab", "prfl", "rmra")
private val NeededInTrack = typesOf("edts", "tref", "trgr", "load", "tapt", "clip", "matt", "txas")

// Tracks that can be seen or heard. All others hold what the phone or the camera measured, often the way it took.
private val Tracks = typesOf("vide", "soun", "auxv", "pict", "tmcd", "hint", "sdsm", "odsm", "text", "sbtl", "subt", "clcp")
private val MeasuredFormats = typesOf("gpmd", "camm", "mebx", "rtmd", "djmd", "dbgi", "mett", "metx")

// This one tells players that the video is a 360° one
private const val SPHERICAL = "ffcc8263f8554a938814587a02521fdd"

private val TellsPlace = Regex("""latitude|exif:GPS|[+-]\d{2,6}\.\d+[+-]\d{3,7}\.\d+""", RegexOption.IGNORE_CASE)
private val TellsPlaceInText = Regex("""GPS\s*[(:]|latitude\s*[:=]|[+-]\d{2,6}\.\d+[+-]\d{3,7}\.\d+""", RegexOption.IGNORE_CASE)
private val NameOfPlace = Regex("location|latitude|longitude|gps", RegexOption.IGNORE_CASE)

private const val MOST_TABLE = 64L * 1024 * 1024
private const val MOST_TEXT = 64 * 1024

fun cleanVideo(file: File, everything: Boolean) = RandomAccessFile(file, "rw").use { cleanVideo(it.channel, it.channel, everything) }

// input and output: the same file. start, end: where the video is in it, for motion photos.
// Throws before anything is written when the video is not understood. Done again it finishes what was interrupted.
fun cleanVideo(input: FileChannel, output: FileChannel, everything: Boolean, start: Long = 0, end: Long = input.size()) {
    val patches = VideoDetails(input, everything, start, end).find()
    val zeros = ByteArray(64 * 1024)
    for (patch in patches) {
        var at = patch.at
        while (at < patch.end) {
            val part = if (patch.bytes != null) {
                ByteBuffer.wrap(patch.bytes, (at - patch.at).toInt(), (patch.end - at).toInt())
            } else {
                ByteBuffer.wrap(zeros, 0, minOf(zeros.size.toLong(), patch.end - at).toInt())
            }
            at += output.write(part, at)
        }
    }
}

// What to write over a part of the file; without bytes it is zeros
private class Patch(val at: Long, val end: Long, val bytes: ByteArray? = null)

// body: where the content begins
private class Box(val type: Int, val at: Long, val body: Long, val end: Long)

private class VideoDetails(private val input: FileChannel, private val everything: Boolean, private val start: Long, private val end: Long) {
    private val patches = ArrayList<Patch>()
    private var media = emptyList<Box>()
    private var isInFragments = false

    fun find(): List<Patch> {
        val top = boxes(start, end, isTop = true)
        if (top.firstOrNull()?.type !in Beginnings || top.none { it.type == Movie }) {
            throw IOException("Not a video this understands")
        }
        media = top.filter { it.type == Media }
        isInFragments = top.any { it.type == Fragment }
        for (box in top) {
            when (box.type) {
                Movie -> movie(box)
                in NeededInFile -> Unit
                else -> other(box)
            }
        }
        return patches
    }

    private fun movie(movie: Box) {
        for (box in boxes(movie.body, movie.end)) {
            when (box.type) {
                typeOf("cmov") -> throw IOException("The list of this video is packed")
                typeOf("mvhd") -> times(box)
                Track -> track(box)
                in NeededInMovie -> Unit
                else -> other(box)
            }
        }
    }

    private fun track(track: Box) {
        val boxes = boxes(track.body, track.end)
        val inMedia = boxes.one("mdia").let { boxes(it.body, it.end) }
        val handler = inMedia.one("hdlr").let { read(it.body, 12, it.end).getInt(8) }
        val table = inMedia.one("minf").let { boxes(it.body, it.end) }.one("stbl").let { boxes(it.body, it.end) }
        val format = table.one("stsd").let { if (it.end - it.body < 16) 0 else read(it.body, 16, it.end).getInt(12) }
        val isMeasured = handler !in Tracks || format in MeasuredFormats
        if (isMeasured || handler in Text && !isInFragments && tellsPlace(samples(table))) {
            if (isInFragments) throw IOException("What was measured is all over this video")
            samples(table).forEach { patches += Patch(it.first, it.last + 1) }
            remove(track)
            return
        }
        for (box in boxes) {
            when (box.type) {
                typeOf("tkhd") -> times(box)
                typeOf("mdia") -> Unit
                in NeededInTrack -> Unit
                else -> other(box)
            }
        }
        for (box in inMedia) {
            when (box.type) {
                typeOf("mdhd") -> times(box)
                UserData, Meta, Uuid, in Unused -> other(box)
            }
        }
    }

    // Everything that no player needs
    private fun other(box: Box) {
        when {
            box.type in Unused -> zero(box.body, box.end)
            box.type == Uuid && isSpherical(box) -> Unit
            everything || box.type in Places -> remove(box)
            box.type == UserData -> boxes(box.body, box.end).forEach(::other)
            box.type == Meta -> meta(box)
            else -> leaf(box)
        }
    }

    // Names in one box and values in another, as iPhones and newer Androids do it
    private fun meta(meta: Box) {
        if (meta.end - meta.body < 8) return
        // In MP4 there are four more bytes than in MOV
        val from = if (read(meta.body, 8, meta.end).getInt(4) == Handler) meta.body else meta.body + 4
        val boxes = boxes(from, meta.end)
        val names = boxes.find { it.type == typeOf("keys") }?.let(::names).orEmpty()
        for (box in boxes) {
            when (box.type) {
                Handler, typeOf("keys") -> Unit
                typeOf("ilst") -> for (item in boxes(box.body, box.end)) {
                    val name = names.getOrNull(item.type - 1)
                    when {
                        item.type in Places || item.type in Unused -> other(item)
                        name != null && NameOfPlace.containsMatchIn(name) || TellsPlace.containsMatchIn(text(item)) -> value(item)
                    }
                }
                else -> other(box)
            }
        }
    }

    private fun names(keys: Box): List<String> {
        val bytes = read(keys.body, keys.end - keys.body, keys.end)
        val names = ArrayList<String>()
        var at = 8
        repeat(bytes.getInt(4)) {
            val length = bytes.getInt(at)
            if (length < 8 || length > bytes.limit() - at) throw IOException("A name doesn't fit")
            names += String(bytes.array(), at + 8, length - 8, Charsets.UTF_8)
            at += length
        }
        return names
    }

    // The entry stays, as its number belongs to a name, but with nothing in it
    private fun value(item: Box) {
        val data = boxes(item.body, item.end).filter { it.type == typeOf("data") }
        if (data.isEmpty()) zero(item.body, item.end)
        // Before the value are its kind and its language
        for (box in data) zero(minOf(box.body + 8, box.end), box.end)
    }

    // One this doesn't know. XMP only loses the place, others go as a whole when they tell one.
    private fun leaf(box: Box) {
        val old = text(box)
        val new = withoutGps(old) { " ".repeat(it.length) }
        when {
            TellsPlace.containsMatchIn(new) -> remove(box)
            new != old -> patches += Patch(box.body, box.end, new.toByteArray(Charsets.ISO_8859_1))
        }
    }

    // When it was made and changed
    private fun times(box: Box) {
        if (everything) {
            val length = if (read(box.body, 1, box.end).get(0).toInt() == 1) 16 else 8
            if (box.body + 4 + length > box.end) throw IOException("No room for the time")
            zero(box.body + 4, box.body + 4 + length)
        }
    }

    private fun isSpherical(box: Box) =
        box.end - box.body >= 16 && read(box.body, 16, box.end).array().joinToString("") { "%02x".format(it) } == SPHERICAL

    // First the type: a box that is only half empty must not be read by anyone
    private fun remove(box: Box) {
        patches += Patch(box.at + 4, box.at + 8, ByteBuffer.allocate(4).putInt(Free).array())
        zero(box.body, box.end)
    }

    private fun zero(from: Long, to: Long) {
        if (to > from) patches += Patch(from, to)
    }

    // Where the content of a track is in the file
    private fun samples(table: List<Box>): List<LongRange> {
        val sizes = table.one("stsz").let { read(it.body, it.end - it.body, it.end) }
        val runs = table.one("stsc").let { read(it.body, it.end - it.body, it.end) }
        val isLong = table.any { it.type == typeOf("co64") }
        val chunks = table.one(if (isLong) "co64" else "stco").let { read(it.body, it.end - it.body, it.end) }
        val sameSize = sizes.unsigned(4)
        val count = sizes.unsigned(8)
        val runCount = runs.unsigned(4)
        val found = ArrayList<LongRange>()
        var sample = 0L
        var run = 0
        for (chunk in 0 until chunks.unsigned(4)) {
            while (run + 1 < runCount && runs.unsigned(8 + (run + 1) * 12) <= chunk + 1) run++
            val last = minOf(count, sample + runs.unsigned(8 + run * 12 + 4))
            var length = 0L
            if (sameSize > 0) {
                length = (last - sample) * sameSize
                sample = last
            } else {
                while (sample < last) length += sizes.unsigned(12 + (sample++ * 4).toInt())
            }
            if (length == 0L) continue
            val at = start + if (isLong) chunks.getLong(8 + (chunk * 8).toInt()) else chunks.unsigned(8 + (chunk * 4).toInt())
            // Never over anything else, whatever a broken file says
            if (media.none { at >= it.body && at + length <= it.end }) throw IOException("A part of the video is not where it should be")
            found += at until at + length
        }
        if (sample < count) throw IOException("Parts of the video are missing")
        return found
    }

    // Drones write their place into the subtitles
    private fun tellsPlace(samples: List<LongRange>): Boolean {
        val text = StringBuilder()
        for (range in samples) {
            if (text.length >= MOST_TEXT) break
            val length = minOf(range.last + 1 - range.first, MOST_TEXT.toLong())
            text.append(String(read(range.first, length, range.last + 1).array(), Charsets.ISO_8859_1)).append('\n')
        }
        return TellsPlaceInText.containsMatchIn(text)
    }

    private fun boxes(from: Long, to: Long, isTop: Boolean = false): List<Box> {
        val list = ArrayList<Box>()
        var at = from
        while (to - at >= 8) {
            val head = read(at, 8, to)
            var length = head.unsigned(0)
            var body = at + 8
            if (length == 1L) {
                length = read(at + 8, 8, to).getLong(0)
                body = at + 16
            } else if (length == 0L) {
                // At the top it goes to the end of the file, elsewhere the list ends here
                if (!isTop) break
                length = to - at
            }
            if (length < body - at || length > to - at) throw IOException("A box doesn't fit")
            list += Box(head.getInt(4), at, body, at + length)
            at += length
        }
        if (to > at && TellsPlace.containsMatchIn(text(at, to))) zero(at, to)
        return list
    }

    private fun List<Box>.one(name: String) = find { it.type == typeOf(name) } ?: throw IOException("No $name in this video")

    private fun text(box: Box) = text(box.body, box.end)

    private fun text(from: Long, to: Long) = String(read(from, to - from, to).array(), Charsets.ISO_8859_1)

    private fun ByteBuffer.unsigned(at: Int) = getInt(at).toLong() and 0xffffffffL

    private fun read(at: Long, length: Long, end: Long): ByteBuffer {
        if (length !in 0..MOST_TABLE || at + length > end) throw IOException("Too long or too short")
        val bytes = ByteBuffer.allocate(length.toInt())
        while (bytes.hasRemaining()) {
            if (input.read(bytes, at + bytes.position()) < 0) throw IOException("The video ends too early")
        }
        bytes.flip()
        return bytes
    }

    private fun read(at: Long, length: Int, end: Long) = read(at, length.toLong(), end)
}
