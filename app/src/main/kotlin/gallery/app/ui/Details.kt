// What is known about a photo
package gallery.app.ui

import android.Manifest.permission.ACCESS_MEDIA_LOCATION
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.provider.MediaStore
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.exifinterface.media.ExifInterface
import gallery.app.R
import gallery.app.data.Photo
import gallery.app.data.clockTime
import gallery.app.data.sizeName
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class PhotoDetails(val camera: String?, val exposure: String?, val location: DoubleArray?)

private val FullDate = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy, HH:mm", Locale.ENGLISH)

fun readDetails(context: Context, photo: Photo): PhotoDetails? {
    if (photo.isVideo) {
        return null
    }
    // Without this Android leaves the place out
    val canLocate = photo.uri.authority == MediaStore.AUTHORITY && context.checkSelfPermission(ACCESS_MEDIA_LOCATION) == PERMISSION_GRANTED
    return try {
        context.contentResolver.openInputStream(if (canLocate) MediaStore.setRequireOriginal(photo.uri) else photo.uri)?.use { detailsOf(ExifInterface(it)) }
    } catch (e: IOException) {
        Log.w("Gallery", "Can't read the details", e)
        null
    } catch (e: RuntimeException) {
        Log.w("Gallery", "Can't read the details", e)
        null
    }
}

fun detailsOf(exif: ExifInterface): PhotoDetails {
    val maker = exif.getAttribute(ExifInterface.TAG_MAKE)?.trim().orEmpty()
    val model = exif.getAttribute(ExifInterface.TAG_MODEL)?.trim().orEmpty()
    val time = exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0)
    val aperture = exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0)
    val iso = exif.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, 0)
    val length = exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, 0.0)
    val exposure = listOfNotNull(
        when {
            time <= 0 -> null
            time < 0.5 -> "1/${(1 / time).roundToInt()} s"
            else -> String.format(Locale.ENGLISH, "%.1f s", time)
        },
        if (aperture > 0) String.format(Locale.ENGLISH, "f/%.1f", aperture) else null,
        if (iso > 0) "ISO $iso" else null,
        if (length > 0) String.format(Locale.ENGLISH, "%.1f mm", length) else null,
    ).joinToString("  ")
    // Some cameras write 0, 0 when they don't know it
    val place = exif.latLong?.takeIf { it[0] != 0.0 || it[1] != 0.0 }
    val camera = if (model.startsWith(maker, ignoreCase = true)) model else "$maker $model"
    return PhotoDetails(camera.trim().ifEmpty { null }, exposure.ifEmpty { null }, place)
}

@Composable
fun DetailsBox(photo: Photo, tags: Set<String>, actions: PhotoActions, onClose: () -> Unit) {
    val context = LocalContext.current
    val details by produceState<PhotoDetails?>(null, photo.uri) { value = withContext(Dispatchers.IO) { readDetails(context, photo) } }
    val place = details?.location
    ActionBox(
        photo.name,
        null,
        onClose,
        listOfNotNull(
            place?.let { Action(stringResource(R.string.show_on_map)) { actions.showOnMap(it[0], it[1]) } },
            Action(stringResource(R.string.close), strong = true, onClick = onClose),
        ),
    ) {
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Detail(R.string.taken, Instant.ofEpochMilli(photo.taken).atZone(ZoneId.systemDefault()).format(FullDate))
                if (photo.path.isNotEmpty()) Detail(R.string.folder, photo.path.trimEnd('/'))
                val size = listOfNotNull(
                    if (photo.width > 0 && photo.height > 0) "${photo.width} × ${photo.height}" else null,
                    if (!photo.isVideo && photo.width > 0) String.format(Locale.ENGLISH, "%.1f MP", photo.width.toLong() * photo.height / 1e6) else null,
                    if (photo.isVideo) clockTime(photo.duration) else null,
                    if (photo.size > 0) sizeName(photo.size) else null,
                )
                if (size.isNotEmpty()) Detail(R.string.size, size.joinToString("  "))
                Detail(R.string.type, photo.mime.substringAfter('/').uppercase(Locale.ENGLISH))
                if (tags.isNotEmpty()) Detail(R.string.tags, tags.joinToString(", "))
                details?.camera?.let { Detail(R.string.camera, it) }
                details?.exposure?.let { Detail(R.string.exposure, it) }
                if (place != null) Detail(R.string.location, String.format(Locale.ENGLISH, "%.5f, %.5f", place[0], place[1]))
            }
        }
    }
}

@Composable
private fun Detail(name: Int, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Caps(stringResource(name), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
    }
}
