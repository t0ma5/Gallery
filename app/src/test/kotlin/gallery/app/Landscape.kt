package gallery.app

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

// Sky above, sky below, sun, far hills, near hills
private val Moods = listOf(
    listOf("#4F86B8", "#CFE3EE", "#FFF7DC", "#7C9DB0", "#35584A"),
    listOf("#3B3A66", "#F2A477", "#FFE3B0", "#8A5F7D", "#33283F"),
    listOf("#0E1A33", "#3D5F86", "#EDF1F7", "#2B4461", "#0D1826"),
    listOf("#8FB6A6", "#F4EBCB", "#FFFFFF", "#94AE8C", "#4C6B43"),
    listOf("#C97B7B", "#FBDDB9", "#FFF4DA", "#A0697A", "#523650"),
    listOf("#9AA9B8", "#EEF1F3", "#FFFFFF", "#B4BFC9", "#5D6B78"),
    listOf("#2F7F8C", "#BFE6DC", "#FFFBE3", "#5F9C97", "#24504F"),
    listOf("#D9A24B", "#FCEBC0", "#FFFFFF", "#C08A4E", "#6B4526"),
)

// Always the same one for the same id
fun drawLandscape(canvas: Canvas, id: Long) {
    val random = Random(id * 7919)
    val (above, below, sun, far, near) = Moods[random.nextInt(Moods.size)].map(Color::parseColor)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.shader = LinearGradient(0f, 0f, 0f, 620f, above, below, Shader.TileMode.CLAMP)
    canvas.drawRect(0f, 0f, 1200f, 900f, paint)
    paint.shader = null
    paint.color = sun
    canvas.drawCircle(280f + random.nextFloat() * 640f, 170f + random.nextFloat() * 190f, 48f + random.nextFloat() * 34f, paint)

    fun hills(top: Float, height: Float, color: Int) {
        val start = random.nextFloat() * 6f
        val waves = 1f + random.nextFloat() * 1.6f
        val path = Path().apply {
            moveTo(0f, 900f)
            for (x in 0..1200 step 8) {
                val at = x / 1200f * 2 * PI.toFloat() * waves + start
                lineTo(x.toFloat(), top - height * (sin(at) + 0.35f * sin(at * 2.7f + start) + 0.12f * sin(at * 7.3f)))
            }
            lineTo(1200f, 900f)
            close()
        }
        paint.color = color
        canvas.drawPath(path, paint)
    }
    hills(540f, 90f, far)
    hills(690f, 60f, near)
    if (random.nextInt(3) > 0) {
        // Trees in front
        paint.color = Color.rgb(Color.red(near) * 6 / 10, Color.green(near) * 6 / 10, Color.blue(near) * 6 / 10)
        repeat(3 + random.nextInt(7)) {
            val x = random.nextFloat() * 1200f
            val high = 120f + random.nextFloat() * 190f
            canvas.drawPath(
                Path().apply {
                    moveTo(x, 900f - high)
                    lineTo(x - high * 0.24f, 900f)
                    lineTo(x + high * 0.24f, 900f)
                    close()
                },
                paint,
            )
        }
    }
}
