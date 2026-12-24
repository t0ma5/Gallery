package gallery.app

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import gallery.app.data.Photo
import gallery.app.data.uriOf
import gallery.app.ui.GalleryScreens
import gallery.app.ui.Pick
import gallery.app.ui.clipOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Shows one photo of another app, or lets it have some of ours
class OutsideActivity : BaseActivity() {
    private var single by mutableStateOf<Photo?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pick = pickOf(intent)
        val uri = intent.data
        if (pick == null) {
            // Another app must not be able to name one of this app's own files
            if (uri == null || uri.scheme != ContentResolver.SCHEME_CONTENT) {
                finish()
                return
            }
            lifecycleScope.launch {
                single = withContext(Dispatchers.IO) { outsidePhoto(this@OutsideActivity, uri, intent.type) }
            }
        }
        setContent {
            Themed {
                if (pick != null) {
                    GalleryScreens(app, pick = pick, onPicked = ::give)
                } else {
                    single?.let { GalleryScreens(app, single = it, toEdit = isEdit(intent), onClose = ::finish) }
                }
            }
        }
    }

    private fun give(photos: List<Photo>) {
        val result = Intent().addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (photos.size == 1) {
            result.setDataAndType(photos[0].uri, photos[0].mime)
        }
        result.clipData = clipOf(photos.map { it.uri })
        setResult(RESULT_OK, result)
        finish()
    }
}

private fun isEdit(intent: Intent) = intent.action == Intent.ACTION_EDIT

fun pickOf(intent: Intent): Pick? {
    if (intent.action != Intent.ACTION_GET_CONTENT && intent.action != Intent.ACTION_PICK) {
        return null
    }
    val types = intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toList() ?: listOfNotNull(intent.type ?: intent.data?.toString())
    val images = types.any { "image" in it }
    val videos = types.any { "video" in it }
    // Any type at all: both
    return Pick(images || !videos, videos || !images, intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))
}

// A photo that came from another app. When it is one of the media index, its real entry is used, so it can be changed too.
fun outsidePhoto(context: Context, uri: Uri, type: String?): Photo {
    var name = uri.lastPathSegment.orEmpty().substringAfterLast('/')
    var size = 0L
    val resolver = context.contentResolver
    try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst()) {
                name = it.getString(0) ?: name
                size = it.getLong(1)
            }
        }
    } catch (_: RuntimeException) {
        // The other app doesn't tell; the photo itself may still open
    }
    val mime = try {
        resolver.getType(uri)
    } catch (_: RuntimeException) {
        null
    } ?: type ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.').lowercase()) ?: "image/*"
    val isVideo = mime.startsWith("video/")
    val id = uri.lastPathSegment?.toLongOrNull().takeIf { uri.authority == MediaStore.AUTHORITY }
    return Photo(
        id = id ?: -1,
        uri = if (id != null) uriOf(id, isVideo) else uri,
        name = name,
        folderId = 0,
        folder = "",
        path = "",
        volume = MediaStore.VOLUME_EXTERNAL_PRIMARY,
        mime = mime,
        taken = System.currentTimeMillis(),
        modified = 0,
        size = size,
        width = 0,
        height = 0,
        duration = 0,
        isFavorite = false,
    )
}
