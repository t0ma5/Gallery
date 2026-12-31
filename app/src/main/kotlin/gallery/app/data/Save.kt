// Reads a photo for the editor and writes the result
package gallery.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.IOException
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Android needs 4 bytes for each pixel, twice while saving. Bigger photos are saved at this size.
private const val MOST_PIXELS = 50_000_000
private const val QUALITY = 95

// width, height: of the original; the bitmap may be smaller
class Source(val bitmap: Bitmap, val width: Int, val height: Int, val isAnimated: Boolean)

enum class SaveResult { SAVED, REFUSED, FAILED, TOO_BIG }

@Throws(IOException::class)
fun readSource(context: Context, uri: Uri, mime: String, mostPixels: Int = MOST_PIXELS): Source {
    if (mime == "image/jxl") {
        val size = com.awxkee.jxlcoder.JxlCoder.getSize(context.readBytes(uri)) ?: throw IOException("Not a JPEG XL")
        val scale = scaleFor(size.width, size.height, mostPixels)
        val bitmap = readJxlBitmap(context, uri, (max(size.width, size.height) * scale).toInt())
        return Source(if (bitmap.isMutable) bitmap else bitmap.copy(Bitmap.Config.ARGB_8888, true), size.width, size.height, false)
    }
    var width = 0
    var height = 0
    var isAnimated = false
    val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
        width = info.size.width
        height = info.size.height
        isAnimated = info.isAnimated
        val scale = scaleFor(width, height, mostPixels)
        if (scale < 1) {
            decoder.setTargetSize((width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1))
        }
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.isMutableRequired = true
    }
    return Source(bitmap, width, height, isAnimated)
}

private fun scaleFor(width: Int, height: Int, mostPixels: Int): Float = sqrt(mostPixels.toDouble() / (width.toDouble() * height)).toFloat().coerceAtMost(1f)

// Only formats that Android can also write
fun canReplace(mime: String) = mime == "image/jpeg" || mime == "image/png" || mime == "image/webp"

private fun formatOf(mime: String): Pair<Bitmap.CompressFormat, String> = when (mime) {
    "image/png" -> Bitmap.CompressFormat.PNG to "png"
    "image/webp" -> Bitmap.CompressFormat.WEBP_LOSSY to "webp"
    else -> Bitmap.CompressFormat.JPEG to "jpg"
}

fun outputMime(mime: String) = if (canReplace(mime)) mime else "image/jpeg"

fun compress(bitmap: Bitmap, mime: String, output: OutputStream) {
    if (!bitmap.compress(formatOf(mime).first, QUALITY, output)) {
        throw IOException("The picture can't be written")
    }
}

// Next to the original where apps may write, otherwise in Pictures
fun placeBeside(photo: Photo, seesAll: Boolean) =
    if (canHold(photo.path, photo.isVideo, seesAll)) Place(photo.volume, photo.path) else Place(MediaStore.VOLUME_EXTERNAL_PRIMARY, "Pictures/")

fun newName(photo: Photo, addition: String, ending: String) = "${photo.name.substringBeforeLast('.')}_$addition.$ending"

// isCopy = false: the original is replaced
suspend fun saveEdit(context: Context, changes: Changes, photo: Photo, edit: Edit, painter: Painter, isCopy: Boolean): SaveResult = trying {
    if (edit.isOnlyTurned && photo.canTurn()) saveTurned(changes, photo, edit, isCopy) else savePixels(context, changes, photo, edit, painter, isCopy)
}

// For another app, in the folder of the shared copies. Never with the place: Android hides it from most apps when they get the photo
// itself, but not in a file like this. isClean: also without date and camera. No file when it didn't work.
suspend fun editedCopy(context: Context, changes: Changes, photo: Photo, edit: Edit, painter: Painter, isClean: Boolean): Pair<SaveResult, File?> {
    val folder = File(context.cacheDir, "share/${System.nanoTime()}")
    val mime = outputMime(photo.mime)
    val file = File(folder, "${safeName(photo.name.substringBeforeLast('.'), "photo")}_edited.${formatOf(mime).second}")
    val result = trying {
        withContext(Dispatchers.IO) {
            removeOldCopies(context)
            folder.mkdirs()
        }
        draw(context, photo, edit, painter, mime, file)
        if (!isClean) withContext(Dispatchers.IO) { keepDetails(changes, photo, file, withPlace = false) }
        SaveResult.SAVED
    }
    if (result == SaveResult.SAVED) return result to file
    withContext(Dispatchers.IO) { folder.deleteRecursively() }
    return result to null
}

private suspend fun draw(context: Context, photo: Photo, edit: Edit, painter: Painter, mime: String, target: File) = withContext(Dispatchers.Default) {
    val source = readSource(context, photo.uri, photo.mime)
    val image = render(source, edit, painter)
    target.outputStream().use { compress(image, mime, it) }
}

private suspend fun trying(work: suspend () -> SaveResult): SaveResult = try {
    work()
} catch (e: IOException) {
    Log.w("Gallery", "Saving failed", e)
    SaveResult.FAILED
} catch (e: RuntimeException) {
    Log.w("Gallery", "Saving failed", e)
    SaveResult.FAILED
} catch (e: OutOfMemoryError) {
    Log.w("Gallery", "Too big to save", e)
    SaveResult.TOO_BIG
}

private suspend fun saveTurned(changes: Changes, photo: Photo, edit: Edit, isCopy: Boolean): SaveResult {
    val turn = { exif: ExifInterface -> exif.turn(edit.turns * 90, edit.isMirrored) }
    if (!isCopy) {
        return resultOf(changes.edit(listOf(photo)) {
            changes.changeExif(it.uri) { exif ->
                turn(exif)
                exif.keepDay(photo.taken)
            }
        })
    }
    val isDone = withContext(Dispatchers.IO) {
        val copy = changes.copyOne(photo, placeBeside(photo, changes.seesAll), newName(photo, "edited", photo.name.substringAfterLast('.', "jpg")))
        copy != null && changes.changeExif(copy) { exif ->
            turn(exif)
            exif.keepDay(photo.taken)
        }
    }
    changes.refresh()
    return if (isDone) SaveResult.SAVED else SaveResult.FAILED
}

private suspend fun savePixels(context: Context, changes: Changes, photo: Photo, edit: Edit, painter: Painter, isCopy: Boolean): SaveResult {
    val mime = outputMime(photo.mime)
    val folder = File(context.cacheDir, "edit").apply { mkdirs() }
    // One of its own: another photo may be saved at the same time
    val result = File.createTempFile("result", null, folder)
    try {
        draw(context, photo, edit, painter, mime, result)
        if (isCopy) {
            val uri = withContext(Dispatchers.IO) {
                keepDetails(changes, photo, result)
                changes.create(newName(photo, "edited", formatOf(mime).second), mime, placeBeside(photo, changes.seesAll), photo.taken) { output -> result.inputStream().use { it.copyTo(output) } }
            }
            changes.refresh()
            return if (uri != null) SaveResult.SAVED else SaveResult.FAILED
        }
        return resultOf(changes.edit(listOf(photo)) {
            // Only now: its place may have been removed while this waited
            keepDetails(changes, photo, result, isReplaced = true)
            replaceContent(context, changes, it.uri, result)
        })
    } finally {
        result.delete()
    }
}

private fun resultOf(count: Int?) = when (count) {
    null -> SaveResult.REFUSED
    0 -> SaveResult.FAILED
    else -> SaveResult.SAVED
}

// When the phone is full, the original comes back at once, and when the app is closed in the middle, at its next start
fun replaceContent(context: Context, changes: Changes, uri: Uri, content: File): Boolean {
    val resolver = context.contentResolver
    val before = Unfinished.keep(context, changes, uri, content)
    try {
        writeOver(resolver, uri, content)
    } catch (e: Exception) {
        // Maybe nothing was written. If this goes wrong too, it is tried again at the next start.
        if (before.isBroken(resolver, changes)) before.putBack(resolver)
        throw e
    }
    before.forget()
    return true
}

private val KeptTags = listOf(
    ExifInterface.TAG_IMAGE_DESCRIPTION, ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_SOFTWARE, ExifInterface.TAG_ARTIST,
    ExifInterface.TAG_COPYRIGHT, ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
    ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
    ExifInterface.TAG_SUBSEC_TIME, ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
    ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_EXPOSURE_PROGRAM, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
    ExifInterface.TAG_SENSITIVITY_TYPE, ExifInterface.TAG_SHUTTER_SPEED_VALUE, ExifInterface.TAG_APERTURE_VALUE, ExifInterface.TAG_BRIGHTNESS_VALUE,
    ExifInterface.TAG_EXPOSURE_BIAS_VALUE, ExifInterface.TAG_MAX_APERTURE_VALUE, ExifInterface.TAG_METERING_MODE, ExifInterface.TAG_LIGHT_SOURCE,
    ExifInterface.TAG_FLASH, ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, ExifInterface.TAG_WHITE_BALANCE,
    ExifInterface.TAG_EXPOSURE_MODE, ExifInterface.TAG_SCENE_CAPTURE_TYPE, ExifInterface.TAG_LENS_MAKE, ExifInterface.TAG_LENS_MODEL,
    ExifInterface.TAG_LENS_SPECIFICATION, ExifInterface.TAG_USER_COMMENT,
    ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
    ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF, ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP,
    ExifInterface.TAG_GPS_IMG_DIRECTION, ExifInterface.TAG_GPS_IMG_DIRECTION_REF,
)

// Camera, date and place stay. Not the orientation: the new pixels are the right way up.
private fun keepDetails(changes: Changes, photo: Photo, target: File, isReplaced: Boolean = false, withPlace: Boolean = true) {
    try {
        val old = changes.openOriginal(photo.uri).use { ExifInterface(it) }
        val new = ExifInterface(target)
        var hasAny = false
        for (tag in KeptTags) {
            val value = old.getAttribute(tag) ?: continue
            new.setAttribute(tag, value)
            hasAny = true
        }
        if (!withPlace) removeLocation(new)
        // A copy is a new file, which gets the time of the old one
        if (isReplaced && new.keepDay(photo.taken)) hasAny = true
        if (hasAny) {
            new.saveAttributes()
        }
    } catch (e: IOException) {
        Log.w("Gallery", "The details were not kept", e)
    } catch (e: RuntimeException) {
        Log.w("Gallery", "The details were not kept", e)
    }
}
