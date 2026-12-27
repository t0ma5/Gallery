// What this app remembers besides the photos, as one file: tags, hidden and pinned folders, covers, settings.
// For a new phone, or before the app is installed anew. The locks are not in it, a file must not turn them on or off.
package gallery.app.data

import java.io.IOException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

private const val APP = "gallery.app"
private const val VERSION = 1

// All of it is read at each start and stays in memory, so a broken file must not fill the app
private const val MOST_FOLDERS = 5_000
private const val MOST_TAGGED = 100_000
private const val MOST_TAGS = 100

// Everything in it was looked at, and what makes no sense was left out
class Backup(
    val numbers: Map<String, Int>,
    val switches: Map<String, Boolean>,
    val sort: Sort?,
    val hidden: Set<String>,
    val pinned: Set<String>,
    // By folder the name of the photo. Its number would be another one on another phone.
    val covers: Map<String, String>,
    val tags: Map<String, Set<String>>,
)

private fun switchesOf(settings: Settings) = listOf(
    "light" to settings::light, "folderList" to settings::folderList, "folderNames" to settings::folderNames, "folderCounts" to settings::folderCounts,
    "folderSizes" to settings::folderSizes, "noMedia" to settings::noMedia, "cleanShare" to settings::cleanShare, "folderTree" to settings::folderTree, "repeatVideos" to settings::repeatVideos,
)

fun writeBackup(settings: Settings, tags: Tags, photos: List<Photo>): String {
    val names = photos.associate { it.id to it.name }
    return JSONObject().apply {
        put("app", APP)
        put("version", VERSION)
        for ((name, setting) in switchesOf(settings)) put(name, setting.get())
        put("columns", settings.columns)
        put("folderColumns", settings.folderColumns)
        put("sort", settings.sort)
        put("hidden", JSONArray(settings.hidden.sorted()))
        put("pinned", JSONArray(settings.pinned.sorted()))
        put("covers", JSONObject().apply { for ((folder, id) in coversOf(settings.covers)) names[id]?.let { put(folder, it) } })
        put("tags", JSONObject().apply { for ((photo, words) in tags.everything) put(photo, JSONArray(words.sorted())) })
    }.toString(1)
}

@Throws(IOException::class)
fun readBackup(text: String): Backup {
    val file = try {
        JSONObject(text)
    } catch (e: JSONException) {
        throw IOException("No backup", e)
    }
    if (file.optString("app") != APP || file.optInt("version") !in 1..VERSION) {
        throw IOException("Not a backup of this app, or of a newer one")
    }
    fun words(list: JSONArray?) = (0 until (list?.length() ?: 0)).mapNotNullTo(HashSet()) { list!!.opt(it) as? String }
    // As in folderKey. Anything shorter could hide every photo.
    fun folders(name: String) = words(file.optJSONArray(name)).filter { ':' in it && it.endsWith('/') }.take(MOST_FOLDERS).toSet()
    val covers = file.optJSONObject("covers") ?: JSONObject()
    val tags = file.optJSONObject("tags") ?: JSONObject()
    return Backup(
        listOf("columns", "folderColumns").mapNotNull { name -> (file.opt(name) as? Int)?.let { name to it } }.toMap(),
        file.keys().asSequence().mapNotNull { name -> (file.opt(name) as? Boolean)?.let { name to it } }.toMap(),
        Sort.entries.find { it.name == file.optString("sort") },
        folders("hidden"),
        folders("pinned"),
        covers.keys().asSequence().mapNotNull { folder -> (covers.opt(folder) as? String)?.let { folder to it } }.take(MOST_FOLDERS).toMap(),
        tags.keys().asSequence().filter { ':' in it }.take(MOST_TAGGED)
            .associateWith { photo -> words(tags.optJSONArray(photo)).flatMap(::tagsIn).take(MOST_TAGS).toSet() }.filterValues { it.isNotEmpty() },
    )
}

// What is there stays: tags are added, and a folder that is hidden now stays hidden
fun Backup.load(settings: Settings, tagsNow: Tags, photos: List<Photo>, seesAll: Boolean) {
    val sharedClean = settings.cleanShare
    for ((name, setting) in switchesOf(settings)) switches[name]?.let(setting::set)
    // Nobody would notice that photos are shared with their place again
    settings.cleanShare = settings.cleanShare || sharedClean
    settings.noMedia = settings.noMedia && seesAll
    numbers["columns"]?.let { settings.columns = it.coerceIn(MIN_COLUMNS, MAX_COLUMNS) }
    numbers["folderColumns"]?.let { settings.folderColumns = it.coerceIn(MIN_COLUMNS, MAX_FOLDER_COLUMNS) }
    sort?.let { settings.sort = it.name }
    settings.hidden += hidden
    settings.pinned += pinned
    if (covers.isNotEmpty()) {
        val ids = photos.associate { folderKey(it.volume, it.path) + it.name to it.id }
        settings.covers = covers.entries.fold(settings.covers) { all, (folder, name) -> ids[folder + name]?.let { withCover(all, folder, it) } ?: all }
    }
    tagsNow.addAll(tags)
}
