package gallery.app.data

import android.net.Uri
import androidx.compose.runtime.Immutable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// A photo or a video, as Android's media index knows it
@Immutable
data class Photo(
    val id: Long,
    val uri: Uri,
    val name: String,
    val folderId: Long,
    val folder: String,
    // The folder inside its volume, for example DCIM/Camera/
    val path: String,
    // external_primary, or the id of an SD card
    val volume: String,
    val mime: String,
    // Milliseconds; when that is unknown, when the file was changed
    val taken: Long,
    val modified: Long,
    val size: Long,
    val width: Int,
    val height: Int,
    val duration: Long,
    val isFavorite: Boolean,
    // In a folder with a .nomedia file
    val isNoMedia: Boolean = false,
) {
    val isVideo get() = mime.startsWith("video/")
}

@Immutable
data class Folder(
    val id: Long,
    val name: String,
    val path: String,
    val volume: String,
    val cover: Photo,
    // The cover was chosen, otherwise it is the newest photo
    val hasOwnCover: Boolean,
    val count: Int,
    // Bytes
    val size: Long,
    val newest: Long,
    val isPinned: Boolean,
)

// Pinned ones first, then those with the newest photos
fun foldersOf(photos: List<Photo>, pinned: Set<String> = emptySet(), covers: Map<String, Long> = emptyMap()): List<Folder> = photos.groupBy { it.folderId }.map { (id, inside) ->
    val newest = inside.maxBy { it.taken }
    val key = folderKey(newest.volume, newest.path)
    val chosen = covers[key]?.let { cover -> inside.find { it.id == cover } }
    Folder(
        id, newest.folder, newest.path, newest.volume, chosen ?: newest, chosen != null, inside.size, inside.sumOf { it.size }, newest.taken, key in pinned,
    )
}.sortedWith(compareByDescending<Folder> { it.isPinned }.thenByDescending { it.newest })

// What the grid shows: photos, and above each day its date
sealed interface Cell {
    val key: Any

    @Immutable
    data class Day(val date: LocalDate) : Cell {
        override val key get() = date.toString()
    }

    // place: in the list without the days, for the viewer
    @Immutable
    data class Tile(val photo: Photo, val place: Int) : Cell {
        override val key get() = photo.id
    }
}

// photos: in the order they are shown
fun cellsOf(photos: List<Photo>, byDay: Boolean, zone: ZoneId = ZoneId.systemDefault()): List<Cell> {
    val cells = ArrayList<Cell>(photos.size + photos.size / 8)
    val seen = HashSet<LocalDate>()
    photos.forEachIndexed { place, photo ->
        if (byDay) {
            val date = Instant.ofEpochMilli(photo.taken).atZone(zone).toLocalDate()
            if (seen.add(date)) {
                cells += Cell.Day(date)
            }
        }
        cells += Cell.Tile(photo, place)
    }
    return cells
}

private val ThisYear = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)
private val OtherYear = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)

fun dayName(date: LocalDate, today: LocalDate, todayName: String, yesterdayName: String): String = when {
    date == today -> todayName
    date == today.minusDays(1) -> yesterdayName
    date.year == today.year -> date.format(ThisYear)
    else -> date.format(OtherYear)
}

// 75_000 -> 1:15
fun clockTime(millis: Long): String {
    val seconds = millis / 1000
    val (h, m, s) = Triple(seconds / 3600, seconds / 60 % 60, seconds % 60)
    return if (h > 0) String.format(Locale.ENGLISH, "%d:%02d:%02d", h, m, s) else String.format(Locale.ENGLISH, "%d:%02d", m, s)
}
