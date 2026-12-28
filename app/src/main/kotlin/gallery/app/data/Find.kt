package gallery.app.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class Sort { NEWEST, OLDEST, NAME, SIZE }

// photos: newest first
fun sorted(photos: List<Photo>, sort: Sort): List<Photo> = when (sort) {
    Sort.NEWEST -> photos
    Sort.OLDEST -> photos.asReversed()
    Sort.NAME -> photos.map { it to naturalKey(it.name) }.sortedWith { a, b -> compareNatural(a.second, b.second) }.map { it.first }
    Sort.SIZE -> photos.sortedByDescending { it.size }
}

// IMG_2 comes before IMG_10: numbers are compared by their value
private val Digits = Regex("""\d+|\D+""")

private fun naturalKey(name: String): List<String> = Digits.findAll(name.lowercase()).map { it.value }.toList()

private fun compareNatural(a: List<String>, b: List<String>): Int {
    for (i in 0 until minOf(a.size, b.size)) {
        val (x, y) = a[i] to b[i]
        val order = if (x[0].isDigit() && y[0].isDigit()) {
            val (left, right) = x.trimStart('0') to y.trimStart('0')
            if (left.length != right.length) left.length - right.length else left.compareTo(right)
        } else {
            x.compareTo(y)
        }
        if (order != 0) return order
    }
    return a.size - b.size
}

// Of earlier years. Those of a 29 February are there on the 28th when the year has no 29th.
fun onThisDay(photos: List<Photo>, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): List<Photo> {
    val isLast = today.monthValue == 2 && today.dayOfMonth == 28 && !today.isLeapYear
    return photos.filter { photo ->
        val day = Instant.ofEpochMilli(photo.taken).atZone(zone).toLocalDate()
        day.year < today.year && day.monthValue == today.monthValue && (day.dayOfMonth == today.dayOfMonth || isLast && day.dayOfMonth == 29)
    }
}

private val SearchDate = DateTimeFormatter.ofPattern("d MMMM yyyy yyyy-MM-dd", Locale.ENGLISH)

// Everything a photo can be found by
fun searchText(photo: Photo, tags: Collection<String> = emptyList(), zone: ZoneId = ZoneId.systemDefault()): String =
    "${photo.name} ${photo.folder} ${Instant.ofEpochMilli(photo.taken).atZone(zone).format(SearchDate)} ${tags.joinToString(" ")}".lowercase()

// Every word must be there somewhere
fun matches(text: String, words: String): Boolean = words.lowercase().split(' ').all { it.isBlank() || it in text }

// For folders that are hidden or pinned in this app. The volume and the path stay the same when Android numbers its folders anew.
fun folderKey(volume: String, path: String) = "$volume:$path"

// Saved as the id of the photo, a space and the folder. When the photo is gone or elsewhere, the newest one is the cover again.
fun coversOf(saved: Set<String>): Map<String, Long> = saved.mapNotNull { line -> line.substringBefore(' ').toLongOrNull()?.let { line.substringAfter(' ') to it } }.toMap()

// id: null = the newest photo again
fun withCover(saved: Set<String>, folder: String, id: Long?): Set<String> =
    saved.filterTo(HashSet()) { it.substringAfter(' ') != folder }.apply { if (id != null) add("$id $folder") }

fun isHidden(photo: Photo, hidden: Set<String>): Boolean = hidden.isNotEmpty() && folderKey(photo.volume, photo.path).let { key -> hidden.any(key::startsWith) }

fun sizeName(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> String.format(Locale.ENGLISH, "%.1f GB", bytes / 1e9)
    bytes >= 1_000_000 -> String.format(Locale.ENGLISH, "%.1f MB", bytes / 1e6)
    else -> String.format(Locale.ENGLISH, "%d kB", (bytes + 999) / 1000)
}
