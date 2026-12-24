package gallery.app.data

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

// Cuts out a part into a new file beside the original. Call it on the main thread.
@OptIn(UnstableApi::class)
suspend fun trimVideo(context: Context, changes: Changes, video: Photo, from: Long, to: Long): Boolean {
    val file = File(context.cacheDir, "trim/video.mp4").apply { parentFile?.mkdirs() }
    try {
        val item = MediaItem.Builder()
            .setUri(video.uri)
            .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(from).setEndPositionMs(to).build())
            .build()
        val isDone = suspendCancellableCoroutine { continuation ->
            val transformer = Transformer.Builder(context)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) = continuation.resume(true)

                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        Log.w("Gallery", "The video can't be cut", exportException)
                        continuation.resume(false)
                    }
                })
                .build()
            continuation.invokeOnCancellation { transformer.cancel() }
            transformer.start(EditedMediaItem.Builder(item).build(), file.path)
        }
        return isDone && addFile(changes, video, newName(video, "cut", "mp4"), "video/mp4", file)
    } finally {
        file.delete()
    }
}

// The video of a motion photo as a file of its own
suspend fun saveClip(context: Context, changes: Changes, photo: Photo, clip: Clip): Boolean {
    val file = File(context.cacheDir, "motion/save.mp4")
    try {
        val isThere = withContext(Dispatchers.IO) { MotionPhoto.extract(context, photo.uri, clip, file) } != null
        return isThere && addFile(changes, photo, newName(photo, "motion", "mp4"), "video/mp4", file)
    } finally {
        file.delete()
    }
}

private suspend fun addFile(changes: Changes, beside: Photo, name: String, mime: String, file: File): Boolean = withContext(Dispatchers.IO) {
    try {
        changes.create(name, mime, placeBeside(beside, changes.seesAll), beside.taken) { output -> file.inputStream().use { it.copyTo(output) } } != null
    } catch (e: IOException) {
        Log.w("Gallery", "The new video was not saved", e)
        false
    } catch (e: RuntimeException) {
        Log.w("Gallery", "The new video was not saved", e)
        false
    }
}.also { changes.refresh() }

// The picture that is shown at that moment, as a photo
suspend fun saveFrame(context: Context, changes: Changes, video: Photo, at: Long): Boolean = withContext(Dispatchers.IO) {
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(context, video.uri)
        val image: Bitmap = retriever.getFrameAtTime(at * 1000, MediaMetadataRetriever.OPTION_CLOSEST) ?: return@withContext false
        // A video can't tell photos where they go: Movies is not for them
        val photo = video.copy(mime = "image/jpeg")
        changes.create(newName(video, clockTime(at).replace(':', '-'), "jpg"), "image/jpeg", placeBeside(photo, changes.seesAll), video.taken + at) { compress(image, "image/jpeg", it) } != null
    } catch (e: IOException) {
        Log.w("Gallery", "The frame was not saved", e)
        false
    } catch (e: RuntimeException) {
        Log.w("Gallery", "The frame was not saved", e)
        false
    } finally {
        retriever.release()
        changes.refresh()
    }
}
