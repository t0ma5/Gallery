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
fun placeBeside(photo: Photo) = if (photo.path.isNotEmpty() && canHold(photo.path, photo.isVideo)) Place(photo.volume, photo.path) else Place(MediaStore.VOLUME_EXTERNAL_PRIMARY, "Pictures/")

fun newName(photo: Photo, addition: String, ending: String) = "${photo.name.substringBeforeLast('.')}_$addition.$ending"

// isCopy = false: the original is replaced
suspend fun saveEdit(context: Context, changes: Changes, photo: Photo, edit: Edit, painter: Painter, isCopy: Boolean): SaveResult = try {
    if (edit.isOnlyTurned && photo.canTurn()) saveTurned(changes, photo, edit, isCopy) else savePixels(context, changes, photo, edit, painter, isCopy)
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
    val turn = { exif: ExifInterface ->
        if (edit.isMirrored) exif.flipHorizontally()
        exif.rotate(edit.turns * 90)
    }
    if (!isCopy) {
        return resultOf(changes.edit(listOf(photo)) { changes.changeExif(it.uri, turn) })
    }
    val isDone = withContext(Dispatchers.IO) {
        val copy = changes.copyOne(photo, placeBeside(photo), newName(photo, "edited", photo.name.substringAfterLast('.', "jpg")))
        copy != null && changes.changeExif(copy, turn)
    }
    changes.refresh()
    return if (isDone) SaveResult.SAVED else SaveResult.FAILED
}

private suspend fun savePixels(context: Context, changes: Changes, photo: Photo, edit: Edit, painter: Painter, isCopy: Boolean): SaveResult {
    val mime = outputMime(photo.mime)
    val folder = File(context.cacheDir, "edit").apply { mkdirs() }
    val result = File(folder, "result")
    val backup = File(folder, "backup")
    try {
        withContext(Dispatchers.Default) {
            val source = readSource(context, photo.uri, photo.mime)
            val image = render(source, edit, painter)
            result.outputStream().use { compress(image, mime, it) }
            keepDetails(changes, photo, result)
        }
        if (isCopy) {
            val uri = withContext(Dispatchers.IO) {
                changes.create(newName(photo, "edited", formatOf(mime).second), mime, placeBeside(photo), photo.taken) { output -> result.inputStream().use { it.copyTo(output) } }
            }
            changes.refresh()
            return if (uri != null) SaveResult.SAVED else SaveResult.FAILED
        }
        return resultOf(changes.edit(listOf(photo)) { replaceContent(context, changes, it, result, backup) })
    } finally {
        result.delete()
        backup.delete()
    }
}

private fun resultOf(count: Int?) = when (count) {
    null -> SaveResult.REFUSED
    0 -> SaveResult.FAILED
    else -> SaveResult.SAVED
}

// When the phone is full or the app is stopped by an error in the middle, the original comes back
fun replaceContent(context: Context, changes: Changes, photo: Photo, content: File, backup: File): Boolean {
    backup.outputStream().use { output -> changes.openOriginal(photo.uri).use { it.copyTo(output) } }
    fun write(from: File) = (context.contentResolver.openOutputStream(photo.uri, "wt") ?: throw IOException("Can't write ${photo.uri}")).use { output ->
        from.inputStream().use { it.copyTo(output) }
    }
    try {
        write(content)
    } catch (e: IOException) {
        write(backup)
        throw e
    }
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
private fun keepDetails(changes: Changes, photo: Photo, target: File) {
    try {
        val old = changes.openOriginal(photo.uri).use { ExifInterface(it) }
        val new = ExifInterface(target)
        var hasAny = false
        for (tag in KeptTags) {
            val value = old.getAttribute(tag) ?: continue
            new.setAttribute(tag, value)
            hasAny = true
        }
        if (hasAny) {
            new.saveAttributes()
        }
    } catch (e: IOException) {
        Log.w("Gallery", "The details were not kept", e)
    } catch (e: RuntimeException) {
        Log.w("Gallery", "The details were not kept", e)
    }
}
