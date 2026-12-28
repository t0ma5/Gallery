// What the dates of photos were before this app changed them, so that they can come back, also days later.
// Each change of one or many photos has a file with a line for each photo, written before the photo is touched. A line only
// counts while the photo still has the date that was written then, so none ever has to be taken out.
package gallery.app.data

import android.content.Context
import android.util.Log
import java.io.File
import java.io.IOException
import org.json.JSONArray
import org.json.JSONException

private const val MOST_KEPT = 20

// at: the date it got, in milliseconds; written: the same as it is in the file. before: the date it had for Android.
// tags: those of EXIF, null for a video or when the photo had no date of its own
class OldDate(val id: Long, val at: Long, val written: String, val before: Long, val tags: List<String?>?)

class OldDates(context: Context) {
    private val folder = File(context.noBackupFilesDir, "olddates")

    private fun files() = folder.listFiles().orEmpty().sortedByDescending { it.name.toLongOrNull() ?: 0 }

    val isEmpty get() = folder.list().isNullOrEmpty()

    // For one change
    @Throws(IOException::class)
    fun begin(): File {
        folder.mkdirs()
        val last = files()
        last.drop(MOST_KEPT - 1).forEach { it.delete() }
        // Never the same twice, also when the clock was turned back
        return File(folder, "${maxOf(System.currentTimeMillis(), (last.firstOrNull()?.name?.toLongOrNull() ?: 0) + 1)}")
    }

    @Throws(IOException::class)
    fun add(file: File, old: OldDate) {
        val line = JSONArray(listOf(old.id, old.at, old.written, old.before))
        old.tags?.let { tags -> line.put(JSONArray().apply { tags.forEach { put(it ?: "") } }) }
        file.appendText("$line\n")
    }

    // The last change first. only: of this one change
    fun find(ids: Set<Long>, only: File? = null): Map<Long, List<OldDate>> =
        (if (only != null) listOf(only) else files()).flatMap(::read).filter { it.id in ids }.groupBy { it.id }

    private fun read(file: File): List<OldDate> = try {
        file.readLines().mapNotNull(::read)
    } catch (e: IOException) {
        Log.w("Gallery", "Can't read the old dates", e)
        emptyList()
    }

    // The last line may have been cut off
    private fun read(line: String): OldDate? = try {
        val parts = JSONArray(line)
        val tags = parts.optJSONArray(4)?.let { list -> (0 until list.length()).map { list.getString(it).ifEmpty { null } } }
        OldDate(parts.getLong(0), parts.getLong(1), parts.getString(2), parts.getLong(3), tags)
    } catch (_: JSONException) {
        null
    }
}
