// Finds files that are the same byte for byte
package gallery.app.data

import android.content.ContentResolver
import android.util.Log
import java.io.FileInputStream
import java.io.IOException
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private const val SAMPLE = 8 * 1024

// Each group begins with the one to keep: the oldest, then the one with the shortest path
suspend fun findDuplicates(resolver: ContentResolver, photos: List<Photo>, onProgress: (Float) -> Unit = {}): List<List<Photo>> = withContext(Dispatchers.IO) {
    // Only files of the same size have to be read, and most of those only in part
    val sameSize = photos.filter { it.size > 0 }.groupBy { it.size }.values.filter { it.size > 1 }
    val found = ArrayList<List<Photo>>()
    sameSize.forEachIndexed { i, group ->
        onProgress(i.toFloat() / sameSize.size)
        for (alike in splitBy(group) { sampleOf(resolver, it) }) {
            found += splitBy(alike) { hashOf(resolver, it) }
        }
    }
    found.map { group -> group.sortedWith(compareBy({ it.taken }, { it.path.length }, { it.id })) }.sortedByDescending { it[0].size * (it.size - 1) }
}

private suspend fun splitBy(photos: List<Photo>, key: suspend (Photo) -> String?): List<List<Photo>> {
    val groups = LinkedHashMap<String, ArrayList<Photo>>()
    for (photo in photos) {
        coroutineContext.ensureActive()
        val value = try {
            key(photo)
        } catch (e: IOException) {
            Log.w("Gallery", "Can't compare a file", e)
            null
        } catch (e: SecurityException) {
            Log.w("Gallery", "Can't compare a file", e)
            null
        }
        if (value != null) groups.getOrPut(value) { ArrayList() } += photo
    }
    return groups.values.filter { it.size > 1 }
}

// The beginning and the end
private fun sampleOf(resolver: ContentResolver, photo: Photo): String? = resolver.openFileDescriptor(photo.uri, "r")?.use { file ->
    FileInputStream(file.fileDescriptor).use { input ->
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(SAMPLE)
        digest.update(buffer, 0, input.read(buffer).coerceAtLeast(0))
        val length = input.channel.size()
        if (length > 2 * SAMPLE) {
            input.channel.position(length - SAMPLE)
            digest.update(buffer, 0, input.read(buffer).coerceAtLeast(0))
        }
        hex(digest) + length
    }
}

private suspend fun hashOf(resolver: ContentResolver, photo: Photo): String? = resolver.openInputStream(photo.uri)?.use { input ->
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(128 * 1024)
    while (true) {
        coroutineContext.ensureActive()
        val count = input.read(buffer)
        if (count < 0) break
        digest.update(buffer, 0, count)
    }
    hex(digest)
}

private fun hex(digest: MessageDigest) = digest.digest().joinToString("") { "%02x".format(it) }
