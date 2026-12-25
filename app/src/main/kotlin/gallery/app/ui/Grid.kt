// The edge-to-edge grid of photos, with a date above each day
package gallery.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import gallery.app.R
import gallery.app.data.Cell
import gallery.app.data.MAX_COLUMNS
import gallery.app.data.MIN_COLUMNS
import gallery.app.data.Photo
import gallery.app.data.clockTime
import gallery.app.data.dayName
import gallery.app.data.thumb
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

val Gap = 1.dp

// Below this many photos there is nothing to scroll fast through
private const val FAST_FROM = 200

@Composable
fun PhotoGrid(
    cells: List<Cell>,
    state: LazyGridState,
    columns: Int,
    onColumns: (Int) -> Unit,
    // Ids of the chosen photos
    selected: Set<Long>,
    // While choosing, a tap adds or takes away; a long press always begins choosing
    isSelecting: Boolean,
    onSelect: (Set<Long>) -> Unit,
    onOpen: (Cell.Tile) -> Unit,
) {
    val press = remember { LongPress() }
    val today = remember(cells) { LocalDate.now() }
    BoxWithConstraints(Modifier.fillMaxSize().pinchColumns(columns, MAX_COLUMNS, onColumns).dragToSelect(press, cells, state, selected, onSelect)) {
        // One size for all column counts that are close, so a pinch doesn't load everything again
        val side = with(LocalDensity.current) { (maxWidth / columns).roundToPx() }.let { if (it <= 256) 256 else 512 }
        LazyVerticalGrid(
            GridCells.Fixed(columns),
            Modifier.fillMaxSize(),
            state,
            PaddingValues(bottom = 32.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
            horizontalArrangement = Arrangement.spacedBy(Gap),
            verticalArrangement = Arrangement.spacedBy(Gap),
            // The finger chooses photos then
            userScrollEnabled = !press.isHeld,
        ) {
            items(
                cells,
                { it.key },
                { if (it is Cell.Day) GridItemSpan(maxLineSpan) else GridItemSpan(1) },
                { it is Cell.Day },
            ) { cell ->
                when (cell) {
                    is Cell.Day -> DayName(cell.date, today)
                    is Cell.Tile -> {
                        val id = cell.photo.id
                        val toggle = { onSelect(if (id in selected) selected - id else selected + id) }
                        Tile(cell.photo, side, if (isSelecting) id in selected else null, toggle) {
                            // The finger that pressed long goes up now; that is no tap
                            if (!press.isHeld) {
                                if (isSelecting) toggle() else onOpen(cell)
                            }
                        }
                    }
                }
            }
        }
        if (cells.size > FAST_FROM) {
            FastScroll(cells, state, today, Modifier.align(Alignment.TopEnd))
        }
    }
}

@Composable
private fun DayName(date: LocalDate, today: LocalDate) {
    Caps(
        dayName(date, today, stringResource(R.string.today), stringResource(R.string.yesterday)),
        Modifier.padding(start = SidePadding, end = SidePadding, top = 18.dp, bottom = 10.dp).semantics { heading() },
        MaterialTheme.typography.labelSmall,
        MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun Tile(photo: Photo, side: Int, isSelected: Boolean?, onSelect: () -> Unit, onTap: () -> Unit) {
    val select = stringResource(R.string.select)
    val label = if (photo.isVideo) stringResource(R.string.video_label, photo.name, clockTime(photo.duration)) else stringResource(R.string.photo_label, photo.name)
    Box(
        Modifier
            .aspectRatio(1f)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onTap)
            .semantics {
                contentDescription = label
                if (isSelected != null) this.selected = isSelected
                onLongClick(select) {
                    onSelect()
                    true
                }
            },
    ) {
        AsyncImage(remember(photo.uri, photo.modified, side) { photo.thumb(side) }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (photo.isVideo) {
            Text(
                // Android doesn't look at the length in folders with a .nomedia file
                if (photo.duration > 0) clockTime(photo.duration) else "▶",
                Modifier.align(Alignment.BottomEnd).background(Color(0x99111111)).padding(horizontal = 4.dp, vertical = 1.dp),
                Color(0xFFE6E6E6),
                style = MaterialTheme.typography.labelSmall,
            )
        }
        if (isSelected == true) {
            Box(Modifier.fillMaxSize().background(Color(0x80111111)))
        }
        if (isSelected != null) {
            Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(16.dp).background(Color(0x99111111)).border(1.dp, Color(0xFFE6E6E6)), Alignment.Center) {
                if (isSelected) Box(Modifier.size(8.dp).background(Color(0xFFE6E6E6)))
            }
        }
        if (photo.isFavorite) {
            Icon(painterResource(R.drawable.ic_star_filled), null, Modifier.align(Alignment.TopStart).padding(5.dp).size(12.dp), Color(0xFFE6E6E6))
        }
    }
}

private class LongPress {
    var isHeld by mutableStateOf(false)
    // Where the finger is, and how fast the list scrolls because it is near the edge
    var at = Offset.Zero
    var speed by mutableFloatStateOf(0f)
    var first = -1
    var before = emptySet<Long>()
}

// A long press begins choosing; dragging on chooses everything in between, and scrolls near the edges
@Composable
private fun Modifier.dragToSelect(press: LongPress, cells: List<Cell>, state: LazyGridState, selected: Set<Long>, onSelect: (Set<Long>) -> Unit): Modifier {
    val nowCells by rememberUpdatedState(cells)
    val nowSelected by rememberUpdatedState(selected)
    val select by rememberUpdatedState(onSelect)
    val haptic = LocalHapticFeedback.current
    fun cellAt(at: Offset): Int = state.layoutInfo.visibleItemsInfo.find {
        at.x >= it.offset.x && at.x < it.offset.x + it.size.width && at.y >= it.offset.y && at.y < it.offset.y + it.size.height
    }?.index ?: -1

    fun choose() {
        val last = cellAt(press.at)
        if (press.first < 0 || last < 0) return
        val range = minOf(press.first, last)..minOf(maxOf(press.first, last), nowCells.lastIndex)
        select(press.before + range.mapNotNull { (nowCells[it] as? Cell.Tile)?.photo?.id })
    }
    LaunchedEffect(press.speed) {
        while (press.speed != 0f) {
            state.scrollBy(press.speed)
            choose()
            delay(16)
        }
    }
    return pointerInput(press) {
        val edge = 72.dp.toPx()
        fun end() {
            press.isHeld = false
            press.speed = 0f
            press.first = -1
        }
        detectDragGesturesAfterLongPress(
            onDragStart = {
                val cell = cellAt(it)
                if (nowCells.getOrNull(cell) is Cell.Tile) {
                    press.isHeld = true
                    press.at = it
                    press.first = cell
                    press.before = nowSelected
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    choose()
                }
            },
            onDragEnd = ::end,
            onDragCancel = ::end,
        ) { change, _ ->
            if (press.first >= 0) {
                change.consume()
                press.at = change.position
                press.speed = when {
                    change.position.y < edge -> (change.position.y - edge) / 4
                    change.position.y > size.height - edge -> (change.position.y - size.height + edge) / 4
                    else -> 0f
                }
                choose()
            }
        }
    }
}

// Two fingers apart: bigger photos. The list doesn't get these events, so it doesn't scroll meanwhile.
@Composable
fun Modifier.pinchColumns(columns: Int, most: Int, onColumns: (Int) -> Unit): Modifier {
    val now by rememberUpdatedState(columns)
    val change by rememberUpdatedState(onColumns)
    return pointerInput(most) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var zoom = 1f
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.count { it.pressed } > 1) {
                    zoom *= event.calculateZoom()
                    if (zoom > 1.25f && now > MIN_COLUMNS) {
                        change(now - 1)
                        zoom = 1f
                    } else if (zoom < 0.8f && now < most) {
                        change(now + 1)
                        zoom = 1f
                    }
                    event.changes.forEach { it.consume() }
                }
            } while (event.changes.any { it.pressed })
        }
    }
}

// A thin line at the right edge that can be dragged; while it is, the date is next to it
@Composable
private fun FastScroll(cells: List<Cell>, state: LazyGridState, today: LocalDate, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    var dragged by remember { mutableStateOf(false) }
    var place by remember { mutableFloatStateOf(0f) }
    val shown by remember(cells) {
        derivedStateOf {
            val last = (cells.size - state.layoutInfo.visibleItemsInfo.size).coerceAtLeast(1)
            (state.firstVisibleItemIndex.toFloat() / last).coerceIn(0f, 1f)
        }
    }
    val newest by rememberUpdatedState(cells)
    BoxWithConstraints(modifier.fillMaxHeight().padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())) {
        val room = with(LocalDensity.current) { (maxHeight - 56.dp).toPx() }.coerceAtLeast(1f)
        val at = if (dragged) place else shown
        if (dragged) {
            val date = cells.dayAt((at * cells.lastIndex).roundToInt())
            if (date != null) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset { IntOffset(-32.dp.roundToPx(), (at * room).roundToInt() + 10.dp.roundToPx()) }
                        .background(MaterialTheme.colorScheme.background)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Caps(dayName(date, today, stringResource(R.string.today), stringResource(R.string.yesterday)), color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .offset { IntOffset(0, (at * room).roundToInt()) }
                .size(28.dp, 56.dp)
                .pointerInput(room) {
                    detectVerticalDragGestures(
                        onDragStart = {
                            place = shown
                            dragged = true
                        },
                        onDragEnd = { dragged = false },
                        onDragCancel = { dragged = false },
                    ) { change, amount ->
                        change.consume()
                        place = (place + amount / room).coerceIn(0f, 1f)
                        scope.launch { state.scrollToItem((place * newest.lastIndex).roundToInt()) }
                    }
                },
            Alignment.CenterEnd,
        ) {
            Box(Modifier.padding(end = 3.dp).width(3.dp).fillMaxHeight().background(MaterialTheme.colorScheme.onSurfaceVariant))
        }
    }
}

// The day that the cell at this place belongs to
private fun List<Cell>.dayAt(place: Int): LocalDate? {
    for (i in place.coerceIn(indices) downTo 0) {
        (this[i] as? Cell.Day)?.let { return it.date }
    }
    return null
}
