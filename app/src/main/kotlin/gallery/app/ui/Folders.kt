// The folders, as tiles or as a list
package gallery.app.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import gallery.app.R
import gallery.app.data.Folder
import gallery.app.data.MAX_FOLDER_COLUMNS
import gallery.app.data.Settings
import gallery.app.data.sizeName
import gallery.app.data.thumb
import java.util.Locale

// choices: what a long press offers for a folder; null = nothing
@Composable
fun FolderGrid(folders: List<Folder>, state: LazyGridState, settings: Settings, choices: ((Folder) -> List<Choice>)?, onOpen: (Folder) -> Unit) {
    val isList = settings.folderList
    val columns = if (isList) 1 else settings.folderColumns
    val outer = if (isList) Modifier.page() else Modifier.fillMaxSize().pinchColumns(columns, MAX_FOLDER_COLUMNS) { settings.folderColumns = it }
    BoxWithConstraints(outer) {
        val side = with(LocalDensity.current) { (maxWidth / columns).roundToPx() }.let { if (it <= 256 || isList) 256 else 512 }
        LazyVerticalGrid(
            GridCells.Fixed(columns),
            Modifier.fillMaxSize(),
            state,
            PaddingValues(bottom = 32.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
            horizontalArrangement = Arrangement.spacedBy(Gap),
            verticalArrangement = Arrangement.spacedBy(if (isList) 0.dp else Gap),
        ) {
            items(folders, { it.id }) { folder ->
                var hasMenu by remember { mutableStateOf(false) }
                Box {
                    val press = Modifier.combinedClickable(
                        onLongClickLabel = stringResource(R.string.menu).takeIf { choices != null },
                        onLongClick = if (choices != null) ({ hasMenu = true }) else null,
                    ) { onOpen(folder) }
                    if (isList) FolderRow(folder, side, settings, press) else FolderTile(folder, side, columns, settings, press)
                    if (choices != null) {
                        ChoiceMenu(hasMenu, { hasMenu = false }) { choices(folder) }
                    }
                }
            }
        }
    }
}

// Everything is inside the picture, so there is no empty space between folders
@Composable
private fun FolderTile(folder: Folder, side: Int, columns: Int, settings: Settings, modifier: Modifier) {
    val isSmall = columns > 3
    val info = listOfNotNull(
        String.format(Locale.ENGLISH, "%,d", folder.count).takeIf { settings.folderCounts },
        // No room for both in the smallest tiles
        sizeName(folder.size).takeIf { settings.folderSizes && (columns < MAX_FOLDER_COLUMNS || !settings.folderCounts) },
    ).joinToString(" · ")
    val label = labelOf(folder)
    Box(modifier.fillMaxWidth().aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceContainer).semantics { contentDescription = label }) {
        Cover(folder, side, Modifier.fillMaxSize())
        if (settings.folderNames || info.isNotEmpty()) {
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xD9000000))))
                    .padding(start = 7.dp, end = 7.dp, top = 26.dp, bottom = 6.dp),
            ) {
                if (settings.folderNames) {
                    val style = MaterialTheme.typography.titleMedium.copy(fontSize = if (isSmall) 12.sp else 14.sp, lineHeight = if (isSmall) 16.sp else 19.sp)
                    Text(folder.name, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = style)
                }
                if (info.isNotEmpty()) {
                    val style = MaterialTheme.typography.bodySmall.copy(fontSize = if (isSmall) 10.sp else 11.sp, lineHeight = if (isSmall) 13.sp else 15.sp)
                    Text(info, color = Color(0xFFD6D6D6), maxLines = 1, overflow = TextOverflow.Ellipsis, style = style)
                }
            }
        }
        if (folder.isPinned) {
            Box(Modifier.align(Alignment.TopStart).background(Color(0x99111111)).padding(4.dp)) { Pin(Color(0xFFE6E6E6)) }
        }
    }
}

// In a list the name always stays: without it there would be only a small picture in an empty row
@Composable
private fun FolderRow(folder: Folder, side: Int, settings: Settings, modifier: Modifier) {
    val label = labelOf(folder)
    Column(modifier.semantics { contentDescription = label }) {
        HorizontalDivider(Modifier.padding(horizontal = SidePadding), color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.fillMaxWidth().padding(horizontal = SidePadding, vertical = 10.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Cover(folder, side, Modifier.size(64.dp))
            Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                val info = listOfNotNull(
                    pluralStringResource(R.plurals.items, folder.count, folder.count).takeIf { settings.folderCounts },
                    sizeName(folder.size).takeIf { settings.folderSizes },
                ).joinToString(" · ")
                if (info.isNotEmpty()) {
                    Caps(info, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (folder.isPinned) {
                Pin(MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

// A screen reader says all of it, also what is not shown
@Composable
private fun labelOf(folder: Folder) =
    stringResource(R.string.folder_label, folder.name, pluralStringResource(R.plurals.items, folder.count, folder.count), sizeName(folder.size))

@Composable
private fun Cover(folder: Folder, side: Int, modifier: Modifier) =
    AsyncImage(remember(folder.cover, side) { folder.cover.thumb(side) }, null, modifier, contentScale = ContentScale.Crop)

@Composable
private fun Pin(color: Color) = Icon(painterResource(R.drawable.ic_pin), stringResource(R.string.pinned), Modifier.size(14.dp), color)

// What the folders show besides their pictures
@Composable
fun FolderInfoBox(settings: Settings, onClose: () -> Unit) {
    ActionBox(stringResource(R.string.folder_info), null, onClose, listOf(Action(stringResource(R.string.done), strong = true, onClick = onClose))) {
        Column {
            InfoRow(R.string.name, settings.folderNames) { settings.folderNames = it }
            InfoRow(R.string.file_count, settings.folderCounts) { settings.folderCounts = it }
            InfoRow(R.string.folder_size, settings.folderSizes) { settings.folderSizes = it }
        }
    }
}

@Composable
private fun InfoRow(@StringRes text: Int, isOn: Boolean, onChange: (Boolean) -> Unit) =
    BoxRow(stringResource(text) + if (isOn) "  •" else "", null, Modifier.semantics { toggleableState = ToggleableState(isOn) }) { onChange(!isOn) }
