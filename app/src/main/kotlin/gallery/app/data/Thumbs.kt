package gallery.app.data

import android.net.Uri
import android.os.CancellationSignal
import android.util.Size
import androidx.compose.runtime.Immutable
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.key.Keyer
import coil3.request.Options
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

// The small picture of a photo or a video. Android makes and keeps these itself, far faster than reading the whole file.
@Immutable
data class Thumb(val uri: Uri, val modified: Long, val side: Int) {
    val key get() = "$uri/$modified/$side"
}

fun Photo.thumb(side: Int) = Thumb(uri, modified, side)

class ThumbKeyer : Keyer<Thumb> {
    override fun key(data: Thumb, options: Options) = data.key
}

class ThumbFetcher(private val thumb: Thumb, private val options: Options) : Fetcher {
    override suspend fun fetch(): FetchResult = withContext(Dispatchers.IO) {
        val bitmap = suspendCancellableCoroutine { continuation ->
            // Scrolling fast past a photo stops its work
            val signal = CancellationSignal()
            continuation.invokeOnCancellation { signal.cancel() }
            continuation.resumeWith(
                runCatching {
                    val resolver = options.context.contentResolver
                    // Android knows JPEG XL by name but can't draw it
                    if (resolver.getType(thumb.uri) == "image/jxl") {
                        readJxlBitmap(options.context, thumb.uri, thumb.side)
                    } else {
                        resolver.loadThumbnail(thumb.uri, Size(thumb.side, thumb.side), signal)
                    }
                },
            )
        }
        ImageFetchResult(bitmap.asImage(), isSampled = true, dataSource = DataSource.DISK)
    }

    class Factory : Fetcher.Factory<Thumb> {
        override fun create(data: Thumb, options: Options, imageLoader: ImageLoader): Fetcher = ThumbFetcher(data, options)
    }
}
