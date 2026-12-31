// The photo editor: crop, turn, resize, colors, filters, drawing, text and emoji
package gallery.app.ui

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.RectF
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import gallery.app.GalleryApp
import gallery.app.R
import gallery.app.data.Crop
import gallery.app.data.Edit
import gallery.app.data.MOST_ANGLE
import gallery.app.data.Painter
import gallery.app.data.Photo
import gallery.app.data.PhotoFilters
import gallery.app.data.SaveResult
import gallery.app.data.Source
import gallery.app.data.Sticker
import gallery.app.data.Stroke
import gallery.app.data.TEXT_SIZE
import gallery.app.data.Tone
import gallery.app.data.canReplace
import gallery.app.data.cropRect
import gallery.app.data.finalSize
import gallery.app.data.matrixOf
import gallery.app.data.readSource
import gallery.app.data.saveEdit
import gallery.app.data.sharpen
import gallery.app.data.toList
import gallery.app.data.turnMatrix
import gallery.app.data.turnedSize
import gallery.app.data.zoom
import java.io.IOException
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Enough for any phone screen; saving reads the original again
private const val PREVIEW_PIXELS = 3_000_000

private enum class Tool(val icon: Int, val label: Int) {
    CROP(R.drawable.ic_crop, R.string.crop),
    TUNE(R.drawable.ic_tune, R.string.tune),
    FILTER(R.drawable.ic_filter, R.string.filter),
    BLOCKS(R.drawable.ic_blocks, R.string.blocks),
    DRAW(R.drawable.ic_draw, R.string.draw),
    TEXT(R.drawable.ic_text, R.string.text),
    EMOJI(R.drawable.ic_emoji, R.string.emoji),
}

private val Colors = listOf(0xFFFFFFFF, 0xFF111111, 0xFFE5484D, 0xFFF5A524, 0xFFFFE14D, 0xFF46A758, 0xFF3E8BFF, 0xFF9A5CF0).map { Color(it) }

private val Emojis =
    "😀 😂 😍 😎 🥳 😭 😡 🤔 👍 👎 👏 🙏 💪 👀 ❤️ 💔 🔥 ✨ ⭐ 🎉 🎂 🎁 🌞 🌙 🌈 ❄️ 🌸 🌲 🐶 🐱 🍕 ☕ ⚽ 🚗 ✈️ 🏠 ➡️ ⬅️ ⬆️ ⬇️ ✅ ❌ ❗ ❓ ⭕ 📍 💡 💬".split(" ")

class EditorState {
    var edit by mutableStateOf(Edit())
        private set
    private val before = mutableStateListOf<Edit>()
    private val after = mutableStateListOf<Edit>()
    private var lastKey: Any? = null

    val canUndo get() = before.isNotEmpty()
    val canRedo get() = after.isNotEmpty()

    // Changes in a row with the same key, for example while a slider moves, are one step
    fun change(key: Any? = null, change: (Edit) -> Edit) {
        val new = change(edit)
        if (new == edit) return
        if (key == null || key != lastKey) before += edit
        lastKey = key
        after.clear()
        edit = new
    }

    fun undo() {
        after += edit
        edit = before.removeAt(before.lastIndex)
        lastKey = null
    }

    fun redo() {
        before += edit
        edit = after.removeAt(after.lastIndex)
        lastKey = null
    }
}

// How the photo is seen while drawing. x, y: which part of it is in the middle, from 0 to 1.
data class Look(val zoom: Float = 1f, val x: Float = 0.5f, val y: Float = 0.5f) {
    // photo: where all of it is on the screen now; center: the middle between the fingers before they moved
    fun moved(photo: RectF, areaWidth: Float, areaHeight: Float, change: Float, center: Offset, pan: Offset): Look {
        val new = (zoom * change).coerceIn(1f, MOST_ZOOM)
        val growth = new / zoom
        fun middle(start: Float, length: Float, area: Float, at: Float, by: Float): Float {
            val newStart = at + by + (start - at) * growth
            return (area / 2 - newStart) / (length * growth)
        }
        return Look(new, middle(photo.left, photo.width(), areaWidth, center.x, pan.x), middle(photo.top, photo.height(), areaHeight, center.y, pan.y)).within(photo, growth, areaWidth, areaHeight)
    }

    // No empty space beside the photo while there is more of it to see
    private fun within(photo: RectF, growth: Float, areaWidth: Float, areaHeight: Float) =
        copy(x = middleWithin(x, photo.width() * growth, areaWidth), y = middleWithin(y, photo.height() * growth, areaHeight))
}

private const val MOST_ZOOM = 8f

fun middleWithin(middle: Float, length: Float, area: Float): Float {
    if (length <= area) return 0.5f
    val half = area / 2 / length
    return middle.coerceIn(half, 1 - half)
}

// isOurs = false: it came from another app and can only be saved as a copy
@Composable
fun Editor(app: GalleryApp, photo: Photo, isOurs: Boolean, actions: PhotoActions, onClose: () -> Unit) {
    val messages = actions.messages
    val context = LocalContext.current
    val state = remember(photo.id) { EditorState() }
    val painter = remember { Painter(ResourcesCompat.getFont(context, R.font.montserrat_semibold)) }
    var tool by remember { mutableStateOf<Tool?>(null) }
    var color by remember { mutableStateOf(Colors[0]) }
    var width by remember { mutableStateOf(0.25f) }
    var blocksWidth by remember { mutableStateOf(0.4f) }
    var chosen by remember { mutableStateOf(-1) }
    var look by remember { mutableStateOf(Look()) }
    var ratio by remember { mutableStateOf<Float?>(null) }
    var askLeave by remember { mutableStateOf(false) }
    var askSize by remember { mutableStateOf(false) }
    var askText by remember { mutableStateOf(false) }
    // Or making a copy to share
    var isSaving by remember { mutableStateOf(false) }
    var isSharing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val screen = LocalLifecycleOwner.current.lifecycle
    var hasFailed by remember { mutableStateOf(false) }
    val edit = state.edit
    val source by produceState<Source?>(null, photo.uri) {
        value = withContext(Dispatchers.IO) {
            try {
                readSource(context, photo.uri, photo.mime, PREVIEW_PIXELS)
            } catch (e: IOException) {
                Log.w("Gallery", "Can't edit this", e)
                null
            } catch (e: RuntimeException) {
                Log.w("Gallery", "Can't edit this", e)
                null
            }
        }
        hasFailed = value == null
    }
    val filtered by produceState<Bitmap?>(null, source) {
        val original = source?.bitmap ?: return@produceState
        // One after the other: while a slider moves, only the newest value is worked on
        snapshotFlow { state.edit.filter to state.edit.sharpness }.collect { (filter, sharpness) ->
            value = if (filter == 0 && sharpness == 0f) original else withContext(Dispatchers.Default) {
                sharpen(PhotoFilters[filter].second.apply(original.copy(Bitmap.Config.ARGB_8888, true)), sharpness)
            }
        }
    }
    val leave = { if (edit == Edit() || isSaving) onClose() else askLeave = true }
    val cantOpen = stringResource(R.string.cant_open)
    val results = mapOf(
        SaveResult.SAVED to stringResource(R.string.saved),
        SaveResult.FAILED to stringResource(R.string.not_saved),
        SaveResult.TOO_BIG to stringResource(R.string.too_big),
    )
    fun save(isCopy: Boolean) {
        isSaving = true
        app.scope.launch {
            val result = saveEdit(app, app.changes, photo, edit, painter, isCopy)
            isSaving = false
            results[result]?.let { messages.show(it) }
            if (result == SaveResult.SAVED) onClose()
        }
    }
    BackHandler {
        when {
            isSaving -> Unit
            tool != null -> tool = null
            else -> leave()
        }
    }
    LaunchedEffect(tool) { look = Look() }
    LaunchedEffect(hasFailed) {
        if (hasFailed) {
            messages.show(cantOpen)
            onClose()
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().navigationBarsPadding()) {
        TopRow {
            IconAction(R.drawable.ic_close, stringResource(R.string.close), leave, Modifier.padding(start = 6.dp), !isSaving)
            Box(Modifier.weight(1f))
            IconAction(R.drawable.ic_undo, stringResource(R.string.undo), {
                chosen = -1
                state.undo()
            }, enabled = state.canUndo && !isSaving)
            IconAction(R.drawable.ic_redo, stringResource(R.string.redo), {
                chosen = -1
                state.redo()
            }, enabled = state.canRedo && !isSaving)
            if (isSaving) {
                Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    Caps(stringResource(if (isSharing) R.string.preparing_share else R.string.saving), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else if (edit != Edit()) {
                IconAction(R.drawable.ic_share, stringResource(R.string.share), {
                    isSaving = true
                    isSharing = true
                    // Ends when the editor is closed, for example with the hidden folders
                    scope.launch {
                        try {
                            actions.shareEdit(photo, edit, painter, screen)
                        } finally {
                            isSaving = false
                            isSharing = false
                        }
                    }
                })
                MenuAction(R.drawable.ic_check, stringResource(R.string.save)) {
                    listOfNotNull(
                        Choice(R.string.save_copy) { save(true) },
                        Choice(R.string.replace_original) { save(false) }.takeIf { isOurs && canReplace(photo.mime) && source?.isAnimated == false },
                    )
                }
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            val from = source
            val picture = filtered
            if (from != null && picture != null) {
                val shown = Shown(edit, from, constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat(), isWhole = tool == Tool.CROP, if (tool == Tool.DRAW || tool == Tool.BLOCKS) look else Look())
                val shownNow by rememberUpdatedState(shown)
                val label = stringResource(R.string.photo_label, photo.name)
                var drawing by remember { mutableStateOf<Stroke?>(null) }
                val gestures = when (tool) {
                    Tool.CROP -> Modifier.pointerInput(shown.frame, ratio, from) { cropGestures({ state.edit }, shown, ratio) { key, crop -> state.change(key) { it.copy(crop = crop) } } }
                    Tool.DRAW -> Modifier.pointerInput(color, width, from) {
                        // Not started anew for each step of zooming, which would end the zooming
                        drawGestures({ shownNow }, color.toArgb(), (4 + width * 60).dp.toPx() / 4, { drawing = it }, { look = it }) { stroke ->
                            drawing = null
                            state.change { it.copy(strokes = it.strokes + stroke) }
                        }
                    }
                    Tool.BLOCKS -> Modifier.pointerInput(blocksWidth, from) {
                        drawGestures({ shownNow }, 0, (12 + blocksWidth * 60).dp.toPx(), { drawing = it }, { look = it }) { stroke ->
                            drawing = null
                            state.change { it.copy(blocks = it.blocks + stroke) }
                        }
                    }
                    Tool.TEXT, Tool.EMOJI -> Modifier.pointerInput(shown.frame, from) {
                        stickerGestures({ state.edit.stickers }, painter, shown, { chosen = it }) { key, index, sticker ->
                            state.change(key) { it.copy(stickers = it.stickers.toMutableList().apply { this[index] = sticker }) }
                        }
                    }
                    else -> Modifier
                }
                Canvas(Modifier.fillMaxSize().clipToBounds().semantics { contentDescription = label }.then(gestures)) {
                    val now = drawing?.let { if (tool == Tool.BLOCKS) edit.copy(blocks = edit.blocks + it) else edit.copy(strokes = edit.strokes + it) } ?: edit
                    drawIntoCanvas {
                        val canvas = it.nativeCanvas
                        canvas.save()
                        canvas.clipRect(shown.clip)
                        painter.draw(canvas, picture, now, from.width, from.height, shown.matrix, shown.cropOnScreen(edit.crop))
                        canvas.restore()
                    }
                    if (tool == Tool.CROP) {
                        cropFrame(shown.cropOnScreen(edit.crop))
                    }
                    if (tool == Tool.TEXT || tool == Tool.EMOJI) {
                        edit.stickers.getOrNull(chosen)?.let { stickerFrame(painter.boundsOf(it), matrixOf(it.matrix), shown.matrix) }
                    }
                }
            }
        }
        val from = source
        if (from != null) {
            fun addSticker(text: String) {
                state.change { it.copy(stickers = it.stickers + newSticker(text, color.toArgb(), it, from)) }
                chosen = state.edit.stickers.lastIndex
            }
            Box(Modifier.fillMaxWidth().heightIn(min = 72.dp), Alignment.Center) {
                when (tool) {
                    null -> {
                        val (w, h) = edit.finalSize(from.width, from.height)
                        Text("$w × $h", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                    Tool.CROP -> CropTools(edit, from, ratio, { new ->
                        ratio = new
                        if (new != null) state.change { it.copy(crop = largestCrop(new, it, from)) }
                    }, { angle -> state.change("angle") { it.copy(angle = angle) } }, { state.change { it.turned() } }, { state.change { it.mirrored() } }) { askSize = true }
                    Tool.TUNE -> TuneTools(edit) { key, new -> state.change(key) { new } }
                    Tool.FILTER -> FilterTools(from, edit.filter) { new -> state.change { it.copy(filter = new) } }
                    Tool.DRAW -> Column {
                        ColorRow(color) { color = it }
                        SeekLine(width, { width = it }, stringResource(R.string.thickness), Modifier.padding(horizontal = SidePadding))
                        ZoomRow(look, stringResource(R.string.zoom_hint)) { look = Look() }
                    }
                    Tool.BLOCKS -> Column {
                        SeekLine(blocksWidth, { blocksWidth = it }, stringResource(R.string.thickness), Modifier.padding(horizontal = SidePadding))
                        ZoomRow(look, stringResource(R.string.blocks_hint)) { look = Look() }
                    }
                    Tool.TEXT, Tool.EMOJI -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (tool == Tool.TEXT) {
                            ColorRow(color) { new ->
                                color = new
                                if (chosen in edit.stickers.indices) {
                                    state.change { it.copy(stickers = it.stickers.toMutableList().apply { this[chosen] = this[chosen].copy(color = new.toArgb()) }) }
                                }
                            }
                        }
                        Row(Modifier.padding(8.dp), Arrangement.spacedBy(8.dp)) {
                            LineButton(stringResource(R.string.add), { askText = true })
                            if (chosen in edit.stickers.indices) {
                                LineButton(stringResource(R.string.remove), {
                                    val index = chosen
                                    chosen = -1
                                    state.change { it.copy(stickers = it.stickers.filterIndexed { i, _ -> i != index }) }
                                })
                            }
                        }
                    }
                }
            }
            if (askText) {
                val add = { text: String ->
                    askText = false
                    if (text.isNotBlank()) addSticker(text.trim())
                }
                if (tool == Tool.EMOJI) EmojiBox({ askText = false }, add) else TextBox({ askText = false }, add)
            }
            if (askSize) {
                SizeBox(edit, from, { askSize = false }) { scale ->
                    askSize = false
                    state.change { it.copy(scale = scale) }
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 6.dp), Arrangement.SpaceAround, Alignment.CenterVertically) {
            for (entry in Tool.entries) {
                Box(
                    // Seven of them are wider than a small screen
                    Modifier.weight(1f).drawBehindLine(entry == tool).semantics { selectedTool(entry == tool) },
                    Alignment.Center,
                ) {
                    IconAction(entry.icon, stringResource(entry.label), {
                        chosen = -1
                        tool = if (tool == entry) null else entry
                        if (tool == Tool.EMOJI || tool == Tool.TEXT) askText = edit.stickers.isEmpty()
                    }, enabled = !isSaving && source != null)
                }
            }
        }
    }
    if (askLeave) {
        Question(stringResource(R.string.leave_editor), stringResource(R.string.leave_text), stringResource(R.string.discard), { askLeave = false }, onClose)
    }
}

private fun androidx.compose.ui.semantics.SemanticsPropertyReceiver.selectedTool(isSelected: Boolean) {
    this[androidx.compose.ui.semantics.SemanticsProperties.Selected] = isSelected
}

@Composable
private fun Modifier.drawBehindLine(isOn: Boolean): Modifier {
    val color = MaterialTheme.colorScheme.onSurface
    return if (isOn) drawBehind { drawRect(color, Offset(12.dp.toPx(), size.height - 2.dp.toPx()), Size(size.width - 24.dp.toPx(), 2.dp.toPx())) } else this
}

// Where the photo is on the screen. isWhole: with what will be cut off, for the crop tool.
private class Shown(edit: Edit, source: Source, val areaWidth: Float, val areaHeight: Float, isWhole: Boolean, val look: Look) {
    val turnedWidth: Int
    val turnedHeight: Int

    // From pixels of the original to the screen
    val matrix: Matrix
    val clip: RectF
    val scale: Float

    // From a pixel of the original to the screen
    val photoScale: Float
    private val left: Float
    private val top: Float
    private val fitWidth: Float
    private val fitHeight: Float

    // The same as long as the gestures mean the same
    val frame: List<Any>

    init {
        val (w, h) = edit.turnedSize(source.width, source.height)
        turnedWidth = w
        turnedHeight = h
        val part = cropRect(if (isWhole) Crop() else edit.crop, w, h)
        // Room for the corners at the edge
        val space = if (isWhole) 24f else 0f
        val fit = minOf((areaWidth - 2 * space) / part.width(), (areaHeight - 2 * space) / part.height())
        fitWidth = part.width() * fit
        fitHeight = part.height() * fit
        scale = fit * look.zoom
        photoScale = scale * edit.zoom(source.width, source.height)
        clip = placeWith(look)
        left = clip.left - part.left * scale
        top = clip.top - part.top * scale
        matrix = edit.turnMatrix(source.width, source.height).apply {
            postScale(scale, scale)
            postTranslate(left, top)
        }
        frame = listOf(edit.turns, edit.isMirrored, edit.angle, clip.left, clip.top, scale, left, top)
    }

    // Where the photo would be on the screen
    fun placeWith(look: Look): RectF {
        val width = fitWidth * look.zoom
        val height = fitHeight * look.zoom
        val x = areaWidth / 2 - width * middleWithin(look.x, width, areaWidth)
        val y = areaHeight / 2 - height * middleWithin(look.y, height, areaHeight)
        return RectF(x, y, x + width, y + height)
    }

    fun toOriginal(at: Offset): Offset {
        val point = floatArrayOf(at.x, at.y)
        Matrix().also { matrix.invert(it) }.mapPoints(point)
        return Offset(point[0], point[1])
    }

    fun cropOnScreen(crop: Crop): RectF = cropRect(crop, turnedWidth, turnedHeight).apply {
        set(this@Shown.left + left * scale, this@Shown.top + top * scale, this@Shown.left + right * scale, this@Shown.top + bottom * scale)
    }
}

private fun DrawScope.cropFrame(frame: RectF) {
    val shade = Color(0xAA111111)
    val white = Color.White
    drawRect(shade, Offset.Zero, Size(size.width, frame.top))
    drawRect(shade, Offset(0f, frame.bottom), Size(size.width, size.height - frame.bottom))
    drawRect(shade, Offset(0f, frame.top), Size(frame.left, frame.height()))
    drawRect(shade, Offset(frame.right, frame.top), Size(size.width - frame.right, frame.height()))
    for (i in 0..3) {
        val x = frame.left + frame.width() * i / 3
        val y = frame.top + frame.height() * i / 3
        val alpha = if (i == 0 || i == 3) 1f else 0.4f
        drawLine(white, Offset(x, frame.top), Offset(x, frame.bottom), 1.dp.toPx(), alpha = alpha)
        drawLine(white, Offset(frame.left, y), Offset(frame.right, y), 1.dp.toPx(), alpha = alpha)
    }
    val knob = 5.dp.toPx()
    for (x in listOf(frame.left, frame.right)) for (y in listOf(frame.top, frame.bottom)) {
        drawRect(white, Offset(x - knob, y - knob), Size(2 * knob, 2 * knob))
    }
}

private fun DrawScope.stickerFrame(bounds: RectF, sticker: Matrix, screen: Matrix) {
    val points = floatArrayOf(bounds.left, bounds.top, bounds.right, bounds.top, bounds.right, bounds.bottom, bounds.left, bounds.bottom)
    sticker.mapPoints(points)
    screen.mapPoints(points)
    for (i in 0..3) {
        val j = (i + 1) % 4
        drawLine(Color.White, Offset(points[2 * i], points[2 * i + 1]), Offset(points[2 * j], points[2 * j + 1]), 1.dp.toPx())
    }
}

// Upright in the middle of what is seen, a tenth as high as the photo
private fun newSticker(text: String, color: Int, edit: Edit, source: Source): Sticker {
    val (w, h) = edit.turnedSize(source.width, source.height)
    val part = cropRect(edit.crop, w, h)
    val matrix = Matrix()
    val scale = minOf(part.width(), part.height()) / 6 / TEXT_SIZE
    matrix.postScale(scale, scale)
    matrix.postTranslate(part.centerX(), part.centerY())
    matrix.postConcat(Matrix().also { edit.turnMatrix(source.width, source.height).invert(it) })
    return Sticker(text, color, matrix.toList())
}

private fun largestCrop(ratio: Float, edit: Edit, source: Source): Crop {
    val (w, h) = edit.turnedSize(source.width, source.height)
    val width = minOf(1f, h * ratio / w)
    val height = minOf(1f, w / ratio / h)
    return Crop((1 - width) / 2, (1 - height) / 2, (1 + width) / 2, (1 + height) / 2)
}

// Near a corner or a side: that one moves. Inside: the whole frame moves.
private suspend fun PointerInputScope.cropGestures(edit: () -> Edit, shown: Shown, ratio: Float?, onChange: (Any, Crop) -> Unit) = awaitEachGesture {
    val down = awaitFirstDown()
    val start = edit().crop
    val frame = shown.cropOnScreen(start)
    val near = 28.dp.toPx()
    val at = down.position
    if (at.x < frame.left - near || at.x > frame.right + near || at.y < frame.top - near || at.y > frame.bottom + near) return@awaitEachGesture
    var moveLeft = abs(at.x - frame.left) < near
    var moveRight = !moveLeft && abs(at.x - frame.right) < near
    var moveTop = abs(at.y - frame.top) < near
    var moveBottom = !moveTop && abs(at.y - frame.bottom) < near
    if (ratio != null && (moveLeft || moveRight) != (moveTop || moveBottom)) {
        // With a fixed shape only the corners change the size
        moveLeft = false
        moveRight = false
        moveTop = false
        moveBottom = false
    }
    val key = Any()
    val w = shown.turnedWidth * shown.scale
    val h = shown.turnedHeight * shown.scale
    val least = 32.dp.toPx()
    while (true) {
        val change = awaitPointerEvent().changes.first()
        if (!change.pressed) break
        change.consume()
        val x = (change.position.x - at.x) / w
        val y = (change.position.y - at.y) / h
        onChange(key, moveCrop(start, x, y, moveLeft, moveTop, moveRight, moveBottom, least / w, least / h, ratio?.let { it * h / w }))
    }
}

// x, y: how far the finger moved; ratio: width / height, both counted from 0 to 1
fun moveCrop(start: Crop, x: Float, y: Float, left: Boolean, top: Boolean, right: Boolean, bottom: Boolean, leastWidth: Float, leastHeight: Float, ratio: Float?): Crop {
    val width = start.right - start.left
    val height = start.bottom - start.top
    if (!left && !top && !right && !bottom) {
        val dx = x.coerceIn(-start.left, 1 - start.right)
        val dy = y.coerceIn(-start.top, 1 - start.bottom)
        return Crop(start.left + dx, start.top + dy, start.right + dx, start.bottom + dy)
    }
    val minWidth = minOf(leastWidth, width)
    val minHeight = minOf(leastHeight, height)
    if (ratio == null) {
        return Crop(
            if (left) (start.left + x).coerceIn(0f, start.right - minWidth) else start.left,
            if (top) (start.top + y).coerceIn(0f, start.bottom - minHeight) else start.top,
            if (right) (start.right + x).coerceIn(start.left + minWidth, 1f) else start.right,
            if (bottom) (start.bottom + y).coerceIn(start.top + minHeight, 1f) else start.bottom,
        )
    }
    // The opposite corner stays where it is
    val mostWidth = minOf(if (left) start.right else 1 - start.left, (if (top) start.bottom else 1 - start.top) * ratio)
    val newWidth = (width + if (left) -x else x).coerceIn(minOf(maxOf(minWidth, minHeight * ratio), mostWidth), mostWidth)
    val newHeight = newWidth / ratio
    return Crop(
        if (left) start.right - newWidth else start.left,
        if (top) start.bottom - newHeight else start.top,
        if (left) start.right else start.left + newWidth,
        if (top) start.bottom else start.top + newHeight,
    )
}

// One finger draws, two zoom and move
private suspend fun PointerInputScope.drawGestures(
    shownNow: () -> Shown,
    color: Int,
    width: Float,
    onDraw: (Stroke?) -> Unit,
    onLook: (Look) -> Unit,
    onDone: (Stroke) -> Unit,
) = awaitEachGesture {
    val down = awaitFirstDown()
    val shown = shownNow()
    val points = ArrayList<Float>()
    fun add(at: Offset) {
        val point = shown.toOriginal(at)
        points += point.x
        points += point.y
    }
    fun stroke() = Stroke(points.toFloatArray(), color, width / shown.photoScale)
    add(down.position)
    // A dot
    add(down.position + Offset(0.5f, 0f))
    onDraw(stroke())
    var isZooming = false
    var isLine = false
    while (true) {
        val event = awaitPointerEvent()
        if (event.changes.count { it.pressed } > 1) {
            isZooming = true
            break
        }
        val change = event.changes.firstOrNull { it.id == down.id } ?: break
        if (!change.pressed) break
        // Two fingers never come down at exactly the same time, so a short one is no line yet
        val length = (change.position - down.position).getDistance()
        isLine = isLine || length > 48.dp.toPx() || length > 24.dp.toPx() && change.uptimeMillis - down.uptimeMillis > 300
        if (change.positionChanged()) {
            change.historical.forEach { add(it.position) }
            add(change.position)
            change.consume()
            onDraw(stroke())
        }
    }
    if (!isZooming) {
        onDone(stroke())
        return@awaitEachGesture
    }
    if (isLine) onDone(stroke()) else onDraw(null)
    var look = shown.look
    // Until all fingers are up, or the last one would draw
    while (true) {
        val event = awaitPointerEvent()
        if (event.changes.none { it.pressed }) break
        val center = event.calculateCentroid(useCurrent = false)
        if (event.changes.count { it.pressed } > 1 && center != Offset.Unspecified) {
            look = look.moved(shown.placeWith(look), shown.areaWidth, shown.areaHeight, event.calculateZoom(), center, event.calculatePan())
            onLook(look)
        }
        event.changes.forEach { it.consume() }
    }
}

private suspend fun PointerInputScope.stickerGestures(
    stickers: () -> List<Sticker>,
    painter: Painter,
    shown: Shown,
    onChoose: (Int) -> Unit,
    onChange: (Any, Int, Sticker) -> Unit,
) = awaitEachGesture {
    val down = awaitFirstDown()
    val at = shown.toOriginal(down.position)
    // The one on top first
    val index = stickers().indices.reversed().firstOrNull { i ->
        val sticker = stickers()[i]
        val point = floatArrayOf(at.x, at.y)
        val inverse = Matrix()
        matrixOf(sticker.matrix).invert(inverse) && painter.boundsOf(sticker).apply { inset(-TEXT_SIZE * 0.3f, -TEXT_SIZE * 0.3f) }.let {
            inverse.mapPoints(point)
            it.contains(point[0], point[1])
        }
    } ?: -1
    onChoose(index)
    if (index < 0) return@awaitEachGesture
    val key = Any()
    val back = Matrix().also { shown.matrix.invert(it) }
    while (true) {
        val event = awaitPointerEvent()
        if (event.changes.none { it.pressed }) break
        val zoom = event.calculateZoom()
        val turn = event.calculateRotation()
        val pan = event.calculatePan()
        val center = event.calculateCentroid()
        if (center == Offset.Unspecified || zoom == 1f && turn == 0f && pan == Offset.Zero) continue
        val sticker = stickers().getOrNull(index) ?: break
        // On the screen, then back to the photo
        val matrix = matrixOf(sticker.matrix)
        matrix.postConcat(shown.matrix)
        matrix.postScale(zoom, zoom, center.x, center.y)
        matrix.postRotate(turn, center.x, center.y)
        matrix.postTranslate(pan.x, pan.y)
        matrix.postConcat(back)
        val size = matrix.toList().let { hypot(it[0], it[3]) } * TEXT_SIZE * shown.photoScale
        if (size > 8 || zoom >= 1f) {
            onChange(key, index, sticker.copy(matrix = matrix.toList()))
        }
        event.changes.forEach { it.consume() }
    }
}

// As high as with the button, or the photo would jump
@Composable
private fun ZoomRow(look: Look, hint: String, onWhole: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(48.dp), Alignment.Center) {
        if (look.zoom > 1f) {
            val zoom = String.format(Locale.ENGLISH, "%.1f×", look.zoom)
            Box(Modifier.fillMaxHeight().clickable(role = Role.Button, onClick = onWhole).padding(horizontal = SidePadding), Alignment.Center) {
                Caps(stringResource(R.string.whole_photo, zoom), style = MaterialTheme.typography.labelSmall)
            }
        } else {
            Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun CropTools(edit: Edit, source: Source, ratio: Float?, onRatio: (Float?) -> Unit, onAngle: (Float) -> Unit, onTurn: () -> Unit, onMirror: () -> Unit, onSize: () -> Unit) {
    val (w, h) = edit.turnedSize(source.width, source.height)
    val ratios = listOf(
        null to stringResource(R.string.free),
        w.toFloat() / h to stringResource(R.string.original),
        1f to "1:1",
        4f / 3 to "4:3",
        3f / 4 to "3:4",
        16f / 9 to "16:9",
        9f / 16 to "9:16",
    ).distinctBy { it.first }
    Column {
        Tabs(ratios, ratio, onRatio)
        Row(Modifier.padding(horizontal = SidePadding), verticalAlignment = Alignment.CenterVertically) {
            val label = stringResource(R.string.straighten)
            val degrees = String.format(Locale.ENGLISH, "%.1f°", edit.angle)
            Caps(label, Modifier.width(104.dp), MaterialTheme.typography.labelSmall, MaterialTheme.colorScheme.onSurfaceVariant)
            // In tenths, and easy to find the middle again
            val change = { value: Float -> onAngle(((value * 2 - 1) * MOST_ANGLE * 10).roundToInt().let { if (abs(it) < 4) 0 else it } / 10f) }
            SeekLine((edit.angle / MOST_ANGLE + 1) / 2, change, label, Modifier.weight(1f), degrees, middle = true)
            Text(degrees, Modifier.width(52.dp), MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.End, style = MaterialTheme.typography.bodySmall)
        }
        Row(Modifier.fillMaxWidth(), Arrangement.Center) {
            IconAction(R.drawable.ic_rotate, stringResource(R.string.rotate), onTurn)
            IconAction(R.drawable.ic_mirror, stringResource(R.string.mirror), onMirror)
            IconAction(R.drawable.ic_resize, stringResource(R.string.resize), onSize)
        }
    }
}

@Composable
private fun TuneTools(edit: Edit, onEdit: (Any, Edit) -> Unit) {
    val tone = edit.tone
    val onChange = { key: Any, new: Tone -> onEdit(key, edit.copy(tone = new)) }
    // On a phone that is held sideways they would leave no room for the photo
    val most = with(LocalDensity.current) { (LocalWindowInfo.current.containerSize.height * 0.4f).toDp() }
    Column(Modifier.heightIn(max = most).verticalScroll(rememberScrollState()).padding(horizontal = SidePadding)) {
        ToneRow(R.string.brightness, tone.brightness) { onChange(R.string.brightness, tone.copy(brightness = it)) }
        ToneRow(R.string.contrast, tone.contrast) { onChange(R.string.contrast, tone.copy(contrast = it)) }
        ToneRow(R.string.saturation, tone.saturation) { onChange(R.string.saturation, tone.copy(saturation = it)) }
        ToneRow(R.string.warmth, tone.warmth) { onChange(R.string.warmth, tone.copy(warmth = it)) }
        AmountRow(R.string.sharpen, edit.sharpness) { onEdit(R.string.sharpen, edit.copy(sharpness = it)) }
        AmountRow(R.string.dark_edges, edit.edges) { onEdit(R.string.dark_edges, edit.copy(edges = it)) }
    }
}

@Composable
private fun ToneRow(name: Int, value: Float, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Caps(stringResource(name), Modifier.width(104.dp), MaterialTheme.typography.labelSmall, MaterialTheme.colorScheme.onSurfaceVariant)
        val percent = (value * 100).roundToInt()
        // Easy to find the middle again
        SeekLine((value + 1) / 2, { onChange(((it * 2 - 1) * 100).roundToInt().let { p -> if (abs(p) < 4) 0 else p } / 100f) }, stringResource(name), Modifier.weight(1f), "$percent", middle = true)
        Text("$percent", Modifier.width(40.dp), MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.End, style = MaterialTheme.typography.bodySmall)
    }
}

// From nothing on the left to all on the right
@Composable
private fun AmountRow(name: Int, value: Float, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Caps(stringResource(name), Modifier.width(104.dp), MaterialTheme.typography.labelSmall, MaterialTheme.colorScheme.onSurfaceVariant)
        val percent = (value * 100).roundToInt()
        SeekLine(value, { onChange((it * 100).roundToInt() / 100f) }, stringResource(name), Modifier.weight(1f), "$percent")
        Text("$percent", Modifier.width(40.dp), MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.End, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun FilterTools(source: Source, chosen: Int, onChoose: (Int) -> Unit) {
    val previews by produceState<List<Bitmap>>(emptyList(), source) {
        value = withContext(Dispatchers.Default) {
            val scale = 160f / minOf(source.bitmap.width, source.bitmap.height)
            val small = Bitmap.createScaledBitmap(source.bitmap, (source.bitmap.width * scale).toInt().coerceAtLeast(1), (source.bitmap.height * scale).toInt().coerceAtLeast(1), true)
            PhotoFilters.map { it.second.apply(small.copy(Bitmap.Config.ARGB_8888, true)) }
        }
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = SidePadding, vertical = 8.dp), Arrangement.spacedBy(12.dp)) {
        previews.forEachIndexed { i, preview ->
            val isChosen = i == chosen
            Column(
                Modifier.selectable(isChosen, role = Role.RadioButton) { onChoose(i) },
                Arrangement.spacedBy(6.dp),
                Alignment.CenterHorizontally,
            ) {
                Image(
                    remember(preview) { preview.asImageBitmap() }, null,
                    Modifier.size(64.dp).border(1.dp, if (isChosen) MaterialTheme.colorScheme.onSurface else Color.Transparent).padding(3.dp),
                    contentScale = ContentScale.Crop,
                )
                Caps(PhotoFilters[i].first, style = MaterialTheme.typography.labelSmall, color = if (isChosen) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ColorRow(chosen: Color, onChoose: (Color) -> Unit) {
    val names = listOf(R.string.white, R.string.black, R.string.red, R.string.orange, R.string.yellow, R.string.green, R.string.blue, R.string.purple)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.Center) {
        Colors.forEachIndexed { i, color ->
            val name = stringResource(names[i])
            Box(
                Modifier.size(44.dp).selectable(color == chosen, role = Role.RadioButton) { onChoose(color) }.semantics { contentDescription = name },
                Alignment.Center,
            ) {
                Box(Modifier.size(if (color == chosen) 30.dp else 20.dp).background(color).border(1.dp, MaterialTheme.colorScheme.outlineVariant))
            }
        }
    }
}

@Composable
private fun TextBox(onClose: () -> Unit, onAdd: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    Question(stringResource(R.string.text), null, stringResource(R.string.add), onClose, { onAdd(text) }) {
        NameField(text, { text = it }, stringResource(R.string.your_text)) { onAdd(text) }
    }
}

@Composable
private fun EmojiBox(onClose: () -> Unit, onAdd: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    ActionBox(
        stringResource(R.string.emoji), null, onClose,
        listOfNotNull(Action(stringResource(R.string.cancel), onClick = onClose), Action(stringResource(R.string.add), strong = true) { onAdd(text) }.takeIf { text.isNotBlank() }),
        scroll = false,
    ) {
        LazyVerticalGrid(GridCells.Fixed(6), Modifier.heightIn(max = 300.dp)) {
            items(Emojis) { emoji ->
                Box(Modifier.size(48.dp).clickable { onAdd(emoji) }, Alignment.Center) { Text(emoji, fontSize = 26.sp) }
            }
        }
        // Every other one comes from the keyboard
        PlainField(
            text, { text = it }, stringResource(R.string.other_emoji), Modifier.fillMaxWidth().padding(vertical = 12.dp), stringResource(R.string.other_emoji),
            KeyboardOptions(imeAction = ImeAction.Done), KeyboardActions { onAdd(text) },
        )
    }
}

@Composable
private fun SizeBox(edit: Edit, source: Source, onClose: () -> Unit, onScale: (Float) -> Unit) {
    val (fullWidth, fullHeight) = edit.copy(scale = 1f).finalSize(source.width, source.height)
    var text by remember { mutableStateOf(edit.finalSize(source.width, source.height).first.toString()) }
    val width = text.toIntOrNull()?.takeIf { it in 1..fullWidth }
    val done = { if (width != null) onScale(width.toFloat() / fullWidth) }
    ActionBox(
        stringResource(R.string.resize), null, onClose,
        listOfNotNull(Action(stringResource(R.string.cancel), onClick = onClose), Action(stringResource(R.string.resize), strong = true, onClick = done).takeIf { width != null }),
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            PlainField(
                text, { text = it.filter(Char::isDigit).take(5) }, stringResource(R.string.width), Modifier.width(80.dp).padding(vertical = 12.dp), stringResource(R.string.width),
                KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done), KeyboardActions { done() },
            )
            val height = if (width != null) (width.toLong() * fullHeight / fullWidth).coerceAtLeast(1).toString() else "–"
            Text("× $height", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Tabs(listOf(100, 75, 50, 25).map { it to "$it %" }, width?.let { (it * 100f / fullWidth).roundToInt() } ?: 0) { text = (fullWidth * it / 100).coerceAtLeast(1).toString() }
    }
}
