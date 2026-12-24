// Takes out what a photo tells besides its picture: place, camera, date, edited versions
package gallery.app.data

import android.content.Context
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.IOException

private val GpsTags = listOf(
    ExifInterface.TAG_GPS_VERSION_ID, ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
    ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF, ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_TIMESTAMP,
    ExifInterface.TAG_GPS_SATELLITES, ExifInterface.TAG_GPS_STATUS, ExifInterface.TAG_GPS_MEASURE_MODE, ExifInterface.TAG_GPS_DOP,
    ExifInterface.TAG_GPS_SPEED_REF, ExifInterface.TAG_GPS_SPEED, ExifInterface.TAG_GPS_TRACK_REF, ExifInterface.TAG_GPS_TRACK,
    ExifInterface.TAG_GPS_IMG_DIRECTION_REF, ExifInterface.TAG_GPS_IMG_DIRECTION, ExifInterface.TAG_GPS_MAP_DATUM,
    ExifInterface.TAG_GPS_DEST_LATITUDE_REF, ExifInterface.TAG_GPS_DEST_LATITUDE, ExifInterface.TAG_GPS_DEST_LONGITUDE_REF,
    ExifInterface.TAG_GPS_DEST_LONGITUDE, ExifInterface.TAG_GPS_DEST_BEARING_REF, ExifInterface.TAG_GPS_DEST_BEARING,
    ExifInterface.TAG_GPS_DEST_DISTANCE_REF, ExifInterface.TAG_GPS_DEST_DISTANCE, ExifInterface.TAG_GPS_PROCESSING_METHOD,
    ExifInterface.TAG_GPS_AREA_INFORMATION, ExifInterface.TAG_GPS_DATESTAMP, ExifInterface.TAG_GPS_DIFFERENTIAL, ExifInterface.TAG_GPS_H_POSITIONING_ERROR,
)

private val XmpGpsAttribute = Regex("""\s*exif:GPS[A-Za-z0-9]+="[^"]*"""")
private val XmpGpsElement = Regex("""<exif:GPS[^>]*>.*?</exif:GPS[^>]*>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

fun withoutGps(xmp: String) = XmpGpsElement.replace(XmpGpsAttribute.replace(xmp, ""), "")

// The rest of the file stays as it is
fun removeLocation(exif: ExifInterface) {
    GpsTags.forEach { exif.setAttribute(it, null) }
    val xmp = exif.getAttribute(ExifInterface.TAG_XMP)
    if (!xmp.isNullOrEmpty()) {
        exif.setAttribute(ExifInterface.TAG_XMP, withoutGps(xmp))
    }
}

// A JPEG with nothing but its picture, its colors and which side is up; null when it can't be read
fun strippedJpeg(bytes: ByteArray, target: File): File? {
    val clean = JpegMetadataStripper.strip(bytes) ?: return null
    val orientation = ExifInterface(bytes.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    target.writeBytes(clean)
    if (orientation != ExifInterface.ORIENTATION_NORMAL && orientation != ExifInterface.ORIENTATION_UNDEFINED) {
        ExifInterface(target).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
            saveAttributes()
        }
    }
    return target
}

// A copy for sharing. Null for videos and GIFs, which this can't clean: better not shared than shared with the place in it.
fun cleanCopy(context: Context, photo: Photo, folder: File): File? {
    if (photo.isVideo || photo.mime == "image/gif") {
        return null
    }
    // The name may tell the date too, but people look for their photos by it
    val base = photo.name.substringBeforeLast('.').ifEmpty { "photo" }
    folder.mkdirs()
    return try {
        if (photo.mime == "image/jpeg") {
            strippedJpeg(context.readBytes(photo.uri), File(folder, "$base.jpg"))
        } else {
            // Drawn anew, so nothing else can be in it
            val mime = if (photo.mime == "image/png") "image/png" else "image/jpeg"
            val bitmap = readSource(context, photo.uri, photo.mime).bitmap
            File(folder, if (mime == "image/png") "$base.png" else "$base.jpg").apply { outputStream().use { compress(bitmap, mime, it) } }
        }
    } catch (e: IOException) {
        Log.w("Gallery", "Can't clean ${photo.mime}", e)
        null
    } catch (e: RuntimeException) {
        Log.w("Gallery", "Can't clean ${photo.mime}", e)
        null
    } catch (e: OutOfMemoryError) {
        Log.w("Gallery", "Too big to clean", e)
        null
    }
}
