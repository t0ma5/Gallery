// Where long videos were stopped, so they go on from there
package gallery.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

// Shorter ones begin at the start
private const val LONG = 5 * 60_000L

// Nobody wants to go on right after the start, or with the last words
private const val BEGINNING = 10_000L
private const val ENDING = 15_000L

private const val MOST_KEPT = 200

class VideoPlaces(context: Context) {
    private val store: SharedPreferences = context.getSharedPreferences("videoPlaces", Context.MODE_PRIVATE)

    // Saved as place, size of the file and when. Android may give the number of a video to another one, which has another size.
    fun of(video: Photo): Long {
        val (place, size) = (store.all[video.id.toString()] as? String)?.split(' ')?.mapNotNull { it.toLongOrNull() }?.takeIf { it.size == 3 } ?: return 0
        return if (size == video.size) place else 0
    }

    fun leave(video: Photo, place: Long, length: Long, now: Long = System.currentTimeMillis()) {
        // From another app, which gives it another number each time
        if (video.id < 0 || length <= 0) return
        val key = video.id.toString()
        if (length < LONG || place < BEGINNING || place > length - ENDING) {
            if (store.contains(key)) store.edit { remove(key) }
            return
        }
        store.edit {
            putString(key, "$place ${video.size} $now")
            val others = store.all.filterKeys { it != key }
            if (others.size >= MOST_KEPT) {
                others.entries.sortedBy { (it.value as? String)?.substringAfterLast(' ')?.toLongOrNull() ?: 0 }.take(others.size - MOST_KEPT + 1).forEach { remove(it.key) }
            }
        }
    }
}
