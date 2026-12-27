package gallery.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

const val MIN_COLUMNS = 2
const val MAX_COLUMNS = 8

// Below a folder is its name, which needs room
const val MAX_FOLDER_COLUMNS = 5

// Kept on disk; the screens that read a value are drawn again when it changes
class Settings(context: Context) {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var light by Saved(store, "light", false)
    var columns by Saved(store, "columns", 4)
    var lock by Saved(store, "lock", false)

    // Only the hidden folders, also while the app lock is off
    var lockHidden by Saved(store, "lockHidden", false)
    var muted by Saved(store, "muted", false)
    var sort by Saved(store, "sort", Sort.NEWEST.name)
    var repeatVideos by Saved(store, "repeatVideos", false)

    // The share button makes a copy without place, camera and date
    var cleanShare by Saved(store, "cleanShare", false)

    var folderColumns by Saved(store, "folderColumns", 3)
    var folderList by Saved(store, "folderList", false)

    // Folders inside folders: only the top ones are shown first
    var folderTree by Saved(store, "folderTree", false)

    // Months that were tidied up, see tidiedUntil
    var tidied by Saved<Set<String>>(store, "tidied", emptySet())

    // What was decided in those that are not finished, see decisionsOf
    var tidying by Saved<Set<String>>(store, "tidying", emptySet())

    // What a folder shows besides its picture
    var folderNames by Saved(store, "folderNames", true)
    var folderCounts by Saved(store, "folderCounts", true)
    var folderSizes by Saved(store, "folderSizes", true)

    // "Not now" to access to all files
    var askedAll by Saved(store, "askedAll", false)

    // Folders as volume:path
    var hidden by Saved<Set<String>>(store, "hidden", emptySet())
    var pinned by Saved<Set<String>>(store, "pinned", emptySet())

    // Folders with a .nomedia file are shown
    var noMedia by Saved(store, "noMedia", false)

    // Where photos were moved or copied to, the last one first, as volume:path in lines
    var lastPlaces by Saved(store, "lastPlaces", "")

    // The path new folders are made in
    var newFolderIn by Saved(store, "newFolderIn", "Pictures/")

    // The chosen pictures of folders, see coversOf
    var covers by Saved<Set<String>>(store, "covers", emptySet())
}

class Saved<T : Any>(private val store: SharedPreferences, private val name: String, default: T) : ReadWriteProperty<Any?, T> {
    private var value by mutableStateOf(read(default))

    override fun getValue(thisRef: Any?, property: KProperty<*>): T = value

    override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
        this.value = value
        store.edit {
            when (value) {
                is Boolean -> putBoolean(name, value)
                is Int -> putInt(name, value)
                is Long -> putLong(name, value)
                is String -> putString(name, value)
                is Set<*> -> putStringSet(name, value.map { it.toString() }.toSet())
                else -> error("Can't save $name")
            }
        }
    }

    // A value of another type can only come from another version of the app: it counts as missing
    @Suppress("UNCHECKED_CAST")
    private fun read(default: T): T = try {
        when (default) {
            is Boolean -> store.getBoolean(name, default)
            is Int -> store.getInt(name, default)
            is Long -> store.getLong(name, default)
            is String -> store.getString(name, default)
            // A copy: the set of the store must not be changed
            is Set<*> -> store.getStringSet(name, null)?.toSet() ?: default
            else -> error("Can't read $name")
        } as T
    } catch (_: ClassCastException) {
        default
    }
}
