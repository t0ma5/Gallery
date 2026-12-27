// What takes the most room, to look at and to delete
package gallery.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.ContentScale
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
import gallery.app.data.isHidden
import gallery.app.data.sizeName
import gallery.app.data.thumb

// After so many the rest is small
private const val MOST_SHOWN = 200

fun largest(photos: List<Photo>, hidden: Set<String>): List<Photo> =
    photos.filterNot { isHidden(it, hidden) }.sortedByDescending { it.size }.take(MOST_SHOWN)

@Composable
fun LargeFilesScreen(app: GalleryApp, actions: PhotoActions, onClose: () -> Unit) {
    if (app.library.access == Access.NONE) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    // Not read yet, after Android ended the app
    val all = app.library.photos ?: return
    val hidden = app.settings.hidden
    val photos = remember(all, hidden) { largest(all, hidden) }
    // For the bin
    var chosen by rememberSaveable(stateSaver = IdsSaver) { mutableStateOf(emptySet()) }
    val toDelete = photos.filter { it.id in chosen }
    val list = rememberLazyListState()
    var openId by rememberSaveable { mutableStateOf<Long?>(null) }
    Box(Modifier.fillMaxSize().quietIf(openId != null)) {
        ToolScreen(stringResource(R.string.large_files), onClose, {
            if (toDelete.isNotEmpty()) {
                IconAction(R.drawable.ic_delete, stringResource(R.string.delete), { actions.toBin(toDelete) })
            }
        }) {
            if (photos.isEmpty()) {
                Empty(stringResource(R.string.no_photos))
                return@ToolScreen
            }
            Text(
                if (toDelete.isEmpty()) stringResource(R.string.large_note) else stringResource(R.string.large_sum, toDelete.size, sizeName(toDelete.sumOf { it.size })),
                Modifier.padding(horizontal = SidePadding).padding(bottom = 12.dp),
                MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            LazyColumn(Modifier.page().navigationBarsPadding(), list, PaddingValues(bottom = 32.dp)) {
                items(photos, { it.id }) { photo ->
                    val isChosen = photo.id in chosen
                    FileRow(photo, "${sizeName(photo.size)} · ${photo.path.trimEnd('/')}", isChosen, true, { openId = photo.id }) { chosen = if (isChosen) chosen - photo.id else chosen + photo.id }
                }
            }
        }
    }
    if (openId != null && photos.isEmpty()) {
        LaunchedEffect(Unit) { openId = null }
    } else if (openId != null) {
        // When the open one is deleted, the viewer goes on with the one that takes its place
        val first = remember { photos.indexOfFirst { it.id == openId }.coerceAtLeast(0) }
        Viewer(photos, first, app.settings, actions, isOurs = true, { openId = it.id }) { openId = null }
    }
}

// The picture opens it, the rest chooses it for the bin
@Composable
fun FileRow(photo: Photo, note: String, isChosen: Boolean, canChoose: Boolean, onOpen: () -> Unit, onToggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().toggleable(isChosen, enabled = canChoose, role = Role.Checkbox) { onToggle() }.padding(horizontal = SidePadding, vertical = 8.dp),
        Arrangement.spacedBy(16.dp),
        Alignment.CenterVertically,
    ) {
        val label = stringResource(R.string.open_file, photo.name)
        AsyncImage(
            remember(photo) { photo.thumb(256) },
            null,
            Modifier.size(56.dp).clickable(role = Role.Button, onClick = onOpen).semantics { contentDescription = label }.alpha(if (isChosen) 0.4f else 1f),
            contentScale = ContentScale.Crop,
        )
        Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
            Text(photo.name, maxLines = 1, overflow = TextOverflow.MiddleEllipsis, style = MaterialTheme.typography.bodyLarge)
            Text(note, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
        }
        if (isChosen) {
            Caps(stringResource(R.string.to_bin), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
    }
}
