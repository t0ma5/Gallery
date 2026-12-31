// Two photos at once. Zooming and moving one does the same to the other, to see which one is sharp.
package gallery.app.ui

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import gallery.app.GalleryApp
import gallery.app.R
import gallery.app.data.Access
import gallery.app.data.Photo
import gallery.app.data.readBitmap
import gallery.app.data.readJxlBitmap
import gallery.app.data.thumb
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// All of a photo of 12 megapixels. Two larger ones may not fit into memory.
private const val LONGEST = 4096

private const val CLOSER = 3f

// ids: two or more photos. With more, each side can go on to the next one.
@Composable
fun CompareScreen(app: GalleryApp, actions: PhotoActions, ids: List<Long>, onClose: () -> Unit) {
    if (app.library.access == Access.NONE) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val listed = app.library.photos ?: return
    val noMedia = app.library.noMedia
    val photos = remember(ids, listed, noMedia) {
        val byId = (listed + noMedia).associateBy { it.id }
        ids.mapNotNull(byId::get)
    }
    // One of two went to the bin
    if (photos.size < 2) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    var firstId by remember(ids) { mutableLongStateOf(ids[0]) }
    var secondId by remember(ids) { mutableLongStateOf(ids[1]) }
    val first = photos.find { it.id == firstId } ?: photos.first { it.id != secondId }
    val second = photos.find { it.id == secondId && it.id != first.id } ?: photos.first { it.id != first.id }
    var look by remember(ids) { mutableStateOf(Look()) }
    // With more than two the next photo comes in its place, and an impatient second tap would mean that one
    var isDeleting by remember { mutableStateOf(false) }
    // Not the one on the other side
    fun nextTo(photo: Photo, other: Photo): Photo {
        val at = photos.indexOf(photo)
        return (1..photos.size).map { photos[(at + it) % photos.size] }.first { it.id != other.id }
    }
    ToolScreen(stringResource(R.string.compare), onClose) {
        val hasMore = photos.size > 2
        val nextFirst = {
            secondId = second.id
            firstId = nextTo(first, second).id
        }
        val nextSecond = {
            firstId = first.id
            secondId = nextTo(second, first).id
        }
        val delete = { photo: Photo ->
            isDeleting = true
            actions.toBin(listOf(photo)) { isDeleting = false }
        }
        // One layout for both ways to hold the phone: the photos would be read again otherwise
        Layout({
            Side(first, { look }, { look = it }, !isDeleting, { delete(first) }, nextFirst.takeIf { hasMore })
            Side(second, { look }, { look = it }, !isDeleting, { delete(second) }, nextSecond.takeIf { hasMore })
        }, Modifier.weight(1f).fillMaxWidth().navigationBarsPadding()) { sides, space ->
            val isWide = space.maxWidth > space.maxHeight
            val gap = 1.dp.roundToPx()
            val width = if (isWide) (space.maxWidth - gap) / 2 else space.maxWidth
            val height = if (isWide) space.maxHeight else space.maxHeight / 2
            val (one, other) = sides.map { it.measure(Constraints.fixed(width, height)) }
            layout(space.maxWidth, space.maxHeight) {
                one.place(0, 0)
                if (isWide) other.place(width + gap, 0) else other.place(0, height)
            }
        }
    }
}

// look is only read while drawing and by the fingers, so nothing else is worked out again while they move
@Composable
private fun Side(photo: Photo, look: () -> Look, onLook: (Look) -> Unit, canDelete: Boolean, onDelete: () -> Unit, onNext: (() -> Unit)?) {
    Column {
        key(photo.id) { Picture(photo, look, onLook, Modifier.weight(1f).fillMaxWidth()) }
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = SidePadding, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(photo.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                Text(sizeAndPlace(photo), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            }
            if (onNext != null) {
                val label = stringResource(R.string.next_instead, photo.name)
                LineButton(stringResource(R.string.next), onNext, Modifier.padding(start = 12.dp).semantics { contentDescription = label })
            }
            IconAction(R.drawable.ic_delete, stringResource(R.string.delete_named, photo.name), onDelete, enabled = canDelete)
        }
    }
}

@Composable
private fun Picture(photo: Photo, look: () -> Look, onLook: (Look) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val label = stringResource(R.string.photo_label, photo.name)
    var hasFailed by remember(photo.uri, photo.modified) { mutableStateOf(false) }
    val bitmap by produceState<Bitmap?>(null, photo.uri, photo.modified) {
        value = withContext(Dispatchers.IO) {
            try {
                if (photo.mime == "image/jxl") readJxlBitmap(context, photo.uri, LONGEST) else readBitmap(context, photo.uri, LONGEST)
            } catch (e: IOException) {
                Log.w("Gallery", "Can't compare this", e)
                null
            } catch (e: RuntimeException) {
                Log.w("Gallery", "Can't compare this", e)
                null
            } catch (e: OutOfMemoryError) {
                Log.w("Gallery", "Too big to compare", e)
                null
            }
        }
        hasFailed = value == null
    }
    val lookNow by rememberUpdatedState(look)
    val change by rememberUpdatedState(onLook)
    fun moved(area: IntSize, zoom: Float, at: Offset, by: Offset) {
        val image = bitmap ?: return
        val width = area.width.toFloat()
        val height = area.height.toFloat()
        val now = lookNow()
        change(now.moved(now.placeOf(image.width, image.height, width, height), width, height, zoom, at, by))
    }
    Box(
        modifier
            .clipToBounds()
            .semantics { contentDescription = label }
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { at -> if (lookNow().zoom > 1f) change(Look()) else moved(size, CLOSER, at, Offset.Zero) }) }
            .pointerInput(Unit) { detectTransformGestures { at, by, zoom, _ -> moved(size, zoom, at, by) } },
        Alignment.Center,
    ) {
        val image = bitmap
        if (image == null) {
            AsyncImage(photo.thumb(512), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        } else {
            val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
            Canvas(Modifier.fillMaxSize()) {
                val place = look().placeOf(image.width, image.height, size.width, size.height)
                drawIntoCanvas { it.nativeCanvas.drawBitmap(image, null, place, paint) }
            }
        }
        if (hasFailed) Text(stringResource(R.string.cant_show), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}

// Where a photo is in its area. The middle is a part of the photo and not a number of pixels, so two photos of other sizes show the same.
fun Look.placeOf(width: Int, height: Int, areaWidth: Float, areaHeight: Float): RectF {
    val scale = minOf(areaWidth / width, areaHeight / height) * zoom
    val w = width * scale
    val h = height * scale
    val left = areaWidth / 2 - w * middleWithin(x, w, areaWidth)
    val top = areaHeight / 2 - h * middleWithin(y, h, areaHeight)
    return RectF(left, top, left + w, top + h)
}
