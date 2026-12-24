// Formats that can't be shown in tiles are read as a whole: AVIF by Android, JPEG XL by its own library
package gallery.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.runtime.Immutable
import coil3.Image
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.key.Keyer
import coil3.request.Options
import com.awxkee.jxlcoder.JxlAnimatedImage
import com.awxkee.jxlcoder.JxlCoder
import java.io.IOException
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// More than that may not fit into memory
private const val LARGEST_FILE = 200_000_000L
private const val LONGEST_SIDE = 4096

@Immutable
data class WholePicture(val uri: Uri, val modified: Long, val isJxl: Boolean)

private const val JXL = "image/jxl"
private const val AVIF = "image/avif"

// What the image loader gets for the large view
fun Photo.picture(): Any = if (mime == JXL || mime == AVIF) WholePicture(uri, modified, mime == JXL) else uri

class WholePictureKeyer : Keyer<WholePicture> {
    override fun key(data: WholePicture, options: Options) = "${data.uri}/${data.modified}"
}

class WholePictureFetcher(private val picture: WholePicture, private val options: Options) : Fetcher {
    override suspend fun fetch(): FetchResult = withContext(Dispatchers.IO) {
        val image = if (picture.isJxl) readJxl(options.context, picture.uri) else readBitmap(options.context, picture.uri, LONGEST_SIDE).asImage()
        ImageFetchResult(image, isSampled = false, dataSource = DataSource.DISK)
    }

    class Factory : Fetcher.Factory<WholePicture> {
        override fun create(data: WholePicture, options: Options, imageLoader: ImageLoader): Fetcher = WholePictureFetcher(data, options)
    }
}

@Throws(IOException::class)
fun Context.readBytes(uri: Uri): ByteArray {
    val length = contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: throw IOException("Can't open $uri")
    if (length > LARGEST_FILE) {
        throw IOException("Too large: $length bytes")
    }
    return contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw IOException("Can't open $uri")
}

// Turned the right way up, and no side longer than asked for
@Throws(IOException::class)
fun readBitmap(context: Context, uri: Uri, longest: Int, mutable: Boolean = false): Bitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
        val scale = longest.toFloat() / max(info.size.width, info.size.height)
        if (scale < 1) {
            decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
        }
        if (mutable) {
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.isMutableRequired = true
        }
    }

@Throws(IOException::class)
fun readJxlBitmap(context: Context, uri: Uri, longest: Int): Bitmap = decodeJxl(context.readBytes(uri), longest)

private fun decodeJxl(bytes: ByteArray, longest: Int): Bitmap {
    val size = JxlCoder.getSize(bytes) ?: throw IOException("Not a JPEG XL")
    val scale = longest.toFloat() / max(size.width, size.height)
    return if (scale >= 1) JxlCoder.decode(bytes) else JxlCoder.decodeSampled(bytes, (size.width * scale).toInt().coerceAtLeast(1), (size.height * scale).toInt().coerceAtLeast(1))
}

private fun readJxl(context: Context, uri: Uri): Image {
    val bytes = context.readBytes(uri)
    val animated = JxlAnimatedImage(bytes)
    if (animated.numberOfFrames > 1) {
        return JxlAnimatedDrawable(animated, 1600).asImage()
    }
    animated.close()
    return decodeJxl(bytes, LONGEST_SIDE).asImage()
}
