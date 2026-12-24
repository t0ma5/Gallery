// Which screen is shown, and the first one
package gallery.app.ui

import android.Manifest.permission.READ_EXTERNAL_STORAGE
import android.Manifest.permission.READ_MEDIA_IMAGES
import android.Manifest.permission.READ_MEDIA_VIDEO
import android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as SystemSettings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import gallery.app.R
import gallery.app.data.Access
import gallery.app.data.Cell
import gallery.app.data.Folder
import gallery.app.data.Library
import gallery.app.data.Settings
import gallery.app.data.cellsOf
import gallery.app.data.foldersOf
import gallery.app.data.thumb

enum class Tab { ALL, FOLDERS, FAVORITES, VIDEOS }

@Composable
fun GalleryScreens(library: Library, settings: Settings) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (library.access == Access.NONE) {
            AskAccess(library)
        } else {
            Browse(library, settings)
        }
    }
}

@Composable
private fun Browse(library: Library, settings: Settings) {
    var tab by rememberSaveable { mutableStateOf(Tab.ALL) }
    var folderId by rememberSaveable { mutableStateOf<Long?>(null) }
    // The photo that is open in the viewer
    var openId by rememberSaveable { mutableStateOf<Long?>(null) }
    val all = library.photos ?: return
    val folders = remember(all) { foldersOf(all) }
    val folder = folders.find { it.id == folderId }
    val photos = remember(all, tab, folder?.id) {
        when {
            folder != null -> all.filter { it.folderId == folder.id }
            tab == Tab.FAVORITES -> all.filter { it.isFavorite }
            tab == Tab.VIDEOS -> all.filter { it.isVideo }
            else -> all
        }
    }
    val cells = remember(photos) { cellsOf(photos, byDay = true) }
    val saved = rememberSaveableStateHolder()
    val folderList = rememberLazyListState()

    BackHandler(folder != null || tab != Tab.ALL) {
        if (folder != null) folderId = null else tab = Tab.ALL
    }

    val place = folder?.id?.toString() ?: tab.name
    // Each list keeps its own place
    saved.SaveableStateProvider(place) {
        val grid = rememberLazyGridState()
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            TopRow {
                if (folder != null) {
                    IconAction(R.drawable.ic_back, stringResource(R.string.back), { folderId = null }, Modifier.padding(start = 6.dp))
                }
                Caps(
                    folder?.name ?: stringResource(R.string.app_name),
                    Modifier.weight(1f).padding(start = if (folder != null) 6.dp else SidePadding, end = 12.dp).semantics { heading() },
                    MaterialTheme.typography.labelLarge,
                )
                MenuAction(R.drawable.ic_more, stringResource(R.string.menu)) {
                    listOf(Choice(R.string.light_theme, settings.light) { settings.light = !settings.light })
                }
            }
            if (library.access == Access.SOME) {
                OnlySome(library)
            }
            if (folder == null) {
                Tabs(
                    listOf(
                        Tab.ALL to stringResource(R.string.all),
                        Tab.FOLDERS to stringResource(R.string.folders),
                        Tab.FAVORITES to stringResource(R.string.favorites),
                        Tab.VIDEOS to stringResource(R.string.videos),
                    ),
                    tab,
                ) { tab = it }
            }
            when {
                photos.isEmpty() -> Empty(stringResource(R.string.no_photos))
                folder == null && tab == Tab.FOLDERS -> FolderList(folders, folderList) { folderId = it.id }
                else -> PhotoGrid(cells, grid, settings.columns, { settings.columns = it }) { openId = it.photo.id }
            }
        }
        val start = openId?.let { id -> photos.indexOfFirst { it.id == id } } ?: -1
        if (openId != null && start == -1) {
            LaunchedEffect(openId) { openId = null }
        }
        if (start >= 0) {
            // The place where it was opened; swiping must not start it anew
            key(place) {
                val first = remember { start }
                Viewer(photos, first, { openId = it.id }) { openId = null }
            }
            // Closing the viewer shows the grid at the last photo
            LaunchedEffect(start) {
                val cell = cells.indexOfFirst { it is Cell.Tile && it.place == start }
                if (cell >= 0 && grid.layoutInfo.visibleItemsInfo.none { it.index == cell }) {
                    grid.scrollToItem((cell - settings.columns).coerceAtLeast(0))
                }
            }
        }
    }
}

@Composable
private fun FolderList(folders: List<Folder>, state: LazyListState, onOpen: (Folder) -> Unit) {
    LazyColumn(
        Modifier.page(),
        state,
        contentPadding = PaddingValues(bottom = 32.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
    ) {
        items(folders, { it.id }) { folder ->
            HorizontalDivider(Modifier.padding(horizontal = SidePadding), color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(folder) }.padding(horizontal = SidePadding, vertical = 10.dp),
                Arrangement.spacedBy(16.dp),
                Alignment.CenterVertically,
            ) {
                AsyncImage(remember(folder.cover) { folder.cover.thumb(256) }, null, Modifier.size(64.dp), contentScale = ContentScale.Crop)
                Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                    Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    Caps(
                        pluralStringResource(R.plurals.items, folder.count, folder.count),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private val Permissions = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, READ_MEDIA_VISUAL_USER_SELECTED)
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO)
    else -> arrayOf(READ_EXTERNAL_STORAGE)
}

@Composable
private fun AskAccess(library: Library) {
    val activity = LocalActivity.current
    // Android asks at most twice; after that only its settings help
    var isRefused by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) {
        library.refresh()
        isRefused = library.access == Access.NONE && activity?.shouldShowRequestPermissionRationale(Permissions.first()) == false
    }
    Box(Modifier.fillMaxSize().padding(SidePadding), Alignment.Center) {
        Column(Modifier.page(), Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.access_title), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.access_text), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.size(8.dp))
            if (isRefused) {
                LineButton(stringResource(R.string.open_settings), {
                    activity?.startActivity(Intent(SystemSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null)))
                }, strong = true)
            } else {
                LineButton(stringResource(R.string.allow), { ask.launch(Permissions) }, strong = true)
            }
        }
    }
}

// Android 14 and later: the user picked single photos instead of allowing all
@Composable
private fun OnlySome(library: Library) {
    val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) { library.refresh() }
    Row(Modifier.fillMaxWidth().padding(start = SidePadding, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.only_some),
            Modifier.weight(1f),
            MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        Box(Modifier.clickable { ask.launch(Permissions) }.padding(horizontal = 8.dp, vertical = 16.dp)) {
            Caps(stringResource(R.string.choose_more), color = MaterialTheme.colorScheme.onSurface)
        }
    }
}
