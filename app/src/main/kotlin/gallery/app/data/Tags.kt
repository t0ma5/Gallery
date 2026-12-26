package gallery.app.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

// Words the user gives to photos. They stay in this app and belong to the place and name of the file, because Android
// may number its photos anew.
class Tags(context: Context) {
    private val store = context.getSharedPreferences("tags", Context.MODE_PRIVATE)

    private var all by mutableStateOf(store.all.mapNotNull { (key, value) -> (value as? Set<*>)?.let { key to it.map(Any?::toString).toSet() } }.toMap())

    val known: List<String> get() = all.values.flatten().distinct().sortedBy { it.lowercase() }

    // For the backup, by volume:path and name
    val everything: Map<String, Set<String>> get() = all

    fun addAll(tags: Map<String, Set<String>>) = change(tags.mapValues { (key, words) -> all[key].orEmpty() + words })

    private fun keyOf(volume: String, path: String, name: String) = "$volume:$path$name"
    private fun keyOf(photo: Photo) = keyOf(photo.volume, photo.path, photo.name)

    fun of(photo: Photo): Set<String> = all[keyOf(photo)].orEmpty()

    fun add(photos: List<Photo>, tags: List<String>) = change(photos.associate { keyOf(it) to of(it) + tags })

    fun remove(photos: List<Photo>, tag: String) = change(photos.associate { keyOf(it) to of(it) - tag })

    // They were deleted for good: a new photo that gets the same name must not have their tags. kept: the photos that are still there.
    // One of those may have the same place and name as one from the bin, and then the tags are its own.
    fun forget(photos: List<Photo>, kept: List<Photo>) {
        val keys = photos.mapTo(HashSet(), ::keyOf).apply { retainAll(all.keys) }
        if (keys.isEmpty()) return
        for (photo in kept) keys -= keyOf(photo)
        change(keys.associateWith { emptySet() })
    }

    // The file is somewhere else or has another name now
    fun moved(photo: Photo, volume: String = photo.volume, path: String = photo.path, name: String = photo.name) {
        val tags = of(photo)
        if (tags.isNotEmpty()) {
            change(mapOf(keyOf(photo) to emptySet(), keyOf(volume, path, name) to tags))
        }
    }

    @Synchronized
    private fun change(changes: Map<String, Set<String>>) {
        all = (all + changes).filterValues { it.isNotEmpty() }
        store.edit {
            for ((key, tags) in changes) {
                if (tags.isEmpty()) remove(key) else putStringSet(key, tags)
            }
        }
    }
}

// Commas make separate tags
fun tagsIn(text: String): List<String> = text.split(',').map { it.trim().take(50) }.filter { it.isNotEmpty() }.distinct()
