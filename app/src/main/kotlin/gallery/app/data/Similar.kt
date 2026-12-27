// Finds photos that look nearly the same: several shots of one thing, or the smaller copy that a chat app made.
// Each photo is averaged to 9 x 9 fields, and what counts is where it gets brighter from one field to the next.
package gallery.app.data

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

private const val FIELDS = 9

// Smaller steps in brightness are noise
private const val STEP = 2

// A white page has next to nothing to compare
private const val LEAST_DETAIL = 10

// Of 128 steps, how many may differ
private const val MOST_DIFFERENT = 8

// Shots right after each other: something in them has moved
private const val SERIES = 30_000L
private const val MOST_DIFFERENT_IN_SERIES = 24

private const val MOST_AT_ONCE = 4

class Look(val across: Long, val down: Long, val detail: Int, val red: Int, val green: Int, val blue: Int, val ratio: Float)

fun lookOf(image: Bitmap): Look? {
    val width = image.width
    val height = image.height
    if (width < FIELDS || height < FIELDS) return null
    val pixels = IntArray(width * height)
    image.getPixels(pixels, 0, width, 0, 0, width, height)
    val sums = Array(3) { LongArray(FIELDS * FIELDS) }
    val counts = IntArray(FIELDS * FIELDS)
    for (y in 0 until height) {
        val row = y * FIELDS / height * FIELDS
        for (x in 0 until width) {
            val pixel = pixels[y * width + x]
            val field = row + x * FIELDS / width
            sums[0][field] += (pixel shr 16 and 0xff).toLong()
            sums[1][field] += (pixel shr 8 and 0xff).toLong()
            sums[2][field] += (pixel and 0xff).toLong()
            counts[field]++
        }
    }
    val light = IntArray(FIELDS * FIELDS) { ((sums[0][it] * 299 + sums[1][it] * 587 + sums[2][it] * 114) / 1000 / counts[it]).toInt() }
    var across = 0L
    var down = 0L
    var detail = 0
    for (row in 0 until FIELDS - 1) {
        for (column in 0 until FIELDS - 1) {
            val at = row * FIELDS + column
            val right = light[at + 1] - light[at]
            val below = light[at + FIELDS] - light[at]
            across = across shl 1 or (if (right > STEP) 1L else 0L)
            down = down shl 1 or (if (below > STEP) 1L else 0L)
            if (abs(right) > STEP) detail++
            if (abs(below) > STEP) detail++
        }
    }
    val (red, green, blue) = sums.map { (it.sum() / pixels.size).toInt() }
    return Look(across, down, detail, red, green, blue, width.toFloat() / height)
}

// apart: milliseconds between the two photos
fun isAlike(a: Look, b: Look, apart: Long): Boolean {
    if (a.detail < LEAST_DETAIL || b.detail < LEAST_DETAIL) return false
    if (abs(a.ratio / b.ratio - 1) > 0.05f) return false
    if (abs(a.red - b.red) > 20 || abs(a.green - b.green) > 20 || abs(a.blue - b.blue) > 20) return false
    val different = (a.across xor b.across).countOneBits() + (a.down xor b.down).countOneBits()
    // With little in them, few steps already make another photo
    return different <= minOf(if (apart <= SERIES) MOST_DIFFERENT_IN_SERIES else MOST_DIFFERENT, (a.detail + b.detail) / 4)
}

// Until the app is closed: the second time is fast
private val known = ConcurrentHashMap<String, Look>()

private fun lookOf(context: Context, photo: Photo): Look? {
    val key = photo.thumb(256).key
    known[key]?.let { return it }
    return try {
        val image = readThumb(context, photo.uri, 256)
        lookOf(if (image.config == Bitmap.Config.HARDWARE) image.copy(Bitmap.Config.ARGB_8888, false) else image)?.also { known[key] = it }
    } catch (e: IOException) {
        Log.w("Gallery", "Can't compare a photo", e)
        null
    } catch (e: RuntimeException) {
        Log.w("Gallery", "Can't compare a photo", e)
        null
    }
}

// photos: newest first. In each group the one with the most pixels comes first.
suspend fun findSimilar(context: Context, photos: List<Photo>, onProgress: (Float) -> Unit = {}): List<List<Photo>> = withContext(Dispatchers.Default) {
    val images = photos.filterNot { it.isVideo }
    val done = AtomicInteger()
    val few = Semaphore(MOST_AT_ONCE)
    val looks = images.map { photo ->
        async(Dispatchers.IO) {
            few.withPermit { lookOf(context, photo) }.also { onProgress(done.incrementAndGet().toFloat() / images.size) }
        }
    }.awaitAll()
    val left = images.indices.filterTo(ArrayList()) { looks[it] != null }
    val found = ArrayList<List<Photo>>()
    while (left.isNotEmpty()) {
        ensureActive()
        // All are compared with this one, not with each other: otherwise a long series would end with a photo that is nothing like the first
        val first = left.removeAt(left.lastIndex)
        val look = looks[first]!!
        val alike = left.filter { isAlike(look, looks[it]!!, abs(images[it].taken - images[first].taken)) }
        if (alike.isNotEmpty()) {
            left.removeAll(alike.toSet())
            found += (alike + first).map { images[it] }.sortedWith(compareByDescending<Photo> { it.width.toLong() * it.height }.thenByDescending { it.size }.thenBy { it.taken })
        }
    }
    // They were found from the oldest on
    found.asReversed().toList()
}
