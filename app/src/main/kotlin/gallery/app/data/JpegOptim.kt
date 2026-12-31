package gallery.app.data

import android.content.Context
import androidx.exifinterface.media.ExifInterface
import java.io.File

// Makes JPEG files smaller with jpegoptim and mozjpeg (see src/main/cpp). Date, camera and place stay.
object JpegOptim {
    private val isLoaded by lazy { runCatching { System.loadLibrary("jpegoptim-jni") }.isSuccess }

    // quality: -1 packs the same picture better, 0 to 100 also leaves out what is hardly seen. Returns the saved bytes, below 0 when it failed.
    @JvmStatic
    private external fun optimizeNative(path: String, tmpDir: String, quality: Int): Long

    // Returns how many bytes were saved; 0 when it can't get smaller, null when it went wrong
    fun optimize(context: Context, changes: Changes, photo: Photo, quality: Int): Long? {
        if (!isLoaded || !changes.seesLocation) {
            return null
        }
        val folder = File(context.cacheDir, "smaller").apply { mkdirs() }
        val work = File(folder, "work.jpg")
        try {
            changes.openOriginal(photo.uri).use { input -> work.outputStream().use { input.copyTo(it) } }
            // Ultra HDR and motion photos carry more behind the picture, which would be lost
            if (hasMore(work)) {
                return 0
            }
            val before = work.length()
            if (optimizeNative(work.path, folder.path + File.separator, quality.coerceIn(-1, 100)) < 0) {
                return null
            }
            val saved = before - work.length()
            if (saved <= 0 || work.length() == 0L) {
                return 0
            }
            ExifInterface(work).apply { if (keepDay(photo.taken)) saveAttributes() }
            if (work.length() >= before) return 0
            replaceContent(context, changes, photo.uri, work)
            return before - work.length()
        } finally {
            folder.deleteRecursively()
        }
    }

    fun hasMore(file: File): Boolean {
        val head = file.inputStream().use { input ->
            val bytes = ByteArray(256 * 1024)
            var count = 0
            while (count < bytes.size) {
                val read = input.read(bytes, count, bytes.size - count)
                if (read < 0) break
                count += read
            }
            String(bytes, 0, count, Charsets.ISO_8859_1)
        }
        return "MPF\u0000" in head || "hdrgm:" in head || "Container:Directory" in head || MotionPhoto.bytesFromEnd(head) != null
    }
}
