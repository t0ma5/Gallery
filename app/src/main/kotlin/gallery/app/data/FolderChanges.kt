// Whole folders: which can be renamed or moved, where to, and what this app remembers about them
package gallery.app.data

import android.content.Context
import android.os.Environment
import android.os.storage.StorageManager
import android.util.Log
import java.io.File

enum class FolderResult { DONE, PARTLY, EXISTS, REFUSED, FAILED }

// The folders Android itself makes. Other apps look for them under these names.
private val StandardFolders = listOf(
    Environment.DIRECTORY_DCIM, Environment.DIRECTORY_PICTURES, Environment.DIRECTORY_MOVIES, Environment.DIRECTORY_DOWNLOADS,
    Environment.DIRECTORY_DOCUMENTS, Environment.DIRECTORY_MUSIC, Environment.DIRECTORY_PODCASTS, Environment.DIRECTORY_RINGTONES,
    Environment.DIRECTORY_ALARMS, Environment.DIRECTORY_NOTIFICATIONS, Environment.DIRECTORY_AUDIOBOOKS, "Recordings",
)

// What is below Android/ belongs to other apps, which would no longer find it
private fun isOfApps(path: String) = path.substringBefore('/').equals("Android", ignoreCase = true)

fun canChangeFolder(path: String, seesAll: Boolean): Boolean {
    val bare = path.trim('/')
    return when {
        bare.isEmpty() || isOfApps(bare) -> false
        '/' !in bare && StandardFolders.any { it.equals(bare, ignoreCase = true) } -> false
        else -> seesAll || canHold(path, isVideo = true)
    }
}

// Where a folder can be put, as paths; the empty one is the top of the storage. folders: those of this volume.
fun parentsFor(folders: List<String>, isVideo: Boolean, seesAll: Boolean): List<String> {
    val top = if (seesAll) listOf("", "Download/", "Documents/", "Movies/") else listOf("Movies/")
    val existing = folders.flatMap { path ->
        val parts = path.trim('/').split('/').filter { it.isNotEmpty() }
        parts.indices.map { parts.take(it + 1).joinToString("/", postfix = "/") }
    }
    return (top + "DCIM/" + "Pictures/" + existing).distinct()
        .filter { it.isEmpty() || !isOfApps(it) && canHold(it, isVideo, seesAll) }
        .sortedBy { it.lowercase() }
}

// null: this phone doesn't tell, or the SD card is out
fun directoryOf(context: Context, volume: String): File? =
    context.getSystemService(StorageManager::class.java).storageVolumes.find { it.mediaStoreVolumeName == volume }?.directory

// An empty folder stays behind when its last photo is moved out. It is no reason to refuse its name.
fun isFree(directory: File): Boolean = !directory.exists() || directory.isDirectory && directory.list()?.isEmpty() == true && directory.delete()

// The whole folder at once, with everything in it. Android's media index goes along, so the photos stay the same ones.
fun renameDirectory(from: File, to: File): Boolean {
    if (!from.isDirectory) return false
    to.parentFile?.mkdirs()
    if (!from.path.equals(to.path, ignoreCase = true)) {
        return !to.exists() && from.renameTo(to)
    }
    // Only other capitals: to Android that is the same folder, so it goes by way of another name
    val between = File(from.parentFile, "${from.name} ${System.currentTimeMillis()}")
    if (!from.renameTo(between)) return false
    if (between.renameTo(to)) return true
    if (!between.renameTo(from)) Log.e("Gallery", "A folder kept the name it had only for a moment")
    return false
}

// Pinned and hidden folders keep that, also those inside. Keys as in folderKey.
fun withFolderMoved(saved: Set<String>, old: String, new: String): Set<String> =
    saved.mapTo(HashSet()) { if (it.startsWith(old)) new + it.removePrefix(old) else it }

// The same for the chosen covers, which begin with the id of the photo
fun coversWithFolderMoved(saved: Set<String>, old: String, new: String): Set<String> = saved.mapTo(HashSet()) { line ->
    val key = line.substringAfter(' ')
    if (key.startsWith(old)) "${line.substringBefore(' ')} $new${key.removePrefix(old)}" else line
}
