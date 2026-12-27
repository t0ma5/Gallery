// Goes through a month one photo at a time: keep it, or put it in the bin. The bin gets them all at once at the end, so
// Android asks at most one time, and until then nothing has happened to any photo.
package gallery.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import gallery.app.GalleryApp
import gallery.app.R
import gallery.app.data.Access
import gallery.app.data.Photo
import gallery.app.data.clockTime
import gallery.app.data.isHidden
import gallery.app.data.picture
import gallery.app.data.sizeName
import gallery.app.data.thumb
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val MonthName = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)

// key: 2026-06
class Month(val key: String, val name: String, val photos: List<Photo>)

// photos: newest first
fun monthsOf(photos: List<Photo>, zone: ZoneId = ZoneId.systemDefault()): List<Month> =
    photos.groupBy { YearMonth.from(Instant.ofEpochMilli(it.taken).atZone(zone)) }.map { (month, inside) -> Month(month.toString(), month.format(MonthName), inside) }

// Saved as the month, a space and the highest number of a photo then. New photos have higher ones.
fun tidiedUntil(saved: Set<String>, month: String): Long = saved.find { it.startsWith("$month ") }?.substringAfter(' ')?.toLongOrNull() ?: -1

fun withTidied(saved: Set<String>, month: String, last: Long): Set<String> = saved.filterTo(HashSet()) { !it.startsWith("$month ") }.apply { add("$month $last") }

// Saved as the month and the numbers of the photos in the order they were looked at, with a minus for the bin. So it can go on
// another day.
fun decisionsOf(saved: Set<String>, month: String): List<Long> = saved.find { it.startsWith("$month ") }?.split(' ')?.drop(1)?.mapNotNull { it.toLongOrNull() }.orEmpty()

fun withDecisions(saved: Set<String>, month: String, decisions: List<Long>): Set<String> =
    saved.filterTo(HashSet()) { !it.startsWith("$month ") }.apply { if (decisions.isNotEmpty()) add("$month ${decisions.joinToString(" ")}") }

@Composable
fun TidyScreen(app: GalleryApp, actions: PhotoActions, onClose: () -> Unit) {
    if (app.library.access == Access.NONE) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    // Not read yet, after Android ended the app
    val all = app.library.photos ?: return
    val settings = app.settings
    val hidden = settings.hidden
    val months = remember(all, hidden) { monthsOf(all.filterNot { isHidden(it, hidden) }) }
    var monthKey by rememberSaveable { mutableStateOf<String?>(null) }
    var isAtEnd by rememberSaveable { mutableStateOf(false) }
    var openId by rememberSaveable { mutableStateOf<Long?>(null) }
    val list = rememberLazyListState()
    val month = months.find { it.key == monthKey }
    if (month == null) {
        MonthList(months, settings.tidied, settings.tidying, list, onClose) {
            isAtEnd = false
            openId = null
            monthKey = it.key
        }
        return
    }
    val saved = settings.tidying
    val decisions = remember(saved, month.key) { decisionsOf(saved, month.key) }
    val decide = { all: List<Long> -> settings.tidying = withDecisions(settings.tidying, month.key, all) }
    val until = tidiedUntil(settings.tidied, month.key)
    // Later only what is new, or all once more
    val photos = remember(month, until) { month.photos.filter { it.id > until }.ifEmpty { month.photos } }
    val seen = remember(decisions) { decisions.toHashSet() }
    val left = photos.filter { it.id !in seen && -it.id !in seen }
    val chosen = photos.filter { -it.id in seen }
    val current = left.firstOrNull()
    val leave = { monthKey = null }
    val finish = { isWhole: Boolean, last: Long ->
        if (isWhole) settings.tidied = withTidied(settings.tidied, month.key, last)
        // What was kept stays decided when it goes on later
        decide(if (isWhole) emptyList() else decisionsOf(settings.tidying, month.key).filter { it > 0 })
        // Android may have asked while another month was opened
        if (monthKey == month.key) monthKey = null
    }
    val undo: @Composable () -> Unit = {
        if (decisions.isNotEmpty()) {
            IconAction(R.drawable.ic_undo, stringResource(R.string.undo), {
                decide(decisions.dropLast(1))
                isAtEnd = false
            })
        }
    }
    if (current == null || isAtEnd) {
        TidyEnd(month.name, chosen, current == null, leave, undo, { isAtEnd = false }, { finish(current == null, photos.maxOf { it.id }) }) { onDone ->
            val last = photos.maxOf { it.id }
            val isWhole = current == null
            actions.toBin(chosen) { isDone ->
                if (isDone) finish(isWhole, last)
                onDone()
            }
        }
        return
    }
    Box(Modifier.fillMaxSize().quietIf(openId == current.id)) {
        ToolScreen(month.name, { if (chosen.isEmpty()) leave() else isAtEnd = true }, undo) {
            val label = stringResource(R.string.open_file, current.name)
            Text(
                listOfNotNull(
                    stringResource(R.string.one_of, photos.size - left.size + 1, photos.size),
                    if (current.isVideo) clockTime(current.duration) else null,
                    sizeName(current.size),
                    current.path.trimEnd('/'),
                ).joinToString(" · "),
                Modifier.padding(horizontal = SidePadding).padding(bottom = 12.dp),
                MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
            )
            key(current.id) {
                Box(Modifier.weight(1f).fillMaxWidth().clickable(role = Role.Button) { openId = current.id }.semantics { contentDescription = label }) {
                    // The small one is there at once, the large one comes over it
                    AsyncImage(remember(current) { current.thumb(1024) }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    if (!current.isVideo) AsyncImage(remember(current) { current.picture() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                }
            }
            Row(Modifier.background(MaterialTheme.colorScheme.background).navigationBarsPadding().padding(SidePadding), Arrangement.spacedBy(8.dp)) {
                LineButton(stringResource(R.string.to_bin), { decide(decisions + -current.id) }, Modifier.weight(1f))
                LineButton(stringResource(R.string.keep), { decide(decisions + current.id) }, Modifier.weight(1f), strong = true)
            }
        }
    }
    // To zoom, or to play a video
    if (openId == current.id) {
        Viewer(listOf(current), 0, settings, actions, isOurs = true, {}) { openId = null }
    }
}

@Composable
private fun TidyEnd(
    month: String,
    chosen: List<Photo>,
    isWhole: Boolean,
    onClose: () -> Unit,
    undo: @Composable () -> Unit,
    onGoOn: () -> Unit,
    onNothing: () -> Unit,
    onBin: (() -> Unit) -> Unit,
) {
    // Android may still be asking, and a second tap would ask again
    var isBusy by remember { mutableStateOf(false) }
    ToolScreen(month, onClose, undo) {
        Column(Modifier.page().padding(horizontal = SidePadding, vertical = 24.dp), Arrangement.spacedBy(16.dp)) {
            Text(stringResource(if (isWhole) R.string.tidy_done else R.string.tidy_break), style = MaterialTheme.typography.headlineSmall)
            Text(
                if (chosen.isEmpty()) stringResource(R.string.tidy_nothing) else pluralStringResource(R.plurals.tidy_sum, chosen.size, chosen.size, sizeName(chosen.sumOf { it.size })),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyLarge,
            )
            FlowRow(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                if (!isWhole) LineButton(stringResource(R.string.go_on), onGoOn, strong = chosen.isEmpty())
                if (chosen.isNotEmpty()) {
                    LineButton(stringResource(R.string.to_bin), {
                        if (!isBusy) {
                            isBusy = true
                            onBin { isBusy = false }
                        }
                    }, strong = true)
                } else if (isWhole) {
                    LineButton(stringResource(R.string.done), onNothing, strong = true)
                }
            }
        }
    }
}

@Composable
private fun MonthList(months: List<Month>, tidied: Set<String>, tidying: Set<String>, list: LazyListState, onClose: () -> Unit, onOpen: (Month) -> Unit) {
    val colors = MaterialTheme.colorScheme
    ToolScreen(stringResource(R.string.tidy_up), onClose) {
        if (months.isEmpty()) {
            Empty(stringResource(R.string.no_photos))
            return@ToolScreen
        }
        Text(
            stringResource(R.string.tidy_note),
            Modifier.padding(horizontal = SidePadding).padding(bottom = 12.dp),
            colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        LazyColumn(Modifier.page().navigationBarsPadding(), list, PaddingValues(bottom = 32.dp)) {
            items(months, { it.key }) { month ->
                val until = tidiedUntil(tidied, month.key)
                HorizontalDivider(Modifier.padding(horizontal = SidePadding), color = colors.outlineVariant)
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { onOpen(month) }.heightIn(min = 56.dp).padding(horizontal = SidePadding, vertical = 10.dp),
                    Arrangement.spacedBy(16.dp),
                    Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                        Text(month.name, color = colors.onSurface, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "${pluralStringResource(R.plurals.items, month.photos.size, month.photos.size)} · ${sizeName(month.photos.sumOf { it.size })}",
                            color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    val isBegun = tidying.any { it.startsWith("${month.key} ") }
                    if (isBegun || month.photos.none { it.id > until }) {
                        Caps(stringResource(if (isBegun) R.string.begun else R.string.done), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
