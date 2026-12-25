package gallery.app.data

import android.Manifest.permission.READ_EXTERNAL_STORAGE
import android.Manifest.permission.READ_MEDIA_IMAGES
import android.Manifest.permission.READ_MEDIA_VIDEO
import android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Access { NONE, SOME, ALL }

// Android's media index. It is read as a whole, which takes well under a second even for 20,000 photos, and again when it changes.
class Library(private val context: Context, private val scope: CoroutineScope, private val settings: Settings) {
    // Null until it was read for the first time. Newest first.
    var photos by mutableStateOf<List<Photo>?>(null)
        private set
    var bin by mutableStateOf<List<Photo>>(emptyList())
        private set

    // From folders with a .nomedia file, when they are to be shown. They are kept apart, so only the folders have them.
    var noMedia by mutableStateOf<List<Photo>>(emptyList())
        private set
    val allPhotos get() = photos.orEmpty() + noMedia
    var access by mutableStateOf(readAccess())
        private set

    // Access to all files: photos can go to any folder, and Android doesn't ask before each change. Known once a screen is shown.
    var seesAll by mutableStateOf(false)
        private set

    private val changes = Channel<Unit>(Channel.CONFLATED)
    private var isStarted = false

    private fun readAccess(): Access {
        fun has(permission: String) = context.checkSelfPermission(permission) == PERMISSION_GRANTED
        return when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU -> if (has(READ_EXTERNAL_STORAGE)) Access.ALL else Access.NONE
            has(READ_MEDIA_IMAGES) && has(READ_MEDIA_VIDEO) -> Access.ALL
            has(READ_MEDIA_IMAGES) || has(READ_MEDIA_VIDEO) -> Access.SOME
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && has(READ_MEDIA_VISUAL_USER_SELECTED) -> Access.SOME
            else -> Access.NONE
        }
    }

    // Each time the app comes to the front: access may have changed in the settings
    fun refresh() {
        seesAll = Environment.isExternalStorageManager()
        // Whoever turns it off later knows it already
        if (seesAll && !settings.askedAll) settings.askedAll = true
        // Nobody allowed it, so it must not begin some day later by itself
        if (!seesAll && settings.noMedia) settings.noMedia = false
        access = if (seesAll) Access.ALL else readAccess()
        if (access == Access.NONE) {
            photos = null
            bin = emptyList()
            noMedia = emptyList()
            return
        }
        if (!isStarted) {
            isStarted = true
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    changes.trySend(Unit)
                }
            }
            context.contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer)
            context.contentResolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, observer)
            // For folders with a .nomedia file
            context.contentResolver.registerContentObserver(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), true, observer)
            scope.launch {
                for (change in changes) {
                    read()
                    // A camera burst or a big delete reports every single file
                    withContext(Dispatchers.Default) { delay(400) }
                }
            }
        }
        changes.trySend(Unit)
    }

    private suspend fun read() {
        // Only with access to all files Android tells of them
        val withNoMedia = settings.noMedia && seesAll
        val (kept, trashed, unlisted) = withContext(Dispatchers.IO) { queryAll(context.contentResolver, withNoMedia) } ?: return
        if (unlisted != noMedia) {
            noMedia = unlisted
        }
        if (kept != photos) {
            photos = kept
        }
        if (trashed != bin) {
            bin = trashed
        }
    }

    // For the widget, which has no screen that waits for them
    suspend fun load(): List<Photo> = withContext(Dispatchers.IO) { queryAll(context.contentResolver, false) }?.kept.orEmpty()

    // Shown at once, before Android has reported the change
    fun replace(change: (Photo) -> Photo?) {
        photos = photos?.mapNotNull(change)
        noMedia = noMedia.mapNotNull(change)
    }
}

private val Columns = arrayOf(
    FileColumns._ID,
    FileColumns.MEDIA_TYPE,
    FileColumns.DISPLAY_NAME,
    FileColumns.BUCKET_ID,
    FileColumns.BUCKET_DISPLAY_NAME,
    FileColumns.RELATIVE_PATH,
    FileColumns.VOLUME_NAME,
    FileColumns.MIME_TYPE,
    FileColumns.DATE_TAKEN,
    FileColumns.DATE_MODIFIED,
    FileColumns.SIZE,
    FileColumns.WIDTH,
    FileColumns.HEIGHT,
    FileColumns.DURATION,
    FileColumns.IS_FAVORITE,
    FileColumns.IS_TRASHED,
)

fun uriOf(id: Long, isVideo: Boolean): Uri =
    ContentUris.withAppendedId(if (isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)

private data class Found(val kept: List<Photo>, val trashed: List<Photo>, val noMedia: List<Photo>)

private const val MEDIA = "${FileColumns.MEDIA_TYPE} IN (${FileColumns.MEDIA_TYPE_IMAGE}, ${FileColumns.MEDIA_TYPE_VIDEO})"

// Android lists what is in folders with a .nomedia file too, only not as photos
private const val NO_MEDIA =
    "${FileColumns.MEDIA_TYPE} = ${FileColumns.MEDIA_TYPE_NONE} AND (${FileColumns.MIME_TYPE} LIKE 'image/%' OR ${FileColumns.MIME_TYPE} LIKE 'video/%')"

// null when the index can't be read right now, for example while an SD card is taken out
private fun queryAll(resolver: ContentResolver, withNoMedia: Boolean): Found? {
    val query = Bundle().apply {
        putString(ContentResolver.QUERY_ARG_SQL_SELECTION, if (withNoMedia) "$MEDIA OR $NO_MEDIA" else MEDIA)
        putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
    }
    return try {
        resolver.query(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), Columns, query, null)?.use { cursor ->
            val kept = ArrayList<Photo>(cursor.count)
            val trashed = ArrayList<Photo>()
            val noMedia = ArrayList<Photo>()
            while (cursor.moveToNext()) {
                val photo = readPhoto(cursor)
                // Folders with a dot are where apps keep their leftovers, for example small pictures
                if (photo.isNoMedia && (!withNoMedia || photo.path.startsWith('.') || "/." in photo.path || photo.name.startsWith('.'))) continue
                val list = when {
                    cursor.getInt(Columns.lastIndex) == 1 -> trashed
                    photo.isNoMedia -> noMedia
                    else -> kept
                }
                list += photo
            }
            val newestFirst = compareByDescending<Photo> { it.taken }.thenByDescending { it.id }
            Found(kept.sortedWith(newestFirst), trashed.sortedWith(newestFirst), noMedia.sortedWith(newestFirst))
        }
    } catch (e: RuntimeException) {
        // SecurityException, or the provider was restarted in the middle of it
        Log.w("Gallery", "The media index can't be read", e)
        null
    }
}

// The columns are read by their place in Columns: looking up names 16 times per photo would be slow
private fun readPhoto(cursor: Cursor): Photo {
    val id = cursor.getLong(0)
    val type = cursor.getInt(1)
    val isNoMedia = type == FileColumns.MEDIA_TYPE_NONE
    val isVideo = type == FileColumns.MEDIA_TYPE_VIDEO || isNoMedia && cursor.getString(7).orEmpty().startsWith("video/")
    val modified = cursor.getLong(9)
    val path = cursor.getString(5).orEmpty()
    return Photo(
        id = id,
        // Android knows them only as files
        uri = if (isNoMedia) MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL, id) else uriOf(id, isVideo),
        name = cursor.getString(2).orEmpty(),
        folderId = cursor.getLong(3),
        // A file at the very top has no folder
        folder = cursor.getString(4) ?: path.trim('/').substringAfterLast('/').ifEmpty { "/" },
        path = path,
        volume = cursor.getString(6) ?: MediaStore.VOLUME_EXTERNAL_PRIMARY,
        mime = cursor.getString(7) ?: if (isVideo) "video/*" else "image/*",
        taken = cursor.getLong(8).takeIf { it > 0 } ?: (modified * 1000),
        modified = modified,
        size = cursor.getLong(10),
        width = cursor.getInt(11),
        height = cursor.getInt(12),
        duration = cursor.getLong(13),
        isFavorite = cursor.getInt(14) == 1,
        isNoMedia = isNoMedia,
    )
}
