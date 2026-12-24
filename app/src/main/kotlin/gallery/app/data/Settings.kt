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

// Kept on disk; the screens that read a value are drawn again when it changes
class Settings(context: Context) {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var light by Saved(store, "light", false)
    var columns by Saved(store, "columns", 4)
    var lock by Saved(store, "lock", false)
    var muted by Saved(store, "muted", false)
    var sort by Saved(store, "sort", Sort.NEWEST.name)

    // Folders as volume:path
    var hidden by Saved<Set<String>>(store, "hidden", emptySet())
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
