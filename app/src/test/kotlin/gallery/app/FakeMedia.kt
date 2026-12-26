package gallery.app

import android.app.PendingIntent
import android.content.ClipData
import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

// Stands in for Android's media index
class FakeMedia : ContentProvider() {
    val rows = ArrayList<MutableMap<String, Any?>>()
    private var lastId = 0L

    // Landscapes in color, for the pictures in the README
    var isColorful = false

    fun add(
        name: String,
        folder: String,
        taken: Long,
        mime: String = "image/jpeg",
        duration: Long = 0,
        favorite: Boolean = false,
        trashed: Boolean = false,
        size: Long = 1_234_567L,
        noMedia: Boolean = false,
    ): Long {
        val id = ++lastId
        rows += mutableMapOf(
            FileColumns._ID to id,
            FileColumns.MEDIA_TYPE to if (noMedia) FileColumns.MEDIA_TYPE_NONE else if (mime.startsWith("video/")) FileColumns.MEDIA_TYPE_VIDEO else FileColumns.MEDIA_TYPE_IMAGE,
            FileColumns.DISPLAY_NAME to name,
            FileColumns.BUCKET_ID to folder.hashCode().toLong(),
            FileColumns.BUCKET_DISPLAY_NAME to folder.trim('/').substringAfterLast('/'),
            FileColumns.RELATIVE_PATH to folder,
            FileColumns.VOLUME_NAME to MediaStore.VOLUME_EXTERNAL_PRIMARY,
            FileColumns.MIME_TYPE to mime,
            FileColumns.DATE_TAKEN to taken,
            FileColumns.DATE_MODIFIED to taken / 1000,
            FileColumns.SIZE to size,
            FileColumns.WIDTH to 1200,
            FileColumns.HEIGHT to 900,
            FileColumns.DURATION to duration,
            FileColumns.IS_FAVORITE to if (favorite) 1 else 0,
            FileColumns.IS_TRASHED to if (trashed) 1 else 0,
        )
        return id
    }

    fun changed() = context!!.contentResolver.notifyChange(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, null)

    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<String>?, queryArgs: Bundle?, cancellationSignal: CancellationSignal?): Cursor {
        val columns = projection ?: rows.flatMap { it.keys }.distinct().toTypedArray()
        val id = uri.lastPathSegment?.toLongOrNull()
        return MatrixCursor(columns).apply {
            for (row in rows) {
                if (id == null || row[FileColumns._ID] == id) {
                    addRow(columns.map { row[it] })
                }
            }
        }
    }

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor =
        query(uri, projection, null, null)

    override fun getType(uri: Uri): String? = rows.find { it[FileColumns._ID] == uri.lastPathSegment?.toLongOrNull() }?.get(FileColumns.MIME_TYPE) as String?

    override fun insert(uri: Uri, values: ContentValues?): Uri {
        val name = values!!.getAsString(FileColumns.DISPLAY_NAME)
        val id = add(name, values.getAsString(FileColumns.RELATIVE_PATH), values.getAsLong(FileColumns.DATE_TAKEN) ?: 0, values.getAsString(FileColumns.MIME_TYPE))
        file(id).delete()
        return ContentUris.withAppendedId(uri, id)
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?) = if (rows.removeAll { it[FileColumns._ID] == ContentUris.parseId(uri) }) 1 else 0

    // A phone with a slow card: each move to another folder waits for a permit
    @Volatile
    var slowly: Semaphore? = null

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int {
        if (values!!.containsKey(FileColumns.RELATIVE_PATH)) slowly?.tryAcquire(20, TimeUnit.SECONDS)
        change(uri, values)
        return 1
    }

    private fun change(uri: Uri, change: ContentValues) {
        val values = ContentValues(change)
        val row = rows.first { it[FileColumns._ID] == ContentUris.parseId(uri) }
        if (values.containsKey(FileColumns.RELATIVE_PATH) || values.containsKey(FileColumns.DISPLAY_NAME) || values.getAsInteger(FileColumns.IS_TRASHED) == 0) {
            // As Android does it: "Lake (1).jpg" when there is a "Lake.jpg" already. In the bin files have other names.
            val path = values.getAsString(FileColumns.RELATIVE_PATH) ?: row[FileColumns.RELATIVE_PATH]
            val name = values.getAsString(FileColumns.DISPLAY_NAME) ?: row[FileColumns.DISPLAY_NAME] as String
            fun isTaken(name: String) = rows.any { it !== row && it[FileColumns.IS_TRASHED] == 0 && it[FileColumns.RELATIVE_PATH] == path && it[FileColumns.DISPLAY_NAME] == name }
            val free = generateSequence(0) { it + 1 }.map { if (it == 0) name else "${name.substringBeforeLast('.')} ($it).${name.substringAfterLast('.')}" }.first { !isTaken(it) }
            if (free != name) values.put(FileColumns.DISPLAY_NAME, free)
        }
        for (name in values.keySet()) {
            row[name] = values.get(name)
        }
        values.getAsString(FileColumns.RELATIVE_PATH)?.let {
            row[FileColumns.BUCKET_ID] = it.hashCode().toLong()
            row[FileColumns.BUCKET_DISPLAY_NAME] = it.trim('/').substringAfterLast('/')
        }
    }

    // What Android would ask the user, in the order it was asked. The tests answer with yes.
    val asked = ArrayList<String>()

    // Android can't even ask
    @Volatile
    var refuses = false

    // It asks, the user says yes, and still nothing happens
    @Volatile
    var fails = false

    @Suppress("DEPRECATION")
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        if (refuses) throw IllegalArgumentException("Not found")
        asked += method
        val clip = extras!!.getParcelable<ClipData>("clip_data")!!
        val values = extras.getParcelable<ContentValues>("content_values")
        for (i in 0 until clip.itemCount) {
            if (fails) break
            val uri = clip.getItemAt(i).uri
            if (method == "create_delete_request") rows.removeAll { it[FileColumns._ID] == ContentUris.parseId(uri) }
            if (method == "create_trash_request" || method == "create_favorite_request") change(uri, values!!)
        }
        return Bundle().apply { putParcelable("result", PendingIntent.getActivity(context, 0, Intent(), PendingIntent.FLAG_IMMUTABLE)) }
    }

    // A drawn landscape in shades of gray, a little different for each photo.
    // One at a time, or another thread reads a half written file.
    @Synchronized
    fun file(id: Long): File {
        val file = File(context!!.cacheDir, "photo-$id.jpg")
        if (!file.exists()) {
            val image = Bitmap.createBitmap(1200, 900, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(image)
            if (isColorful) {
                drawLandscape(canvas, id)
                file.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                return file
            }
            val shade = (60 + id * 37 % 130).toInt()
            canvas.drawColor(Color.rgb(shade, shade, shade + 8))
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.color = Color.rgb(shade + 50, shade + 50, shade + 45)
            canvas.drawCircle(250f + id * 131 % 700, 260f, 90f, paint)
            paint.color = Color.rgb(shade / 2, shade / 2 + 6, shade / 2)
            canvas.drawRect(0f, 560f + id * 53 % 160, 1200f, 900f, paint)
            file.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        }
        return file
    }

    // A card that can only be read
    @Volatile
    var isReadOnly = false

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
        if (isReadOnly && 'w' in mode) throw FileNotFoundException("Read only") else ParcelFileDescriptor.open(file(uri.lastPathSegment!!.toLong()), if ('w' in mode) ParcelFileDescriptor.parseMode("rwt".takeIf { mode == "w" } ?: mode) else ParcelFileDescriptor.MODE_READ_ONLY)

    override fun openTypedAssetFile(uri: Uri, mimeTypeFilter: String, opts: Bundle?): AssetFileDescriptor =
        AssetFileDescriptor(openFile(uri, "r"), 0, AssetFileDescriptor.UNKNOWN_LENGTH)
}
