// A motion photo is a JPEG or HEIC with a short video behind the picture
package gallery.app.data

import android.content.Context
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

private const val HEAD = 256 * 1024
private const val SAMSUNG_VIDEO = 0x0a30
private val Attribute = Regex("""([A-Za-z0-9]+:[A-Za-z0-9]+)="([^"]*)"""")
private val Element = Regex("""<([A-Za-z0-9]+:[A-Za-z0-9]+)>([^<]+)</""")
private val ContainerItem = Regex("""<Container:Item\b([^>]*?)/?>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

// Where the video is in the file
data class Clip(val start: Long, val length: Long)

// What a photo has besides its picture
data class Extras(val clip: Clip?, val isPanorama: Boolean)

object MotionPhoto {
    // The XMP says how many bytes before the end of the file the video begins; null when there is none
    fun bytesFromEnd(xmp: String): Long? {
        val values = (Attribute.findAll(xmp) + Element.findAll(xmp)).associate { it.groupValues[1] to it.groupValues[2] }
        if (values["GCamera:MotionPhoto"] != "1" && values["GCamera:MicroVideo"] != "1") {
            return null
        }
        fun positive(text: String?) = text?.toLongOrNull()?.takeIf { it > 0 }
        val item = ContainerItem.findAll(xmp)
            .map { match -> Attribute.findAll(match.groupValues[1]).associate { it.groupValues[1] to it.groupValues[2] } }
            .firstOrNull { it["Item:Semantic"] == "MotionPhoto" }
        return positive(values["GCamera:MotionPhotoVideoOffset"])
            ?: positive(item?.get("Item:Length"))?.let { it + (positive(item?.get("Item:Padding")) ?: 0) }
            ?: positive(values["GCamera:MicroVideoOffset"])
    }

    // Samsung lists what it added to a photo at the very end of the file:
    // blocks (2 bytes, type, length of the name, name, data), then SEFH, version, count, [2 bytes, type, distance, size], length, SEFT
    fun samsungClip(channel: FileChannel): Clip? {
        val size = channel.size()
        val tail = channel.read(size - 8, 8) ?: return null
        val listLength = tail.getInt(0).toLong()
        if (tail.getInt(4) != 0x54464553 || listLength !in 12..100_000 || listLength + 8 > size) {
            return null
        }
        val listStart = size - 8 - listLength
        val list = channel.read(listStart, listLength.toInt()) ?: return null
        if (list.getInt(0) != 0x48464553) {
            return null
        }
        for (i in 0 until list.getInt(8)) {
            val entry = 12 + i * 12
            if (entry + 12 > listLength) {
                return null
            }
            if (list.getShort(entry + 2).toInt() == SAMSUNG_VIDEO) {
                val block = listStart - list.getInt(entry + 4)
                val header = channel.read(block, 8) ?: return null
                val skipped = 8L + header.getInt(4)
                return Clip(block + skipped, list.getInt(entry + 8) - skipped)
            }
        }
        return null
    }

    fun find(channel: FileChannel): Clip? {
        val size = channel.size()
        val head = channel.read(0, minOf(HEAD.toLong(), size).toInt()) ?: return null
        val clip = bytesFromEnd(String(head.array(), Charsets.ISO_8859_1))?.let { Clip(size - it, it) } ?: samsungClip(channel) ?: return null
        if (clip.start <= 0 || clip.length <= 8 || clip.start + clip.length > size) {
            return null
        }
        // An MP4 has "ftyp" there. A photo that was edited may still claim to have a video.
        return clip.takeIf { channel.read(clip.start + 4, 4)?.getInt(0) == 0x70797466 }
    }

    fun find(context: Context, uri: Uri): Extras? = try {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { file ->
            FileInputStream(file.fileDescriptor).channel.use { channel -> Extras(find(channel), isPanorama(channel)) }
        }
    } catch (e: IOException) {
        Log.w("Gallery", "Can't look for a motion photo", e)
        null
    } catch (e: SecurityException) {
        Log.w("Gallery", "Can't look for a motion photo", e)
        null
    }

    private fun isPanorama(channel: FileChannel): Boolean {
        val head = channel.read(0, minOf(HEAD.toLong(), channel.size()).toInt()) ?: return false
        return isPanorama(String(head.array(), Charsets.ISO_8859_1))
    }

    fun isPanorama(xmp: String) = "GPano:FullPanoWidthPixels" in xmp || "GPano:UsePanoramaViewer=\"True\"" in xmp || "GPano:UsePanoramaViewer>True" in xmp

    // Null when it can't be read or the phone is full
    // To play it. Only one plays at a time, so those from before can go. A file of its own: the one before may still be written.
    fun takeOut(context: Context, uri: Uri, clip: Clip): File? {
        val folder = File(context.cacheDir, "motion").apply { mkdirs() }
        folder.listFiles { file -> file.name.startsWith("clip") }?.forEach { it.delete() }
        return extract(context, uri, clip, File(folder, "clip-${System.nanoTime()}.mp4"))
    }

    fun extract(context: Context, uri: Uri, clip: Clip, target: File): File? = try {
        target.parentFile?.mkdirs()
        context.contentResolver.openFileDescriptor(uri, "r")?.use { file ->
            FileInputStream(file.fileDescriptor).channel.use { input ->
                FileOutputStream(target).channel.use { output ->
                    var done = 0L
                    while (done < clip.length) {
                        val count = input.transferTo(clip.start + done, clip.length - done, output)
                        if (count <= 0) throw IOException("The video ends early")
                        done += count
                    }
                }
            }
            target
        }
    } catch (e: IOException) {
        Log.w("Gallery", "Can't take out the video", e)
        target.delete()
        null
    }

    private fun FileChannel.read(position: Long, count: Int): ByteBuffer? {
        if (position < 0 || position + count > size()) {
            return null
        }
        val buffer = ByteBuffer.allocate(count).order(ByteOrder.LITTLE_ENDIAN)
        while (buffer.hasRemaining()) {
            if (read(buffer, position + buffer.position()) < 0) return null
        }
        buffer.flip()
        return buffer
    }
}
