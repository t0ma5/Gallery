// Which screen is shown, and the first one with its lists
package gallery.app.ui

import android.Manifest.permission.ACCESS_MEDIA_LOCATION
import android.Manifest.permission.READ_EXTERNAL_STORAGE
import android.Manifest.permission.READ_MEDIA_IMAGES
import android.Manifest.permission.READ_MEDIA_VIDEO
import android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
import android.content.Intent
import android.content.res.Resources
import android.net.Uri
import android.os.Build
import android.provider.Settings as SystemSettings
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import gallery.app.GalleryApp
import gallery.app.R
import gallery.app.askForUnlock
import gallery.app.data.Access
import gallery.app.data.Cell
import gallery.app.data.Folder
import gallery.app.data.Library
import gallery.app.data.Photo
import gallery.app.data.Sort
import gallery.app.data.canChangeFolder
import gallery.app.data.canLoseLocation
import gallery.app.data.canSetDate
import gallery.app.data.cellsOf
import gallery.app.data.coversOf
import gallery.app.data.folderKey
import gallery.app.data.foldersOf
import gallery.app.data.isHidden
import gallery.app.data.matches
import gallery.app.data.onThisDay
import gallery.app.data.openBranches
import gallery.app.data.searchText
import gallery.app.data.sorted
import gallery.app.data.treeOf
import gallery.app.data.withCover
import java.time.LocalDate

// What another app asked for
class Pick(val images: Boolean, val videos: Boolean, val many: Boolean)

// Where the app begins: one of the lists, or a photo
class Start(val place: String?, val photo: Long?)

private enum class Where { ALL, FOLDERS, FAVORITES, VIDEOS, DAY, HIDDEN, BIN, HIDDEN_BIN }

// single: a photo that another app opened; pick: another app wants some
@Composable
fun GalleryScreens(
    app: GalleryApp,
    single: Photo? = null,
    // single is to be edited, not only shown
    toEdit: Boolean = false,
    pick: Pick? = null,
    onPicked: (List<Photo>) -> Unit = {},
    // From a shortcut or the widget
    begin: Start? = null,
    onClose: () -> Unit = {},
) {
    var start by remember(begin) { mutableStateOf(begin) }
    val host = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val undo = stringResource(R.string.undo)
    val context = LocalContext.current
    val messages = remember(host, undo) { Messages(scope, host, undo, context.getSystemService(AccessibilityManager::class.java)) }
    val actions = rememberPhotoActions(app, messages)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().quietIf(actions.open != null || actions.tool != null)) {
                when {
                    single != null && toEdit -> {
                        // The one of the media index has its real date, which may be written into the file
                        val ours = app.library.photos?.find { it.id == single.id }
                        Editor(app, ours ?: single, isOurs = ours != null, actions, onClose)
                    }
                    single != null -> Outside(app, single, actions, onClose)
                    app.library.access == Access.NONE -> AskAccess(app.library)
                    // Another app that wants a photo has no use for it
                    !app.library.seesAll && !app.settings.askedAll && pick == null -> AskAllFiles(actions) { app.settings.askedAll = true }
                    else -> Browse(app, actions, pick, onPicked, start) { start = null }
                }
            }
            val close = { actions.open = null }
            // Under the others, so it is still there when the editor closes
            actions.tool?.let { tool ->
                Box(Modifier.fillMaxSize().pointerInput(Unit) { }.quietIf(actions.open != null)) {
                    val leave = { actions.tool = null }
                    when (tool) {
                        Page.SIMILAR -> SimilarScreen(app, actions, leave)
                        Page.LARGE -> LargeFilesScreen(app, actions, leave)
                        Page.TIDY -> TidyScreen(app, actions, leave)
                    }
                }
            }
            actions.open?.let { open ->
                // Touches where the page has nothing must not reach what is under it
                Box(Modifier.fillMaxSize().pointerInput(Unit) { }) {
                    when (open) {
                        is Open.Edit -> Editor(app, open.photo, isOurs = true, actions, close)
                        is Open.Trim -> TrimScreen(app, open.video, messages, close)
                        is Open.Panorama -> PanoramaScreen(open.photo, close)
                        is Open.Compare -> CompareScreen(app, actions, open.ids, close)
                        Open.Duplicates -> DuplicatesScreen(app, actions, close)
                        Open.Settings -> SettingsPage(app, actions, close)
                    }
                }
            }
            AskBoxes(app, actions)
            SnackbarHost(host, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().besideCutout()) { Banner(it) }
        }
    }
}

// Something covers it: a screen reader must not read it
fun Modifier.quietIf(isCovered: Boolean) = if (isCovered) clearAndSetSemantics { } else this

// The photo another app opened. When the media index knows it, swiping goes on through its folder.
@Composable
private fun Outside(app: GalleryApp, single: Photo, actions: PhotoActions, onClose: () -> Unit) {
    val all = app.library.photos
    if (all == null && app.library.access != Access.NONE) {
        return
    }
    val ours = all?.find { it.id == single.id }
    // Once it was found it stays "ours", also after it was deleted
    val folder = remember(single.id) { ours?.folderId }
    // The rest of a hidden folder stays hidden
    val photos = if (folder == null) listOf(single) else all.orEmpty().filter { it.folderId == folder && (it.id == single.id || !isHidden(it, app.settings.hidden)) }
    if (photos.isEmpty()) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val start = remember { photos.indexOfFirst { it.id == single.id }.coerceAtLeast(0) }
    Viewer(photos, start, app.settings, actions, isOurs = folder != null, {}, onClose)
}

val IdsSaver = listSaver<Set<Long>, Long>({ it.toList() }, { it.toSet() })

@Composable
private fun Browse(app: GalleryApp, actions: PhotoActions, pick: Pick?, onPicked: (List<Photo>) -> Unit, begin: Start?, onBegun: () -> Unit) {
    val library = app.library
    val settings = app.settings
    val activity = LocalActivity.current
    var where by rememberSaveable { mutableStateOf(Where.ALL) }
    var folderId by rememberSaveable { mutableStateOf<Long?>(null) }
    // The photo that is open in the viewer
    var openId by rememberSaveable { mutableStateOf<Long?>(null) }
    var words by rememberSaveable { mutableStateOf<String?>(null) }
    var selected by rememberSaveable(stateSaver = IdsSaver) { mutableStateOf(emptySet()) }
    var askSort by remember { mutableStateOf(false) }
    // In the open folder
    var onlyFavorites by rememberSaveable { mutableStateOf(false) }
    // Folders inside folders: the open ones, from the top on
    var trail by rememberSaveable { mutableStateOf(emptyList<String>()) }

    // After Android ended the app the hidden folders would be open again, without being asked
    val isShut = pick == null && (where == Where.HIDDEN || where == Where.HIDDEN_BIN) && !app.lock.isHiddenOpen && app.lock.asksForHidden
    LaunchedEffect(isShut) {
        if (isShut) {
            actions.open = null
            actions.ask = null
            folderId = null
            onlyFavorites = false
            openId = null
            words = null
            selected = emptySet()
            where = Where.ALL
        }
    }
    LaunchedEffect(where) { if (pick == null && where != Where.HIDDEN && where != Where.HIDDEN_BIN) app.lock.closeHidden() }

    LaunchedEffect(begin) {
        if (begin != null) {
            actions.open = null
            actions.tool = null
            trail = emptyList()
            folderId = null
            onlyFavorites = false
            selected = emptySet()
            openId = begin.photo
            words = if (begin.place == "search") "" else null
            where = when (begin.place) {
                "favorites" -> Where.FAVORITES
                "bin" -> Where.BIN
                else -> Where.ALL
            }
            onBegun()
        }
    }

    if (isShut) return
    val everything = library.photos ?: return
    val hasUnfinished = pick == null && app.changes.unfinished.isNotEmpty()
    LaunchedEffect(hasUnfinished) { if (hasUnfinished) actions.repair() }
    val broken = app.changes.broken.size
    if (pick == null && broken > 0 && !library.seesAll) {
        Question(
            stringResource(R.string.put_back_title), pluralStringResource(R.plurals.put_back_text, broken, broken), stringResource(R.string.put_back),
            app.changes::leaveBroken, actions::putBack,
        )
    }
    val hidden = settings.hidden
    val noMedia = library.noMedia
    val known = remember(everything, noMedia, pick) {
        if (pick == null) everything + noMedia else everything.filter { if (it.isVideo) pick.videos else pick.images }
    }
    val inHidden = where == Where.HIDDEN && pick == null
    val all = remember(known, hidden, inHidden) { known.filter { isHidden(it, hidden) == inHidden } }
    val pinned = settings.pinned
    val covers = settings.covers
    val folders = remember(all, pinned, covers) { foldersOf(all, pinned, coversOf(covers)) }
    val folder = folders.find { it.id == folderId }
    val hasTree = settings.folderTree && where == Where.FOLDERS
    val tree = remember(folders, pinned, hasTree) { if (hasTree) treeOf(folders, pinned) else emptyList() }
    val open = remember(tree, trail) { openBranches(tree, trail) }
    // One of them was renamed, moved or emptied, or the setting was turned off
    LaunchedEffect(open.size, trail, hasTree) { if (open.size < trail.size && hasTree) trail = trail.take(open.size) }
    val branch = open.lastOrNull()
    val search = words
    val sort = Sort.entries.find { it.name == settings.sort } ?: Sort.NEWEST
    val texts = remember(all, search != null) { if (search != null) all.associate { it.id to searchText(it, app.tags.of(it)) } else emptyMap() }
    val inBin = where == Where.BIN || where == Where.HIDDEN_BIN
    // What was in hidden folders has a bin of its own, behind the same lock
    val bin = remember(library.bin, hidden, where) { library.bin.filter { isHidden(it, hidden) == (where == Where.HIDDEN_BIN) } }
    // Looked at again when the list is opened or read anew, so it doesn't stay on yesterday
    val today = remember(where, everything) { LocalDate.now() }
    val photos = remember(all, where, today, folder?.id, search, sort, bin, onlyFavorites) {
        // Those from folders with a .nomedia file are only in their folders
        val listed = if (noMedia.isEmpty()) all else all.filterNot { it.isNoMedia }
        val base = when {
            inBin -> bin
            folder != null -> all.filter { it.folderId == folder.id && (!onlyFavorites || it.isFavorite) }
            where == Where.FAVORITES -> listed.filter { it.isFavorite }
            where == Where.VIDEOS -> listed.filter { it.isVideo }
            where == Where.DAY -> onThisDay(listed, today)
            (where == Where.FOLDERS || inHidden) && search.isNullOrBlank() -> all
            else -> listed
        }
        sorted(if (search.isNullOrBlank() || inBin) base else base.filter { matches(texts[it.id].orEmpty(), search) }, sort)
    }
    val cells = remember(photos, sort) { cellsOf(photos, byDay = sort == Sort.NEWEST || sort == Sort.OLDEST) }
    val ids = remember(photos) { photos.mapTo(HashSet()) { it.id } }
    val chosen = remember(selected, photos) { photos.filter { it.id in selected } }
    // Photos that are gone meanwhile are no longer chosen, also when they come back
    LaunchedEffect(ids) {
        if (!ids.containsAll(selected)) selected = selected.filterTo(HashSet()) { it in ids }
    }
    // It was renamed, moved or emptied. Coming back later must not open it by itself.
    LaunchedEffect(folder == null) {
        if (folder == null) {
            folderId = null
            onlyFavorites = false
        }
    }
    val isSelecting = chosen.isNotEmpty() || inBin || pick?.many == true
    val showFolders = folder == null && (where == Where.FOLDERS || inHidden) && search.isNullOrBlank()
    val holder = rememberSaveableStateHolder()
    val topGrid = rememberLazyGridState()
    // Going back up shows each at the place where it was
    val branchGrids = remember { HashMap<String, LazyGridState>() }
    val folderGrid = if (branch == null) topGrid else branchGrids.getOrPut(branch.key) { LazyGridState() }
    val clear = { selected = emptySet() }
    val back = {
        when {
            chosen.isNotEmpty() -> clear()
            search != null -> words = null
            folder != null -> {
                folderId = null
                onlyFavorites = false
            }
            branch != null -> trail = trail.dropLast(1)
            else -> where = if (where == Where.HIDDEN_BIN) Where.HIDDEN else Where.ALL
        }
    }
    BackHandler(chosen.isNotEmpty() || search != null || folder != null || where != Where.ALL, back)

    val place = folder?.id?.toString() ?: if (search != null) "search" else where.name + branch?.key.orEmpty()
    // Each list keeps its own place
    holder.SaveableStateProvider(place) {
        val grid = rememberLazyGridState()
        Column(Modifier.fillMaxSize().quietIf(openId != null).statusBarsPadding()) {
            when {
                chosen.isNotEmpty() -> ChosenRow(photos, chosen, inBin, pick, actions, onPicked, clear) { selected = ids.toSet() }
                search != null -> SearchRow(search, { words = it }) { words = null }
                else -> TopRow {
                    val hasBack = folder != null || branch != null || inBin || inHidden || where == Where.DAY
                    if (hasBack) {
                        IconAction(R.drawable.ic_back, stringResource(R.string.back), back, Modifier.padding(start = 6.dp))
                    }
                    Caps(
                        when {
                            folder != null -> folder.name
                            branch != null -> branch.folder.name
                            where == Where.HIDDEN_BIN -> stringResource(R.string.hidden_bin)
                            inBin -> stringResource(R.string.bin)
                            inHidden -> stringResource(R.string.hidden_folders)
                            where == Where.DAY -> stringResource(R.string.on_this_day)
                            else -> stringResource(R.string.app_name)
                        },
                        Modifier.weight(1f).padding(start = if (hasBack) 6.dp else SidePadding, end = 12.dp).semantics { heading() },
                        MaterialTheme.typography.labelLarge,
                    )
                    if (!inBin && !inHidden && where != Where.DAY) {
                        IconAction(R.drawable.ic_search, stringResource(R.string.search), { words = "" })
                    }
                    MainMenu(app, actions, folder, branch?.folder, onlyFavorites, { onlyFavorites = it }, folderGrid, bin.takeIf { inBin }, inHidden, pick != null || where == Where.DAY, { where = Where.DAY }, { askSort = true }, { where = if (inHidden) Where.HIDDEN_BIN else Where.BIN }, {
                        val show = {
                            app.lock.openHidden()
                            where = Where.HIDDEN
                        }
                        if (app.lock.asksForHidden && activity != null) askForUnlock(activity, show) else show()
                    }) {
                        if (folder == null) trail = trail.dropLast(1)
                        folderId = null
                        onlyFavorites = false
                    }
                }
            }
            if (library.access == Access.SOME && !inBin) {
                OnlySome(library)
            }
            JobRows(actions.running)
            if (folder == null && branch == null && !inBin && !inHidden && where != Where.DAY && search == null && chosen.isEmpty()) {
                Tabs(
                    listOf(
                        Where.ALL to stringResource(R.string.all),
                        Where.FOLDERS to stringResource(R.string.folders),
                        Where.FAVORITES to stringResource(R.string.favorites),
                        Where.VIDEOS to stringResource(R.string.videos),
                    ),
                    where,
                ) { where = it }
            }
            if (inBin && photos.isNotEmpty()) {
                Text(
                    stringResource(R.string.bin_note),
                    Modifier.padding(horizontal = SidePadding).padding(bottom = 12.dp),
                    MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            when {
                photos.isEmpty() -> Empty(
                    stringResource(
                        when {
                            inBin -> R.string.bin_empty
                            inHidden -> R.string.no_hidden
                            !search.isNullOrBlank() -> R.string.nothing_found
                            folder != null -> R.string.no_favorites
                            where == Where.FAVORITES -> R.string.no_favorites_yet
                            where == Where.VIDEOS -> R.string.no_videos
                            where == Where.DAY -> R.string.nothing_this_day
                            else -> R.string.no_photos
                        },
                    ),
                )
                showFolders -> {
                    val resources = LocalResources.current
                    // The menu of the open folder has them: they are for everything in it
                    val choices = { it: Folder -> if (it.id == branch?.own?.id) emptyList() else folderChoices(app, actions, resources, it, folderGrid, inHidden) {} }
                    val directly = branch?.own?.let { it.copy(name = stringResource(R.string.directly_in, it.name)) }
                    val below = branch?.children ?: tree
                    val shown = if (hasTree) listOfNotNull(directly) + below.map { it.folder } else folders
                    FolderGrid(shown, folderGrid, settings, choices.takeIf { pick == null }) { chosenFolder ->
                        val inside = below.find { it.folder === chosenFolder }
                        if (inside != null && inside.children.isNotEmpty()) trail = open.map { it.key } + inside.key else folderId = chosenFolder.id
                        onlyFavorites = false
                    }
                }
                else -> PhotoGrid(cells, grid, settings.columns, { settings.columns = it }, selected, isSelecting, { selected = it }) {
                    if (pick != null) onPicked(listOf(it.photo)) else openId = it.photo.id
                }
            }
        }
        val start = openId?.let { id -> photos.indexOfFirst { it.id == id } } ?: -1
        // When the open photo is deleted, the viewer goes on with the one that takes its place
        if (openId != null && photos.isEmpty()) {
            LaunchedEffect(Unit) { openId = null }
        } else if (openId != null) {
            key(place) {
                val first = remember { start.coerceAtLeast(0) }
                Viewer(photos, first, settings, actions, isOurs = true, { openId = it.id }) { openId = null }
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
    if (askSort) {
        SortBox(sort, { askSort = false }) {
            settings.sort = it.name
            askSort = false
        }
    }
}

@Composable
private fun SearchRow(words: String, onChange: (String) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    TopRow {
        PlainField(
            words, onChange, stringResource(R.string.search), Modifier.weight(1f).padding(start = SidePadding).focusRequester(focus),
            stringResource(R.string.search), KeyboardOptions(imeAction = ImeAction.Search),
        )
        IconAction(R.drawable.ic_close, stringResource(R.string.close_search), onClose)
    }
}

// While photos are chosen this is instead of the title
@Composable
private fun ChosenRow(
    photos: List<Photo>,
    chosen: List<Photo>,
    inBin: Boolean,
    pick: Pick?,
    actions: PhotoActions,
    onPicked: (List<Photo>) -> Unit,
    onClear: () -> Unit,
    onAll: () -> Unit,
) {
    TopRow {
        IconAction(R.drawable.ic_close, stringResource(R.string.cancel), onClear, Modifier.padding(start = 6.dp))
        Caps(pluralStringResource(R.plurals.selected, chosen.size, chosen.size), Modifier.weight(1f).padding(start = 6.dp), MaterialTheme.typography.labelLarge)
        when {
            pick != null -> IconAction(R.drawable.ic_check, stringResource(R.string.done), { onPicked(if (pick.many) chosen else chosen.take(1)) })
            inBin -> {
                IconAction(R.drawable.ic_restore, stringResource(R.string.restore), {
                    actions.restore(chosen)
                    onClear()
                })
                IconAction(R.drawable.ic_delete, stringResource(R.string.delete), { actions.askDelete(chosen) })
            }
            else -> {
                IconAction(R.drawable.ic_share, stringResource(R.string.share), { actions.share(chosen) })
                IconAction(R.drawable.ic_delete, stringResource(R.string.delete), { actions.toBin(chosen) })
            }
        }
        if (pick == null) {
            MenuAction(R.drawable.ic_more, stringResource(R.string.menu)) {
                val all = Choice(R.string.select_all, action = onAll).takeIf { chosen.size < photos.size }
                if (inBin) return@MenuAction listOfNotNull(all)
                val areFavorites = chosen.all { it.isFavorite }
                listOfNotNull(
                    all,
                    Choice(if (areFavorites) R.string.remove_favorite else R.string.add_favorite) {
                        actions.favorite(chosen, !areFavorites)
                        onClear()
                    },
                    Choice(R.string.move_to, divider = true) { actions.ask = Ask.Move(chosen, copy = false) },
                    Choice(R.string.copy_to) { actions.ask = Ask.Move(chosen, copy = true) },
                    Choice(R.string.rename) { actions.ask = if (chosen.size == 1) Ask.Rename(chosen[0]) else Ask.RenameMany(chosen) },
                    Choice(R.string.change_date) { actions.ask = Ask.Date(chosen) }.takeIf { chosen.any { it.canSetDate() } },
                    Choice(R.string.use_as_cover) {
                        actions.useAsCover(chosen[0])
                        onClear()
                    }.takeIf { chosen.size == 1 },
                    Choice(R.string.rotate) { actions.turn(chosen) }.takeIf { chosen.none { it.isVideo } },
                    Choice(R.string.tags) { actions.ask = Ask.Tag(chosen) },
                    Choice(R.string.compare) { actions.open = Open.Compare(chosen.map { it.id }) }.takeIf { chosen.size > 1 && chosen.none { it.isVideo } },
                    Choice(R.string.collage) { actions.ask = Ask.Collage(chosen) }.takeIf { chosen.size in 2..4 && chosen.none { it.isVideo } },
                    if (actions.sharesClean) {
                        Choice(R.string.share_whole, divider = true) { actions.shareWhole(chosen) }
                    } else {
                        Choice(R.string.share_clean, divider = true) { actions.shareClean(chosen) }
                    },
                    Choice(R.string.remove_details) { actions.ask = Ask.Clean(chosen) }.takeIf { chosen.any { it.canLoseLocation() } },
                    Choice(R.string.make_smaller) { actions.ask = Ask.Smaller(chosen) }.takeIf { chosen.any { it.mime == "image/jpeg" } },
                    Choice(R.string.details) { actions.ask = Ask.Details(chosen[0]) }.takeIf { chosen.size == 1 },
                )
            }
        }
    }
}

// For one folder, from its own menu and from the one of the open folder
private fun folderChoices(
    app: GalleryApp,
    actions: PhotoActions,
    resources: Resources,
    folder: Folder,
    grid: LazyGridState,
    inHidden: Boolean,
    onGone: () -> Unit,
): List<Choice> {
    val settings = app.settings
    val key = folderKey(folder.volume, folder.path)
    val canChange = canChangeFolder(folder.path, app.library.seesAll)
    return listOfNotNull(
        Choice(if (folder.isPinned) R.string.unpin else R.string.pin) {
            settings.pinned = if (folder.isPinned) settings.pinned - key else settings.pinned + key
            // The list would stay at the folder that was the first one, with the pinned one out of sight above it
            if (!folder.isPinned || grid.firstVisibleItemIndex == 0) grid.requestScrollToItem(0)
        },
        Choice(R.string.newest_as_cover) { settings.covers = withCover(settings.covers, key, null) }.takeIf { folder.hasOwnCover },
        Choice(if (inHidden) R.string.unhide_folder else R.string.hide_folder) {
            settings.hidden = if (inHidden) settings.hidden.filterNot(key::startsWith).toSet() else settings.hidden + key
            if (!inHidden) actions.messages.show(resources.getString(R.string.folder_hidden))
            onGone()
        },
        Choice(R.string.rename_folder, divider = true) { actions.ask = Ask.RenameFolder(folder) }.takeIf { canChange },
        Choice(R.string.move_folder) { actions.ask = Ask.MoveFolder(folder) }.takeIf { canChange },
    )
}

@Composable
private fun MainMenu(
    app: GalleryApp,
    actions: PhotoActions,
    folder: Folder?,
    // With folders in it, when no single one is open
    branch: Folder?,
    onlyFavorites: Boolean,
    onOnlyFavorites: (Boolean) -> Unit,
    folderGrid: LazyGridState,
    // What is in the open bin
    bin: List<Photo>?,
    inHidden: Boolean,
    // Nothing else makes sense there
    isOnlySorted: Boolean,
    onDay: () -> Unit,
    onSort: () -> Unit,
    onBin: () -> Unit,
    onHidden: () -> Unit,
    onFolderGone: () -> Unit,
) {
    val resources = LocalResources.current
    if (bin?.isEmpty() == true) {
        return
    }
    MenuAction(R.drawable.ic_more, stringResource(R.string.menu)) {
        when {
            bin != null -> listOf(
                Choice(R.string.restore_all) { actions.restore(bin) },
                Choice(R.string.empty_bin) { actions.askDelete(bin) },
            )
            isOnlySorted -> listOf(Choice(R.string.sort_by, action = onSort))
            inHidden && folder == null -> listOf(Choice(R.string.sort_by, action = onSort), Choice(R.string.hidden_bin, action = onBin))
            folder != null -> listOf(Choice(R.string.sort_by, action = onSort), Choice(R.string.only_favorites, onlyFavorites) { onOnlyFavorites(!onlyFavorites) }) +
                folderChoices(app, actions, resources, folder, folderGrid, inHidden, onFolderGone)
            branch != null -> folderChoices(app, actions, resources, branch, folderGrid, inHidden, onFolderGone)
            else -> listOf(
                Choice(R.string.sort_by, action = onSort),
                Choice(R.string.on_this_day, action = onDay),
                Choice(R.string.bin, action = onBin),
                Choice(R.string.hidden_folders, action = onHidden),
                Choice(R.string.duplicates, divider = true) { actions.open = Open.Duplicates },
                Choice(R.string.similar) { actions.tool = Page.SIMILAR },
                Choice(R.string.large_files) { actions.tool = Page.LARGE },
                Choice(R.string.tidy_up) { actions.tool = Page.TIDY },
                Choice(R.string.settings, divider = true) { actions.open = Open.Settings },
            )
        }
    }
}

@Composable
private fun SortBox(sort: Sort, onClose: () -> Unit, onSort: (Sort) -> Unit) {
    val names = listOf(Sort.NEWEST to R.string.sort_newest, Sort.OLDEST to R.string.sort_oldest, Sort.NAME to R.string.sort_name, Sort.SIZE to R.string.sort_size)
    ActionBox(stringResource(R.string.sort_by), null, onClose, listOf(Action(stringResource(R.string.cancel), onClick = onClose))) {
        Column {
            for ((value, name) in names) {
                BoxRow(stringResource(name) + if (value == sort) "  •" else "", null) { onSort(value) }
            }
        }
    }
}

private val Permissions = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
        arrayOf(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, READ_MEDIA_VISUAL_USER_SELECTED, ACCESS_MEDIA_LOCATION)
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, ACCESS_MEDIA_LOCATION)
    else -> arrayOf(READ_EXTERNAL_STORAGE, ACCESS_MEDIA_LOCATION)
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

// After the photos are there: it is optional, and can be turned on later in the settings
@Composable
private fun AskAllFiles(actions: PhotoActions, onNotNow: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(SidePadding), Alignment.Center) {
        Column(Modifier.page(), Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.all_files_title), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.all_files_text), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.size(8.dp))
            // Below each other with large text
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LineButton(stringResource(R.string.not_now), onNotNow)
                LineButton(stringResource(R.string.open_settings), actions::askAllFiles, strong = true)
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
