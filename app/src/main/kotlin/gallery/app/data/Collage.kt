package gallery.app.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import kotlin.math.roundToInt

enum class Layout { SIDE, STACK, GRID }

// 2 to 4 pictures in one, with white lines between them. size: about how long the longer side of a picture gets.
fun collage(images: List<Bitmap>, layout: Layout, size: Int): Bitmap {
    val gap = (size / 100).coerceAtLeast(2)
    val places = when (layout) {
        Layout.SIDE -> {
            // All as high as each other
            var x = 0
            images.map { image ->
                val width = (size.toFloat() * image.width / image.height).roundToInt().coerceAtLeast(1)
                Rect(x, 0, x + width, size).also { x += width + gap }
            }
        }
        Layout.STACK -> {
            var y = 0
            images.map { image ->
                val height = (size.toFloat() * image.height / image.width).roundToInt().coerceAtLeast(1)
                Rect(0, y, size, y + height).also { y += height + gap }
            }
        }
        Layout.GRID -> gridPlaces(images.size, size, gap)
    }
    val width = places.maxOf { it.right }
    val height = places.maxOf { it.bottom }
    // Panoramas beside each other could get far too wide for the memory
    val scale = minOf(1f, 8000f / maxOf(width, height))
    val out = Bitmap.createBitmap((width * scale).roundToInt().coerceAtLeast(1), (height * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawColor(Color.WHITE)
    canvas.scale(scale, scale)
    val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    images.zip(places).forEach { (image, place) -> canvas.drawBitmap(image, middleOf(image, place), place, paint) }
    return out
}

// 3 pictures: a wide one above two
private fun gridPlaces(count: Int, size: Int, gap: Int): List<Rect> {
    val far = size + gap
    val end = far + size
    val small = listOf(Rect(0, 0, size, size), Rect(far, 0, end, size), Rect(0, far, size, end), Rect(far, far, end, end))
    return if (count == 3) listOf(Rect(0, 0, end, size)) + small.drop(2) else small.take(count)
}

// The part of the image that has the shape of its place
private fun middleOf(image: Bitmap, place: Rect): Rect {
    val scale = minOf(image.width.toFloat() / place.width(), image.height.toFloat() / place.height())
    val width = (place.width() * scale).roundToInt().coerceIn(1, image.width)
    val height = (place.height() * scale).roundToInt().coerceIn(1, image.height)
    val left = (image.width - width) / 2
    val top = (image.height - height) / 2
    return Rect(left, top, left + width, top + height)
}
