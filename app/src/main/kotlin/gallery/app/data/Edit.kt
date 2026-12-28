// What was done to a photo in the editor. Nothing touches the pixels before saving, so every step can be undone and
// the quality only suffers once.
package gallery.app.data

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.runtime.Immutable
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// Points in pixels of the original photo, as x, y, x, y
@Immutable
class Stroke(val points: FloatArray, val color: Int, val width: Float)

// matrix: from the text (TEXT_SIZE high, its middle at 0, 0) to pixels of the original photo
@Immutable
data class Sticker(val text: String, val color: Int, val matrix: List<Float>)

// Each from -1 to 1
@Immutable
data class Tone(val brightness: Float = 0f, val contrast: Float = 0f, val saturation: Float = 0f, val warmth: Float = 0f)

// The part that is kept, each from 0 to 1 of the turned photo
@Immutable
data class Crop(val left: Float = 0f, val top: Float = 0f, val right: Float = 1f, val bottom: Float = 1f)

@Immutable
data class Edit(
    // First mirrored, then turned by quarters to the right, then cropped, then made smaller
    val isMirrored: Boolean = false,
    val turns: Int = 0,
    // Straightened by some degrees to the right, after the quarters and before the crop. The photo gets larger then, so no corner is empty.
    val angle: Float = 0f,
    val crop: Crop = Crop(),
    val scale: Float = 1f,
    // In PhotoFilters
    val filter: Int = 0,
    val tone: Tone = Tone(),
    // Both from 0 to 1
    val sharpness: Float = 0f,
    // How dark the corners of the finished photo are
    val edges: Float = 0f,
    // What is under these is only seen as large blocks. Their color has no meaning.
    val blocks: List<Stroke> = emptyList(),
    val strokes: List<Stroke> = emptyList(),
    val stickers: List<Sticker> = emptyList(),
) {
    // Can be written into the file without touching the pixels
    val isOnlyTurned get() = copy(isMirrored = false, turns = 0) == Edit()

    fun turned() = copy(turns = (turns + 1) % 4, crop = Crop(1 - crop.bottom, crop.left, 1 - crop.top, crop.right))

    // What is seen gets mirrored, also when it was turned before. 0 - angle: a minus zero would count as a change.
    fun mirrored() = copy(isMirrored = !isMirrored, turns = (4 - turns) % 4, angle = 0f - angle, crop = crop.copy(left = 1 - crop.right, right = 1 - crop.left))
}

const val TEXT_SIZE = 100f

// To each side. Enough for a photo that was held badly, and still exact by finger.
const val MOST_ANGLE = 15f

// How much larger a straightened photo gets
fun Edit.zoom(width: Int, height: Int): Float {
    if (angle == 0f) return 1f
    val radians = Math.toRadians(abs(angle).toDouble())
    return (cos(radians) + maxOf(width, height).toDouble() / minOf(width, height) * sin(radians)).toFloat()
}

// The size of the whole photo after turning
fun Edit.turnedSize(width: Int, height: Int): Pair<Int, Int> = if (turns % 2 == 0) width to height else height to width

// Of the finished photo
fun Edit.finalSize(width: Int, height: Int): Pair<Int, Int> {
    val (w, h) = turnedSize(width, height)
    // Pixels are not made up: what was enlarged is that much smaller in the end
    val scale = this.scale / zoom(width, height)
    return ((crop.right - crop.left) * w * scale).roundToInt().coerceAtLeast(1) to ((crop.bottom - crop.top) * h * scale).roundToInt().coerceAtLeast(1)
}

// From pixels of the original to those of the turned photo
fun Edit.turnMatrix(width: Int, height: Int): Matrix {
    val matrix = Matrix()
    if (isMirrored) {
        matrix.postScale(-1f, 1f)
        matrix.postTranslate(width.toFloat(), 0f)
    }
    matrix.postRotate(turns * 90f)
    when (turns) {
        1 -> matrix.postTranslate(height.toFloat(), 0f)
        2 -> matrix.postTranslate(width.toFloat(), height.toFloat())
        3 -> matrix.postTranslate(0f, width.toFloat())
    }
    if (angle != 0f) {
        val (w, h) = turnedSize(width, height)
        val zoom = zoom(width, height)
        matrix.postRotate(angle, w / 2f, h / 2f)
        matrix.postScale(zoom, zoom, w / 2f, h / 2f)
    }
    return matrix
}

fun cropRect(crop: Crop, width: Int, height: Int) = RectF(crop.left * width, crop.top * height, crop.right * width, crop.bottom * height)

fun toneMatrix(tone: Tone): ColorMatrix {
    val matrix = ColorMatrix().apply { setSaturation(1 + tone.saturation) }
    val contrast = 1 + tone.contrast
    val shift = (1 - contrast) * 128 + tone.brightness * 100
    matrix.postConcat(
        ColorMatrix(
            floatArrayOf(
                contrast * (1 + tone.warmth * 0.35f), 0f, 0f, 0f, shift,
                0f, contrast, 0f, 0f, shift,
                0f, 0f, contrast * (1 - tone.warmth * 0.35f), 0f, shift,
                0f, 0f, 0f, 1f, 0f,
            ),
        ),
    )
    return matrix
}

// How large a block is, in pixels of the original. Nearly as wide as the finger's line, so that a letter that was covered
// in one go is one or two blocks, and never small on a large photo: small blocks could be turned back into the text.
fun blockSize(width: Int, height: Int, line: Float) = maxOf(maxOf(width, height) / 32f, line * 0.75f)

// The photo with a pixel for each block, which has the color of all that is in it
private fun mosaicOf(bitmap: Bitmap, across: Int, down: Int): Bitmap {
    var small = bitmap
    // By halves, as making it small at once would only look at a few pixels of each block
    while (small.width >= across * 2 && small.height >= down * 2) {
        val half = Bitmap.createScaledBitmap(small, small.width / 2, small.height / 2, true)
        if (small !== bitmap) small.recycle()
        small = half
    }
    val mosaic = Bitmap.createScaledBitmap(small, across, down, true)
    if (small !== bitmap && small !== mosaic) small.recycle()
    return mosaic
}

// From the middle to the corner, and how dark it is there
private val EdgeSteps = listOf(0f to 0f, 0.4f to 0f, 0.6f to 0.16f, 0.8f to 0.5f, 1f to 1f)

class Painter(val typeface: Typeface?) {
    private val image = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TEXT_SIZE
        textAlign = Paint.Align.CENTER
        typeface = this@Painter.typeface
    }

    private val cover = Paint(line)

    // Only where the photo is: a transparent part stays so
    private val shade = Paint(Paint.DITHER_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP) }

    private fun drawEdges(canvas: Canvas, frame: RectF, strength: Float) {
        // A circle that is drawn wide as an oval: the corners are at 1
        val colors = EdgeSteps.map { (_, dark) -> (dark * strength * 0.85f * 255).roundToInt() shl 24 }.toIntArray()
        shade.shader = RadialGradient(0f, 0f, 1f, colors, EdgeSteps.map { it.first }.toFloatArray(), Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply {
                setScale(frame.width() / 2 * sqrt(2f), frame.height() / 2 * sqrt(2f))
                postTranslate(frame.centerX(), frame.centerY())
            })
        }
        canvas.drawRect(frame, shade)
    }

    // Of one photo, by the number of blocks across and down
    private val mosaics = HashMap<Pair<Int, Int>, Bitmap>()
    private var mosaicsOf: Bitmap? = null

    private fun drawBlocks(canvas: Canvas, bitmap: Bitmap, stroke: Stroke, width: Int, height: Int) {
        if (mosaicsOf !== bitmap) {
            mosaics.clear()
            mosaicsOf = bitmap
        }
        val block = blockSize(width, height, stroke.width)
        val across = ceil(width / block).toInt().coerceAtLeast(1)
        val down = ceil(height / block).toInt().coerceAtLeast(1)
        val mosaic = mosaics.getOrPut(across to down) { mosaicOf(bitmap, across, down) }
        cover.shader = BitmapShader(mosaic, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply { setScale(width.toFloat() / mosaic.width, height.toFloat() / mosaic.height) })
        }
        cover.isFilterBitmap = false
        cover.colorFilter = image.colorFilter
        // Over a transparent part the blocks are transparent too, and what they cover must not be seen through them
        cover.xfermode = if (bitmap.hasAlpha()) PorterDuffXfermode(PorterDuff.Mode.SRC) else null
        cover.strokeWidth = stroke.width
        canvas.drawPath(pathOf(stroke.points), cover)
    }

    // bitmap: the photo, already with its filter and sharpened, in any size. width, height: of the original.
    // matrix: from the original to the canvas. frame: where the finished photo is on the canvas.
    fun draw(canvas: Canvas, bitmap: Bitmap, edit: Edit, width: Int, height: Int, matrix: Matrix, frame: RectF) {
        canvas.save()
        canvas.concat(matrix)
        image.colorFilter = if (edit.tone == Tone()) null else ColorMatrixColorFilter(toneMatrix(edit.tone))
        canvas.drawBitmap(bitmap, null, RectF(0f, 0f, width.toFloat(), height.toFloat()), image)
        for (stroke in edit.blocks) drawBlocks(canvas, bitmap, stroke, width, height)
        if (edit.edges > 0) {
            canvas.restore()
            drawEdges(canvas, frame, edit.edges)
            canvas.save()
            canvas.concat(matrix)
        }
        for (stroke in edit.strokes) {
            line.color = stroke.color
            line.strokeWidth = stroke.width
            canvas.drawPath(pathOf(stroke.points), line)
        }
        for (sticker in edit.stickers) {
            canvas.save()
            canvas.concat(matrixOf(sticker.matrix))
            text.color = sticker.color
            canvas.drawText(sticker.text, 0f, -(text.ascent() + text.descent()) / 2, text)
            canvas.restore()
        }
        canvas.restore()
    }

    // Around the middle of the text
    fun boundsOf(sticker: Sticker): RectF {
        val width = text.measureText(sticker.text)
        return RectF(-width / 2, -TEXT_SIZE * 0.6f, width / 2, TEXT_SIZE * 0.6f)
    }
}

// Through the middles between the points, which makes a round line
private fun pathOf(points: FloatArray): Path {
    val path = Path()
    path.moveTo(points[0], points[1])
    for (i in 2 until points.size step 2) {
        path.quadTo(points[i - 2], points[i - 1], (points[i - 2] + points[i]) / 2, (points[i - 1] + points[i + 1]) / 2)
    }
    path.lineTo(points[points.size - 2], points[points.size - 1])
    return path
}

fun matrixOf(values: List<Float>) = Matrix().apply { setValues(values.toFloatArray()) }

fun Matrix.toList(): List<Float> = FloatArray(9).also { getValues(it) }.toList()

// The bitmap of the source gets the filter, so it is not to be used afterwards
fun render(source: Source, edit: Edit, painter: Painter): Bitmap {
    val original = source.bitmap
    val width = source.width
    val height = source.height
    val filtered = sharpen(PhotoFilters[edit.filter].second.apply(original), edit.sharpness)
    // A huge photo was read smaller than it is
    val (outWidth, outHeight) = edit.copy(scale = minOf(edit.scale, original.width.toFloat() / width)).finalSize(width, height)
    val colors = original.colorSpace
    val out = if (colors != null) {
        Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888, original.hasAlpha(), colors)
    } else {
        Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888, original.hasAlpha())
    }
    val (turnedWidth, turnedHeight) = edit.turnedSize(width, height)
    val part = cropRect(edit.crop, turnedWidth, turnedHeight)
    val matrix = edit.turnMatrix(width, height)
    matrix.postTranslate(-part.left, -part.top)
    matrix.postScale(outWidth / part.width(), outHeight / part.height())
    if (!original.hasAlpha()) {
        out.eraseColor(Color.BLACK)
    }
    // One of its own: the screen goes on using the other
    Painter(painter.typeface).draw(Canvas(out), filtered, edit, width, height, matrix, RectF(0f, 0f, outWidth.toFloat(), outHeight.toFloat()))
    return out
}
