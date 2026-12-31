// Photos that look nearly the same, to compare and to delete. Nothing is chosen by the app.
package gallery.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import gallery.app.GalleryApp
import gallery.app.R
import gallery.app.data.Access
import gallery.app.data.Photo
import gallery.app.data.findSimilar
import gallery.app.data.isHidden
import gallery.app.data.sizeName

@Composable
fun SimilarScreen(app: GalleryApp, actions: PhotoActions, onClose: () -> Unit) {
    if (app.library.access == Access.NONE) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    // Not read yet, after Android ended the app
    val all = app.library.photos ?: return
    var progress by remember { mutableFloatStateOf(0f) }
    var groups by remember { mutableStateOf<List<List<Long>>?>(null) }
    // For the bin
    var chosen by rememberSaveable(stateSaver = IdsSaver) { mutableStateOf(emptySet()) }
    // The group and the photo that are open in the viewer
    var openGroup by remember { mutableStateOf<List<Long>?>(null) }
    var openId by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(Unit) {
        val photos = all.filterNot { isHidden(it, app.settings.hidden) }
        groups = findSimilar(app, photos) { progress = it }.map { group -> group.map { it.id } }
    }
    val byId = remember(all) { all.associateBy { it.id } }
    val left = remember(groups, byId) { groups?.map { group -> group.mapNotNull(byId::get) }?.filter { it.size > 1 } }
    val toDelete = left.orEmpty().flatten().filter { it.id in chosen }
    val list = rememberLazyListState()
    Box(Modifier.fillMaxSize().quietIf(openId != null)) {
        ToolScreen(stringResource(R.string.similar), onClose, {
            if (toDelete.isNotEmpty()) {
                IconAction(R.drawable.ic_delete, stringResource(R.string.delete), { actions.toBin(toDelete) })
            }
        }) {
            when {
                left == null -> Empty(stringResource(R.string.comparing, (progress * 100).toInt()))
                left.isEmpty() -> Empty(stringResource(R.string.no_similar))
                else -> {
                    Text(
                        if (toDelete.isEmpty()) stringResource(R.string.similar_note) else stringResource(R.string.large_sum, toDelete.size, sizeName(toDelete.sumOf { it.size })),
                        Modifier.padding(horizontal = SidePadding).padding(bottom = 12.dp),
                        MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    LazyColumn(Modifier.page().navigationBarsPadding(), list, PaddingValues(bottom = 32.dp)) {
                        for (group in left) {
                            item(key = "line-${group[0].id}") { HorizontalDivider(Modifier.padding(horizontal = SidePadding, vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant) }
                            item(key = "compare-${group[0].id}") {
                                Box(Modifier.fillMaxWidth().padding(horizontal = SidePadding, vertical = 8.dp), Alignment.CenterEnd) {
                                    LineButton(stringResource(R.string.compare), { actions.open = Open.Compare(group.map { it.id }) })
                                }
                            }
                            items(group, { it.id }) { photo ->
                                val isChosen = photo.id in chosen
                                // One of each always stays
                                val canChoose = isChosen || group.count { it.id !in chosen } > 1
                                FileRow(photo, sizeAndPlace(photo), isChosen, canChoose, {
                                    openGroup = group.map { it.id }
                                    openId = photo.id
                                }) { chosen = if (isChosen) chosen - photo.id else chosen + photo.id }
                            }
                        }
                    }
                }
            }
        }
    }
    val shown = openGroup.orEmpty().mapNotNull(byId::get)
    if (openId != null && shown.isEmpty()) {
        LaunchedEffect(Unit) { openId = null }
    } else if (openId != null) {
        key(openGroup) {
            val first = remember { shown.indexOfFirst { it.id == openId }.coerceAtLeast(0) }
            Viewer(shown, first, app.settings, actions, isOurs = true, { openId = it.id }) { openId = null }
        }
    }
}

// What tells them apart
fun sizeAndPlace(photo: Photo) = listOfNotNull(
    if (photo.width > 0 && photo.height > 0) "${photo.width} × ${photo.height}" else null,
    sizeName(photo.size),
    photo.path.trimEnd('/'),
).joinToString(" · ")
