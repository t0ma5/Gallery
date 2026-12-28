// Makes edges in a photo clearer: each pixel gets further away from the average of those around it. Only the brightness is
// changed, so no colored lines appear.
package gallery.app.data

import android.graphics.Bitmap

private const val STRENGTH = 1.5f

// Pixels to each side. More in a large photo, so that the small one in the editor looks the same as the saved one.
private fun reachOf(width: Int, height: Int) = (maxOf(width, height) / 2000).coerceIn(1, 8)

// amount: 0 to 1. The bitmap itself is changed when that is possible.
fun sharpen(bitmap: Bitmap, amount: Float): Bitmap {
    if (amount <= 0f) return bitmap
    val image = if (bitmap.isMutable) bitmap else bitmap.copy(Bitmap.Config.ARGB_8888, true)
    val width = image.width
    val height = image.height
    val reach = reachOf(width, height)
    val count = (2 * reach + 1) * (2 * reach + 1)
    val factor = amount * STRENGTH / count
    val pixels = IntArray(width)
    // Only the brightness of the rows that are needed now: a second photo of 50 megapixels would not fit into memory
    val kept = Array(2 * reach + 2) { IntArray(width) }
    fun light(row: Int) = kept[row.coerceIn(0, height - 1) % kept.size]
    fun read(row: Int) {
        if (row >= height) return
        image.getPixels(pixels, 0, width, 0, row, width, 1)
        val to = kept[row % kept.size]
        for (x in 0 until width) to[x] = lightOf(pixels[x])
    }
    for (row in 0..reach) read(row)
    // For each column all rows from "reach" above to "reach" below
    val sums = IntArray(width)
    for (row in -reach..reach) {
        val from = light(row)
        for (x in 0 until width) sums[x] += from[x]
    }
    for (y in 0 until height) {
        image.getPixels(pixels, 0, width, 0, y, width, 1)
        val own = light(y)
        var around = 0
        for (x in -reach..reach) around += sums[x.coerceIn(0, width - 1)]
        for (x in 0 until width) {
            val change = ((own[x] * count - around) * factor).toInt()
            if (change != 0) {
                val pixel = pixels[x]
                pixels[x] = (pixel and (0xff shl 24)) or
                    (((pixel shr 16 and 0xff) + change).coerceIn(0, 255) shl 16) or
                    (((pixel shr 8 and 0xff) + change).coerceIn(0, 255) shl 8) or
                    ((pixel and 0xff) + change).coerceIn(0, 255)
            }
            around += sums[(x + reach + 1).coerceAtMost(width - 1)] - sums[(x - reach).coerceAtLeast(0)]
        }
        image.setPixels(pixels, 0, width, 0, y, width, 1)
        // One row further down
        read(y + reach + 1)
        val below = light(y + reach + 1)
        val above = light(y - reach)
        for (x in 0 until width) sums[x] += below[x] - above[x]
    }
    return image
}

private fun lightOf(pixel: Int) = ((pixel shr 16 and 0xff) * 299 + (pixel shr 8 and 0xff) * 587 + (pixel and 0xff) * 114) / 1000
