package gallery.app

import android.content.ContentProvider
import android.content.ContentValues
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

// Stands in for Android's media index
class FakeMedia : ContentProvider() {
    val rows = ArrayList<MutableMap<String, Any?>>()

    fun add(
        name: String,
        folder: String,
        taken: Long,
        mime: String = "image/jpeg",
        duration: Long = 0,
        favorite: Boolean = false,
        trashed: Boolean = false,
    ): Long {
        val id = rows.size + 1L
        rows += mutableMapOf(
            FileColumns._ID to id,
            FileColumns.MEDIA_TYPE to if (mime.startsWith("video/")) FileColumns.MEDIA_TYPE_VIDEO else FileColumns.MEDIA_TYPE_IMAGE,
            FileColumns.DISPLAY_NAME to name,
            FileColumns.BUCKET_ID to folder.hashCode().toLong(),
            FileColumns.BUCKET_DISPLAY_NAME to folder.trim('/').substringAfterLast('/'),
            FileColumns.RELATIVE_PATH to folder,
            FileColumns.VOLUME_NAME to MediaStore.VOLUME_EXTERNAL_PRIMARY,
            FileColumns.MIME_TYPE to mime,
            FileColumns.DATE_TAKEN to taken,
            FileColumns.DATE_MODIFIED to taken / 1000,
            FileColumns.SIZE to 1_234_567L,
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
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?) = 0

    // A drawn landscape in shades of gray, a little different for each photo
    private fun file(id: Long): File {
        val file = File(context!!.cacheDir, "photo-$id.jpg")
        if (!file.exists()) {
            val image = Bitmap.createBitmap(1200, 900, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(image)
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

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(file(uri.lastPathSegment!!.toLong()), ParcelFileDescriptor.MODE_READ_ONLY)

    override fun openTypedAssetFile(uri: Uri, mimeTypeFilter: String, opts: Bundle?): AssetFileDescriptor =
        AssetFileDescriptor(openFile(uri, "r"), 0, AssetFileDescriptor.UNKNOWN_LENGTH)
}
