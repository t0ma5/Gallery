// A photo that is written over is broken until the last byte is there, and Android can close the app at any moment.
// So the photo as it was is kept until then, and put back at the next start if it has to be.
package gallery.app.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.MediaStore.MediaColumns
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.zip.CRC32

// For a photo that can't be found: maybe it is on an SD card that is not in the phone now
private val KeptFor = TimeUnit.DAYS.toMillis(30)

private const val NOTE = ".txt"
private const val DRAFT = ".new"

// Not in the cache, which Android may empty
private fun folderOf(context: Context) = File(context.noBackupFilesDir, "unfinished")

private class Sum(val length: Long, val crc: Long)

// most: only of so many bytes from the start
private fun sumOf(input: InputStream, most: Long = Long.MAX_VALUE): Sum = input.use {
    val crc = CRC32()
    val bytes = ByteArray(1 shl 16)
    var length = 0L
    while (length < most) {
        val count = it.read(bytes, 0, minOf(bytes.size.toLong(), most - length).toInt())
        if (count < 0) break
        crc.update(bytes, 0, count)
        length += count
    }
    Sum(length, crc.value)
}

private fun nameOf(resolver: ContentResolver, uri: Uri): String? =
    resolver.query(uri, arrayOf(MediaColumns.DISPLAY_NAME), AlsoInBin, null)?.use { if (it.moveToFirst()) it.getString(0) else null }

// The names of its files too, not only what is in them
private fun finish(folder: File) = try {
    val file = Os.open(folder.path, OsConstants.O_RDONLY, 0)
    try {
        Os.fsync(file)
    } finally {
        Os.close(file)
    }
} catch (e: ErrnoException) {
    Log.w("Gallery", "Can't sync $folder", e)
    Unit
} catch (e: RuntimeException) {
    Log.w("Gallery", "Can't sync $folder", e)
    Unit
}

// Really on the storage, not only on its way there
private fun FileOutputStream.finish() {
    flush()
    fd.sync()
}

fun writeOver(resolver: ContentResolver, uri: Uri, from: File) {
    (resolver.openOutputStream(uri, "wt") ?: throw IOException("Can't write $uri")).use { output ->
        from.inputStream().use { it.copyTo(output) }
        (output as? FileOutputStream)?.finish()
    }
}

// before: the photo as it was. length and crc: of what was to be written.
class Unfinished private constructor(val uri: Uri, private val name: String, private val before: File, private val note: File, private val length: Long, private val crc: Long) {
    val isDone get() = !note.exists()
    val isOld get() = System.currentTimeMillis() - note.lastModified() > KeptFor

    // The note goes first: without it the photo counts as complete
    fun forget() {
        note.delete()
        before.delete()
    }

    fun putBack(resolver: ContentResolver) {
        writeOver(resolver, uri, before)
        forget()
    }

    // Forgotten when writing had not begun or was done. When somebody has changed the photo since, it is only kept.
    fun isBroken(resolver: ContentResolver, changes: Changes): Boolean {
        try {
            // Android may have numbered its photos anew, and this one must not be written over another
            if (nameOf(resolver, uri) != name) throw IOException("$uri is not there")
            val now = sumOf(changes.openOriginal(uri))
            val isWhole = when {
                // Without this permission Android blanks the place, and the sum is another one
                now.length == length && (now.crc == crc || !changes.seesLocation) -> true
                now.length == before.length() && now.crc == sumOf(before.inputStream()).crc -> true
                else -> false
            }
            if (isWhole) {
                forget()
                return false
            }
            // The second: the app was closed again while it was put back
            if (now.length <= length || now.length < before.length() && now.crc == sumOf(before.inputStream(), now.length).crc) return true
            throw IOException("$uri is another photo now")
        } catch (e: IOException) {
            return cantTell(e)
        } catch (e: RuntimeException) {
            return cantTell(e)
        }
    }

    private fun cantTell(e: Exception): Boolean {
        Log.w("Gallery", "A photo that was being written can't be read", e)
        if (isOld) forget()
        return false
    }

    companion object {
        // Before the first byte of the photo is touched
        fun keep(context: Context, changes: Changes, uri: Uri, content: File): Unfinished {
            val folder = folderOf(context).apply { mkdirs() }
            // It would be the broken one that is kept, and later nobody knew which copy is the good one
            if (notesIn(folder).any { it.uri == uri && it.isBroken(context.contentResolver, changes) }) throw IOException("$uri has to be put back first")
            val before = File.createTempFile("photo", null, folder)
            val draft = File(folder, before.name + DRAFT)
            val note = File(folder, before.name + NOTE)
            var isDone = false
            try {
                val name = nameOf(context.contentResolver, uri) ?: throw IOException("$uri is not there")
                val sum = sumOf(content.inputStream())
                changes.openOriginal(uri).use { input ->
                    before.outputStream().use {
                        input.copyTo(it)
                        it.finish()
                    }
                }
                draft.outputStream().use {
                    it.write(listOf(uri, sum.length, sum.crc, name).joinToString("\n").toByteArray())
                    it.finish()
                }
                if (!draft.renameTo(note)) throw IOException("Can't write $note")
                finish(folder)
                isDone = true
                return Unfinished(uri, name, before, note, sum.length, sum.crc)
            } finally {
                if (!isDone) {
                    draft.delete()
                    before.delete()
                }
            }
        }

        // Only when the app starts: later there are also those that are being written right now
        fun find(context: Context): List<Unfinished> {
            val folder = folderOf(context)
            // After a power loss it may still have its first name, though writing the photo had begun
            for (draft in folder.listFiles().orEmpty()) {
                if (draft.name.endsWith(DRAFT)) draft.renameTo(File(draft.path.removeSuffix(DRAFT) + NOTE))
            }
            val found = notesIn(folder)
            val known = found.flatMapTo(HashSet()) { listOf(it.note, it.before) }
            folder.listFiles().orEmpty().filter { it !in known }.forEach { it.delete() }
            return found
        }

        private fun notesIn(folder: File) = folder.listFiles().orEmpty().filter { it.name.endsWith(NOTE) }.mapNotNull(::read)

        private fun read(note: File): Unfinished? {
            val lines = try {
                note.readText().split("\n", limit = 4)
            } catch (e: IOException) {
                Log.w("Gallery", "Can't read $note", e)
                return null
            }
            val before = File(note.path.removeSuffix(NOTE))
            if (lines.size < 4 || !before.exists()) return null
            return Unfinished(Uri.parse(lines[0]), lines[3], before, note, lines[1].toLongOrNull() ?: return null, lines[2].toLongOrNull() ?: return null)
        }
    }
}
