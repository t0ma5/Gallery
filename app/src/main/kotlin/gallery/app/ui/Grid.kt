// The edge-to-edge grid of photos, with a date above each day
package gallery.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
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
import kotlinx.coroutines.launch

private val Gap = 1.dp

// Below this many photos there is nothing to scroll fast through
private const val FAST_FROM = 200

@Composable
fun PhotoGrid(cells: List<Cell>, state: LazyGridState, columns: Int, onColumns: (Int) -> Unit, modifier: Modifier = Modifier, onOpen: (Cell.Tile) -> Unit) {
    val today = remember(cells) { LocalDate.now() }
    BoxWithConstraints(modifier.fillMaxSize().pinchColumns(columns, onColumns)) {
        // One size for all column counts that are close, so a pinch doesn't load everything again
        val side = with(LocalDensity.current) { (maxWidth / columns).roundToPx() }.let { if (it <= 256) 256 else 512 }
        LazyVerticalGrid(
            GridCells.Fixed(columns),
            Modifier.fillMaxSize(),
            state,
            PaddingValues(bottom = 32.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
            horizontalArrangement = Arrangement.spacedBy(Gap),
            verticalArrangement = Arrangement.spacedBy(Gap),
        ) {
            items(
                cells,
                { it.key },
                { if (it is Cell.Day) GridItemSpan(maxLineSpan) else GridItemSpan(1) },
                { it is Cell.Day },
            ) { cell ->
                when (cell) {
                    is Cell.Day -> DayName(cell.date, today)
                    is Cell.Tile -> Tile(cell.photo, side) { onOpen(cell) }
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
private fun Tile(photo: Photo, side: Int, onOpen: () -> Unit) {
    val label = if (photo.isVideo) stringResource(R.string.video_label, photo.name, clockTime(photo.duration)) else stringResource(R.string.photo_label, photo.name)
    Box(
        Modifier
            .aspectRatio(1f)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .combinedClickable(onClick = onOpen)
            .semantics { contentDescription = label },
    ) {
        AsyncImage(remember(photo.uri, photo.modified, side) { photo.thumb(side) }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (photo.isVideo) {
            Text(
                clockTime(photo.duration),
                Modifier.align(Alignment.BottomEnd).background(Color(0x99111111)).padding(horizontal = 4.dp, vertical = 1.dp),
                Color(0xFFE6E6E6),
                style = MaterialTheme.typography.labelSmall,
            )
        }
        if (photo.isFavorite) {
            Icon(painterResource(R.drawable.ic_star_filled), null, Modifier.align(Alignment.TopEnd).padding(5.dp).size(12.dp), Color(0xFFE6E6E6))
        }
    }
}

// Two fingers apart: bigger photos. The list doesn't get these events, so it doesn't scroll meanwhile.
@Composable
private fun Modifier.pinchColumns(columns: Int, onColumns: (Int) -> Unit): Modifier {
    val now by rememberUpdatedState(columns)
    val change by rememberUpdatedState(onColumns)
    return pointerInput(Unit) {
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
                    } else if (zoom < 0.8f && now < MAX_COLUMNS) {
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
