// The folders, as tiles or as a list
package gallery.app.ui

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import gallery.app.R
import gallery.app.data.Folder
import gallery.app.data.MAX_FOLDER_COLUMNS
import gallery.app.data.Settings
import gallery.app.data.thumb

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
        ) {
            items(folders, { it.id }) { folder ->
                var hasMenu by remember { mutableStateOf(false) }
                Box {
                    val press = Modifier.combinedClickable(
                        onLongClickLabel = stringResource(R.string.menu).takeIf { choices != null },
                        onLongClick = if (choices != null) ({ hasMenu = true }) else null,
                    ) { onOpen(folder) }
                    if (isList) FolderRow(folder, side, press) else FolderTile(folder, side, press)
                    if (choices != null) {
                        ChoiceMenu(hasMenu, { hasMenu = false }) { choices(folder) }
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderTile(folder: Folder, side: Int, modifier: Modifier) {
    Column(modifier) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceContainer)) {
            Cover(folder, side, Modifier.fillMaxSize())
            if (folder.isPinned) {
                Box(Modifier.align(Alignment.TopStart).background(Color(0x99111111)).padding(4.dp)) { Pin(Color(0xFFE6E6E6)) }
            }
        }
        FolderName(folder, Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 14.dp), isSmall = true)
    }
}

@Composable
private fun FolderRow(folder: Folder, side: Int, modifier: Modifier) {
    Column(modifier) {
        HorizontalDivider(Modifier.padding(horizontal = SidePadding), color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.fillMaxWidth().padding(horizontal = SidePadding, vertical = 10.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Cover(folder, side, Modifier.size(64.dp))
            FolderName(folder, Modifier.weight(1f), isSmall = false)
            if (folder.isPinned) {
                Pin(MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Cover(folder: Folder, side: Int, modifier: Modifier) =
    AsyncImage(remember(folder.cover, side) { folder.cover.thumb(side) }, null, modifier, contentScale = ContentScale.Crop)

@Composable
private fun Pin(color: Color) = Icon(painterResource(R.drawable.ic_pin), stringResource(R.string.pinned), Modifier.size(14.dp), color)

@Composable
private fun FolderName(folder: Folder, modifier: Modifier, isSmall: Boolean) {
    val type = MaterialTheme.typography
    Column(modifier, Arrangement.spacedBy(if (isSmall) 2.dp else 4.dp)) {
        Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = if (isSmall) type.bodyMedium else type.titleMedium)
        Caps(
            pluralStringResource(R.plurals.items, folder.count, folder.count),
            style = type.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
