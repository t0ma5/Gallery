// Screens and boxes of the extra tools: duplicates, trimming, collage, tags, text in photos
package gallery.app.ui

import android.graphics.Bitmap
import android.text.format.Formatter
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import gallery.app.GalleryApp
import gallery.app.R
import gallery.app.data.Layout
import gallery.app.data.Photo
import gallery.app.data.Place
import gallery.app.data.Tags
import gallery.app.data.clockTime
import gallery.app.data.collage
import gallery.app.data.compress
import gallery.app.data.findDuplicates
import gallery.app.data.isHidden
import gallery.app.data.readSource
import gallery.app.data.tagsIn
import gallery.app.data.thumb
import gallery.app.data.trimVideo
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun ToolScreen(title: String, onClose: () -> Unit, action: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        TopRow {
            IconAction(R.drawable.ic_back, stringResource(R.string.back), onClose, Modifier.padding(start = 6.dp))
            Caps(title, Modifier.weight(1f).padding(start = 6.dp, end = 12.dp).semantics { heading() }, MaterialTheme.typography.labelLarge)
            action()
        }
        content()
    }
}

@Composable
fun DuplicatesScreen(app: GalleryApp, actions: PhotoActions, onClose: () -> Unit) {
    var progress by remember { mutableFloatStateOf(0f) }
    var groups by remember { mutableStateOf<List<List<Photo>>?>(null) }
    // Chosen for the bin
    var chosen by remember { mutableStateOf(emptySet<Long>()) }
    LaunchedEffect(Unit) {
        val photos = app.library.photos.orEmpty().filterNot { isHidden(it, app.settings.hidden) }
        val found = findDuplicates(app.contentResolver, photos) { progress = it }
        groups = found
        chosen = found.flatMap { it.drop(1) }.mapTo(HashSet()) { it.id }
    }
    val all = app.library.photos
    val left = remember(groups, all) {
        val ids = all.orEmpty().mapTo(HashSet()) { it.id }
        groups?.map { group -> group.filter { it.id in ids } }?.filter { it.size > 1 }
    }
    val toDelete = left.orEmpty().flatten().filter { it.id in chosen }
    ToolScreen(stringResource(R.string.duplicates), onClose, {
        if (toDelete.isNotEmpty()) {
            IconAction(R.drawable.ic_delete, stringResource(R.string.delete), { actions.toBin(toDelete) })
        }
    }) {
        when {
            left == null -> Empty(stringResource(R.string.comparing, (progress * 100).toInt()))
            left.isEmpty() -> Empty(stringResource(R.string.no_duplicates))
            else -> {
                Text(
                    pluralStringResource(R.plurals.duplicates_sum, toDelete.size, toDelete.size, Formatter.formatShortFileSize(app, toDelete.sumOf { it.size })),
                    Modifier.padding(horizontal = SidePadding).padding(bottom = 12.dp),
                    MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
                LazyColumn(Modifier.page().navigationBarsPadding(), contentPadding = PaddingValues(bottom = 32.dp)) {
                    for (group in left) {
                        item(key = "line-${group[0].id}") { HorizontalDivider(Modifier.padding(horizontal = SidePadding, vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant) }
                        items(group, { it.id }) { photo ->
                            val isChosen = photo.id in chosen
                            // One of each always stays
                            val canChoose = isChosen || group.count { it.id !in chosen } > 1
                            DuplicateRow(photo, isChosen, canChoose) { chosen = if (isChosen) chosen - photo.id else chosen + photo.id }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DuplicateRow(photo: Photo, isChosen: Boolean, canChoose: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(isChosen, enabled = canChoose, role = Role.Checkbox) { onToggle() }.padding(horizontal = SidePadding, vertical = 8.dp),
        Arrangement.spacedBy(16.dp),
        Alignment.CenterVertically,
    ) {
        AsyncImage(remember(photo) { photo.thumb(256) }, null, Modifier.size(56.dp).alpha(if (isChosen) 0.4f else 1f), contentScale = ContentScale.Crop)
        Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
            Text(photo.name, maxLines = 1, overflow = TextOverflow.MiddleEllipsis, style = MaterialTheme.typography.bodyLarge)
            Text(photo.path.trimEnd('/'), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.StartEllipsis, style = MaterialTheme.typography.bodySmall)
        }
        Caps(
            stringResource(if (isChosen) R.string.to_bin else R.string.keep),
            style = MaterialTheme.typography.labelSmall,
            color = if (isChosen) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
fun TrimScreen(app: GalleryApp, video: Photo, messages: Messages, onClose: () -> Unit) {
    val length = video.duration.coerceAtLeast(1)
    var from by remember { mutableFloatStateOf(0f) }
    var to by remember { mutableFloatStateOf(1f) }
    var job by remember { mutableStateOf<Job?>(null) }
    // Half a second at least
    val least = (500f / length).coerceAtMost(1f)
    val saved = stringResource(R.string.saved)
    val failed = stringResource(R.string.not_saved)
    val stop = {
        job?.cancel()
        onClose()
    }
    ToolScreen(stringResource(R.string.trim), stop, {
        if (job != null) {
            Caps(stringResource(R.string.saving), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else if (from > 0f || to < 1f) {
            IconAction(R.drawable.ic_check, stringResource(R.string.save), {
                job = app.scope.launch {
                    val isDone = trimVideo(app, app.changes, video, (from * length).roundToLong(), (to * length).roundToLong())
                    messages.show(if (isDone) saved else failed)
                    onClose()
                }
            })
        }
    }) {
        Column(Modifier.navigationBarsPadding()) {
            // Jumps to the end that is being moved
            var shown by remember { mutableFloatStateOf(0f) }
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { FrameAt(video, (shown * length).roundToLong()) }
            Column(Modifier.padding(horizontal = SidePadding, vertical = 12.dp)) {
                TrimRow(R.string.start, from, length) {
                    from = it.coerceIn(0f, (to - least).coerceAtLeast(0f))
                    shown = from
                }
                TrimRow(R.string.end, to, length) {
                    to = it.coerceIn((from + least).coerceAtMost(1f), 1f)
                    shown = to
                }
                Caps(stringResource(R.string.new_length, clockTime(((to - from) * length).roundToLong())), Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun TrimRow(name: Int, value: Float, length: Long, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val time = clockTime((value * length).roundToLong())
        Caps(stringResource(name), Modifier.padding(end = 12.dp), MaterialTheme.typography.labelSmall, MaterialTheme.colorScheme.onSurfaceVariant)
        SeekLine(value, onChange, stringResource(name), Modifier.weight(1f), time)
        Text(time, Modifier.padding(start = 8.dp), MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun CollageBox(app: GalleryApp, photos: List<Photo>, messages: Messages, onClose: () -> Unit) {
    val context = LocalContext.current
    var layout by remember { mutableStateOf(if (photos.size > 2) Layout.GRID else Layout.SIDE) }
    var isSaving by remember { mutableStateOf(false) }
    val small by produceState<List<Bitmap>?>(null, photos) { value = readAll(context, photos, 500_000) }
    val preview by produceState<Bitmap?>(null, small, layout) {
        value = small?.let { images -> withContext(Dispatchers.Default) { collage(images, layout, 400) } }
    }
    val saved = stringResource(R.string.saved)
    val failed = stringResource(R.string.not_saved)
    val save = {
        isSaving = true
        app.scope.launch {
            val images = readAll(app, photos, 6_000_000)
            val isDone = images != null && withContext(Dispatchers.Default) {
                try {
                    val image = collage(images, layout, 2000)
                    val name = "Collage_${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.ENGLISH))}.jpg"
                    app.changes.create(name, "image/jpeg", Place(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY, "Pictures/Collages/"), null) { compress(image, "image/jpeg", it) } != null
                } catch (e: IOException) {
                    Log.w("Gallery", "The collage was not saved", e)
                    false
                } catch (e: RuntimeException) {
                    Log.w("Gallery", "The collage was not saved", e)
                    false
                } catch (e: OutOfMemoryError) {
                    Log.w("Gallery", "The collage is too big", e)
                    false
                }
            }
            app.library.refresh()
            messages.show(if (isDone) saved else failed)
            onClose()
        }
        Unit
    }
    ActionBox(
        stringResource(R.string.collage), null, { if (!isSaving) onClose() },
        listOfNotNull(
            Action(stringResource(R.string.cancel), onClick = onClose).takeIf { !isSaving },
            Action(stringResource(if (isSaving) R.string.saving else R.string.save), strong = true) { if (!isSaving) save() }.takeIf { small != null },
        ),
    ) {
        Box(Modifier.fillMaxWidth().height(260.dp), Alignment.Center) {
            preview?.let { image -> Image(remember(image) { image.asImageBitmap() }, stringResource(R.string.collage), Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        }
        Tabs(
            listOfNotNull(
                Layout.SIDE to stringResource(R.string.beside),
                Layout.STACK to stringResource(R.string.stacked),
                (Layout.GRID to stringResource(R.string.grid)).takeIf { photos.size > 2 },
            ),
            layout,
        ) { layout = it }
    }
}

private suspend fun readAll(context: android.content.Context, photos: List<Photo>, pixels: Int): List<Bitmap>? = withContext(Dispatchers.IO) {
    try {
        photos.map { readSource(context, it.uri, it.mime, pixels).bitmap }
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        Log.w("Gallery", "A photo of the collage can't be read", e)
        null
    } catch (e: RuntimeException) {
        Log.w("Gallery", "A photo of the collage can't be read", e)
        null
    } catch (e: OutOfMemoryError) {
        Log.w("Gallery", "The collage is too big", e)
        null
    }
}

@Composable
fun TagsBox(tags: Tags, photos: List<Photo>, onClose: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val used = photos.flatMap { tags.of(it) }.distinct().sortedBy { it.lowercase() }
    val others = tags.known.filter { it !in used }.take(20)
    val add = {
        val new = tagsIn(text)
        if (new.isEmpty()) {
            onClose()
        } else {
            tags.add(photos, new)
            text = ""
        }
    }
    ActionBox(
        stringResource(R.string.tags), null, onClose,
        listOf(Action(stringResource(if (text.isBlank()) R.string.done else R.string.add), strong = true, onClick = add)),
    ) {
        if (used.isNotEmpty()) {
            FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                for (tag in used) {
                    val remove = stringResource(R.string.remove_tag, tag)
                    Row(
                        Modifier.background(MaterialTheme.colorScheme.outlineVariant).clickable(onClickLabel = remove) { tags.remove(photos, tag) }.padding(start = 12.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                        Arrangement.spacedBy(6.dp),
                        Alignment.CenterVertically,
                    ) {
                        Text(tag, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
                        Icon(painterResource(R.drawable.ic_close), null, Modifier.size(14.dp), MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        NameField(text, { text = it }, stringResource(R.string.new_tag), add)
        if (others.isNotEmpty()) {
            FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
                for (tag in others) {
                    Text("+ $tag", Modifier.clickable { tags.add(photos, listOf(tag)) }.padding(8.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

// text: null while it is still being read
@Composable
fun FoundTextBox(text: String?, onCopy: (String) -> Unit, onClose: () -> Unit) {
    ActionBox(
        stringResource(R.string.text_in_photo), null, onClose,
        listOfNotNull(
            Action(stringResource(R.string.close), onClick = onClose),
            Action(stringResource(R.string.copy), strong = true) { onCopy(text.orEmpty()) }.takeIf { !text.isNullOrEmpty() },
        ),
    ) {
        when {
            text == null -> Text(stringResource(R.string.reading_text), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            text.isEmpty() -> Text(stringResource(R.string.no_text), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            else -> SelectionContainer { Text(text, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}
