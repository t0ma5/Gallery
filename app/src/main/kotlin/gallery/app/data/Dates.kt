// When a photo was taken: read from its name, typed by hand, and written into the file. Android takes the date from there,
// a note in its media index alone would be gone after the next look at the file.
package gallery.app.data

import androidx.exifinterface.media.ExifInterface
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

private val Day = TimeUnit.DAYS.toMillis(1)

// Android's media index has no dates before 1970. One in the future is a typing mistake.
fun isPossibleDate(millis: Long, now: Long = System.currentTimeMillis()) = millis in Day..now + Day

// Others have no place for it that this app can write. In folders with a .nomedia file Android doesn't read the date.
fun Photo.canSetDate() = !isNoMedia && (canTurn() || canCleanVideo())

// 20240615_143000, 2024-06-15 at 14.30.00, 20240615-WA0012. The numbers after the time are thousandths of a second.
private val InName = Regex("""(?<!\d)((?:19|20)\d\d)([-_.]?)(\d\d)\2(\d\d)(?:(?:[-_. T]| at )?(\d\d)([-_.:]?)(\d\d)\6(\d\d)(?:[-_.]?\d{3})?)?(?!\d)""")

// Thousandths of a second since 1970, as Facebook and others name their files
private val Millis = Regex("""(?<!\d)1\d{12}(?!\d)""")

// WhatsApp counts the photos of a day
private val Counted = Regex("""-WA(\d{4})(?!\d)""")

// time: null when the name only has the day. count: which one of that day.
class NamedDate(val day: LocalDate, val time: LocalTime?, private val isUtc: Boolean, private val zone: ZoneId, private val count: Int = 0) {
    // At noon it is the same day nearly everywhere. A second for each keeps them in order.
    val millis get() = LocalDateTime.of(day, time ?: LocalTime.NOON.plusSeconds(count.toLong())).atZone(if (isUtc && time != null) ZoneOffset.UTC else zone).toInstant().toEpochMilli()
}

fun dateInName(name: String, zone: ZoneId = ZoneId.systemDefault(), now: Long = System.currentTimeMillis()): NamedDate? {
    // The camera of Pixel phones writes the time of Greenwich
    val isUtc = name.startsWith("PXL_")
    for (match in InName.findAll(name)) {
        val (year, _, month, day, hour, _, minute, second) = match.destructured
        val found = try {
            NamedDate(
                LocalDate.of(year.toInt(), month.toInt(), day.toInt()),
                if (hour.isEmpty()) null else LocalTime.of(hour.toInt(), minute.toInt(), second.toInt()),
                isUtc,
                zone,
                Counted.find(name)?.groupValues?.get(1)?.toInt() ?: 0,
            )
        } catch (_: DateTimeException) {
            continue
        }
        if (isPossibleDate(found.millis, now)) return found
    }
    return Millis.findAll(name).map { it.value.toLong() }.firstOrNull { isPossibleDate(it, now) }?.let {
        val time = Instant.ofEpochMilli(it).atZone(zone)
        NamedDate(time.toLocalDate(), time.toLocalTime(), false, zone)
    }
}

private const val QUARTER = 15 * 60_000L
private const val CLOSE = 5_000L

// Cameras write the name some seconds before or after the date. And a name doesn't tell the time zone: a photo from a trip is
// right when it is off by the hours between there and here. All zones are quarters of an hour apart, 26 hours at most.
private fun isSameTime(named: Long, taken: Long): Boolean {
    val apart = abs(named - taken)
    val rest = apart % QUARTER
    return apart <= 26 * 4 * QUARTER + CLOSE && (rest <= CLOSE || QUARTER - rest <= CLOSE)
}

// Only those that have another date now
fun datesInNames(photos: List<Photo>, zone: ZoneId = ZoneId.systemDefault()): Map<Long, Long> = photos.filter { it.canSetDate() }.mapNotNull { photo ->
    val named = dateInName(photo.name, zone) ?: return@mapNotNull null
    val now = Instant.ofEpochMilli(photo.taken).atZone(zone)
    // The time it has is better than none
    val isRight = if (named.time == null) now.toLocalDate() == named.day else isSameTime(named.millis, photo.taken)
    if (isRight) null else photo.id to named.millis
}.toMap()

// All at the same time, a second apart so that they stay in their order
fun sameDate(photos: List<Photo>, millis: Long): Map<Long, Long> =
    photos.sortedWith(compareBy({ it.taken }, { it.id })).mapIndexed { i, photo -> photo.id to millis + i * 1000L }.toMap()

// The oldest gets the date, the others keep their distance to it. null: some would get an impossible one.
fun movedDates(photos: List<Photo>, millis: Long): Map<Long, Long>? {
    val by = millis - photos.minOf { it.taken }
    return photos.associate { it.id to it.taken + by }.takeIf { dates -> dates.values.all { isPossibleDate(it) } }
}

private val NoDigits = Regex("""\D+""")

// 2024-06-15 or 20240615, and 14:30 or 1430. null: not a date.
fun typedDate(day: String, time: String, zone: ZoneId = ZoneId.systemDefault()): Long? {
    val days = day.trim().split(NoDigits).filter { it.isNotEmpty() }.let { if (it.size == 1 && it[0].length == 8) listOf(it[0].take(4), it[0].substring(4, 6), it[0].drop(6)) else it }
    val times = time.trim().split(NoDigits).filter { it.isNotEmpty() }.let { if (it.size == 1 && it[0].length in 3..4) listOf(it[0].dropLast(2), it[0].takeLast(2)) else it }
    if (days.size != 3 || days[0].length != 4 || times.size != 2) return null
    val numbers = (days + times).map { it.toIntOrNull() ?: return null }
    return try {
        LocalDateTime.of(numbers[0], numbers[1], numbers[2], numbers[3], numbers[4]).atZone(zone).toInstant().toEpochMilli().takeIf { isPossibleDate(it) }
    } catch (_: DateTimeException) {
        null
    }
}

private val ExifDate = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss", Locale.ENGLISH)

private val DateTags = listOf(
    ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED, ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
    ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
)

// As it is in the file
fun ExifInterface.writtenDate() = "${getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)} ${getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL)}"

// null: the photo has no date of its own
fun ExifInterface.dateTags(): List<String?>? = if (getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) == null) null else DateTags.map(::getAttribute)

// before: what Android made of them. Without a time zone it guesses one by the time the file was changed, which is now.
// So the one it had guessed is written too.
fun ExifInterface.setDateTags(tags: List<String?>, before: Long, zone: ZoneId = ZoneId.systemDefault()) {
    DateTags.zip(tags).forEach { (name, value) -> setAttribute(name, value) }
    if (getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL) != null) return
    val time = localDate() ?: return
    setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, offsetName(guessedOffset(time, before) ?: zone.rules.getOffset(time)))
}

private fun ExifInterface.localDate(): LocalDateTime? = try {
    LocalDateTime.parse(getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL).orEmpty().trim(), ExifDate)
} catch (_: DateTimeException) {
    null
}

// Before a photo is written: without a whole date in it Android goes by the time of the file, which is now, and it would jump to today.
// taken: when it was shown until now. Returns whether something had to be added.
fun ExifInterface.keepDay(taken: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean {
    val tags = if (localDate() == null) null else dateTags()
    if (tags != null && getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL) != null) return false
    if (tags == null) setDate(taken, zone) else setDateTags(tags, taken, zone)
    return true
}

// null: Android had shown another date altogether
private fun guessedOffset(time: LocalDateTime, shown: Long): ZoneOffset? {
    val quarters = ((time.toInstant(ZoneOffset.UTC).toEpochMilli() - shown).toDouble() / QUARTER).roundToInt()
    return if (abs(quarters) <= 14 * 4) ZoneOffset.ofTotalSeconds(quarters * 15 * 60) else null
}

private fun offsetName(offset: ZoneOffset) = offset.id.take(6).let { if (it == "Z") "+00:00" else it }

fun ExifInterface.setDate(millis: Long, zone: ZoneId = ZoneId.systemDefault()) {
    val time = Instant.ofEpochMilli(millis).atZone(zone)
    // Without the distance to Greenwich, Android has to guess it
    val offset = offsetName(time.offset)
    setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, time.format(ExifDate))
    setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, time.format(ExifDate))
    setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, offset)
    setAttribute(ExifInterface.TAG_OFFSET_TIME_DIGITIZED, offset)
    // They belong to the old date
    setAttribute(ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, null)
    setAttribute(ExifInterface.TAG_SUBSEC_TIME_DIGITIZED, null)
}
