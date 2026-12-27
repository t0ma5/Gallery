// Boxes that ask for a folder: where photos go, and where a whole folder goes
package gallery.app.ui

import android.provider.MediaStore
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import gallery.app.GalleryApp
import gallery.app.R
import gallery.app.data.Folder
import gallery.app.data.Photo
import gallery.app.data.Place
import gallery.app.data.canHold
import gallery.app.data.folderKey
import gallery.app.data.foldersOf
import gallery.app.data.isHidden
import gallery.app.data.matches
import gallery.app.data.parentsFor

// Fewer than that are found without a search
private const val SEARCH_FROM = 7

private const val USUAL_PARENT = "Pictures/"

private enum class Step { PICK, NAME, PARENT }

// Without those in hidden folders while these are locked: their names would be seen
private fun photosToSee(app: GalleryApp): List<Photo> {
    val all = app.library.allPhotos
    return if (app.lock.asksForHidden && !app.lock.isHiddenOpen) all.filterNot { isHidden(it, app.settings.hidden) } else all
}

// Where to move or copy photos to
@Composable
fun FolderBox(app: GalleryApp, ask: Ask.Move, onClose: () -> Unit, onPick: (Place) -> Unit) {
    val library = app.library
    val settings = app.settings
    val onlyVideos = ask.photos.all { it.isVideo }
    val from = ask.photos.map { it.folderId }.distinct().singleOrNull()
    val all = remember(library.photos, library.noMedia, settings.hidden, app.lock.isHiddenOpen) { photosToSee(app) }
    val seesAll = library.seesAll
    val folders = remember(all, seesAll) {
        foldersOf(all, settings.pinned).filter { canHold(it.path, onlyVideos, seesAll) && (ask.copy || it.id != from) }
    }
    val volume = ask.photos.map { it.volume }.distinct().singleOrNull() ?: MediaStore.VOLUME_EXTERNAL_PRIMARY
    val parents = remember(all, seesAll) { parentsFor(all.filter { it.volume == volume }.map { it.path }.distinct(), onlyVideos, seesAll) }
    var step by rememberSaveable { mutableStateOf(Step.PICK) }
    var name by rememberSaveable { mutableStateOf("") }
    var words by rememberSaveable { mutableStateOf("") }
    var parent by rememberSaveable { mutableStateOf(settings.newFolderIn.takeIf { it in parents } ?: USUAL_PARENT) }
    val clean = fileName(name)
    val make = {
        if (clean.isNotEmpty()) {
            settings.newFolderIn = parent
            onPick(Place(volume, "$parent$clean/"))
        }
    }
    ActionBox(
        stringResource(if (step == Step.PARENT) R.string.inside_which else if (ask.copy) R.string.copy_to else R.string.move_to),
        null,
        onClose,
        listOfNotNull(
            Action(stringResource(R.string.cancel), onClick = onClose),
            Action(stringResource(if (ask.copy) R.string.copy else R.string.move), strong = true, onClick = make).takeIf { step == Step.NAME && clean.isNotEmpty() },
        ),
        scroll = false,
    ) {
        when (step) {
            Step.NAME -> Column {
                NameField(name, { name = it }, stringResource(R.string.folder_name), make)
                BoxRow(parentName(parent), stringResource(R.string.inside), isSentence = true) { step = Step.PARENT }
            }
            Step.PARENT -> ParentList(parents) {
                parent = it
                step = Step.NAME
            }
            Step.PICK -> Column {
                if (folders.size >= SEARCH_FROM) {
                    SearchField(words) { words = it }
                }
                FolderChoice(folders, settings.lastPlaces, words, { step = Step.NAME }) { onPick(Place(it.volume, it.path)) }
            }
        }
    }
}

// last: keys of the folders photos went to before, one in each line
@Composable
private fun FolderChoice(folders: List<Folder>, last: String, words: String, onNew: () -> Unit, onPick: (Folder) -> Unit) {
    val found = remember(folders, words) { folders.filter { matches("${it.name} ${it.path}".lowercase(), words) } }
    val recent = remember(found, last) {
        val byKey = found.associateBy { folderKey(it.volume, it.path) }
        last.lines().distinct().mapNotNull(byKey::get)
    }
    val others = remember(found, recent) { found - recent.toSet() }
    // Two with the same name can only be told apart by where they are
    val doubled = remember(folders) { folders.groupingBy { it.name }.eachCount().filterValues { it > 1 }.keys }

    @Composable
    fun Line(folder: Folder) {
        val count = pluralStringResource(R.plurals.items, folder.count, folder.count)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        BoxRow(folder.name, if (folder.name in doubled) "${folder.path.trimEnd('/')} · $count" else count) { onPick(folder) }
    }
    LazyColumn(Modifier.heightIn(max = 340.dp)) {
        if (words.isBlank()) {
            item { BoxRow(stringResource(R.string.new_folder), null, onClick = onNew) }
        }
        if (recent.isNotEmpty()) {
            item { ListTitle(R.string.last_used) }
            items(recent, Folder::id) { Line(it) }
            item { ListTitle(R.string.other_folders) }
        }
        items(others, Folder::id) { Line(it) }
        if (found.isEmpty()) {
            item { ListTitle(R.string.nothing_found) }
        }
    }
}

@Composable
private fun ListTitle(text: Int) =
    Caps(stringResource(text), Modifier.padding(top = 14.dp, bottom = 8.dp), MaterialTheme.typography.labelSmall, MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun SearchField(words: String, onChange: (String) -> Unit) {
    val label = stringResource(R.string.search)
    PlainField(words, onChange, label, Modifier.fillMaxWidth().padding(vertical = 12.dp), label, KeyboardOptions(imeAction = ImeAction.Search))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun parentName(path: String) = if (path.isEmpty()) stringResource(R.string.storage_top) else path.trimEnd('/')

@Composable
private fun ParentList(parents: List<String>, onPick: (String) -> Unit) {
    var words by rememberSaveable { mutableStateOf("") }
    Column {
        if (parents.size >= SEARCH_FROM) {
            SearchField(words) { words = it }
        }
        LazyColumn(Modifier.heightIn(max = 340.dp)) {
            items(parents.filter { matches(it.lowercase(), words) }) { BoxRow(parentName(it), null) { onPick(it) } }
        }
    }
}

// Where to put a whole folder. It stays in its volume: from one to another Android can only copy.
@Composable
fun MoveFolderBox(app: GalleryApp, folder: Folder, onClose: () -> Unit, onPick: (String) -> Unit) {
    val all = remember(app.library.photos, app.library.noMedia, app.settings.hidden, app.lock.isHiddenOpen) { photosToSee(app) }
    val parents = remember(all, app.library.seesAll) {
        val inside = all.filter { it.volume == folder.volume }
        val onlyVideos = inside.filter { it.path.startsWith(folder.path) }.all { it.isVideo }
        val now = folder.path.trimEnd('/').substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
        // Not into itself, and not where it is
        parentsFor(inside.map { it.path }.distinct(), onlyVideos, app.library.seesAll).filter { !it.startsWith(folder.path) && it != now }
    }
    ActionBox(stringResource(R.string.inside_which), folder.name, onClose, listOf(Action(stringResource(R.string.cancel), onClick = onClose)), scroll = false) {
        ParentList(parents, onPick)
    }
}

@Composable
fun RenameFolderBox(folder: Folder, onClose: () -> Unit, onRename: (String) -> Unit) {
    val old = folder.path.trimEnd('/').substringAfterLast('/')
    var name by rememberSaveable { mutableStateOf(old) }
    val done = {
        val clean = fileName(name)
        if (clean.isEmpty() || clean == old) onClose() else onRename(clean)
    }
    Question(stringResource(R.string.rename_folder), null, stringResource(R.string.rename), onClose, done) {
        NameField(name, { name = it }, stringResource(R.string.folder_name), done)
    }
}
