// What can be done with one or several photos, from the grid and from the viewer
package gallery.app.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import gallery.app.GalleryApp
import gallery.app.R
import gallery.app.data.Folder
import gallery.app.data.Photo
import gallery.app.data.Place
import gallery.app.data.canHold
import gallery.app.data.canTurn
import gallery.app.data.foldersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// Short messages at the bottom; a new one replaces the one before
class Messages(private val scope: CoroutineScope, private val host: SnackbarHostState, private val undoLabel: String) {
    private var job: Job? = null

    fun show(text: String, undo: (() -> Unit)? = null) {
        job?.cancel()
        job = scope.launch {
            val duration = if (undo == null) SnackbarDuration.Short else SnackbarDuration.Long
            if (host.showSnackbar(text, undoLabel.takeIf { undo != null }, duration = duration) == SnackbarResult.ActionPerformed) {
                undo?.invoke()
            }
        }
    }
}

// A window that asks for something more
sealed interface Ask {
    class Move(val photos: List<Photo>, val copy: Boolean) : Ask
    class Rename(val photo: Photo) : Ask
    class DeleteForever(val photos: List<Photo>) : Ask
    class Details(val photo: Photo) : Ask
}

class PhotoActions(private val app: GalleryApp, private val context: Context, val messages: Messages) {
    var ask by mutableStateOf<Ask?>(null)

    // Open in the editor
    var editing by mutableStateOf<Photo?>(null)
    private val changes get() = app.changes

    private fun text(id: Int) = context.getString(id)
    private fun count(id: Int, count: Int) = context.resources.getQuantityString(id, count, count)

    // Goes on when the screen is left or rotated
    private fun work(block: suspend () -> Unit) {
        app.scope.launch { block() }
    }

    fun toBin(photos: List<Photo>) = work {
        val done = changes.toBin(photos)
        if (done.isNotEmpty()) {
            messages.show(count(R.plurals.moved_to_bin, done.size)) { restore(done) }
        }
    }

    fun restore(photos: List<Photo>) = work {
        val done = changes.restore(photos)
        if (done.isNotEmpty()) {
            messages.show(count(R.plurals.restored, done.size))
        }
    }

    // Android asks by itself and says that it can't be undone
    fun deleteForever(photos: List<Photo>) = work {
        val done = changes.delete(photos)
        if (done.isNotEmpty()) {
            messages.show(count(R.plurals.deleted, done.size))
        }
    }

    fun favorite(photos: List<Photo>, on: Boolean) = work { changes.favorite(photos, on) }

    fun turn(photos: List<Photo>, degrees: Int = 90) = work {
        val (can, not) = photos.partition { it.canTurn() }
        val done = if (can.isEmpty()) 0 else changes.turn(can, degrees) ?: return@work
        if (done < photos.size) {
            messages.show(text(if (not.isNotEmpty()) R.string.cant_turn else R.string.not_changed))
        }
    }

    fun put(photos: List<Photo>, place: Place, copy: Boolean) = work {
        val done = (if (copy) changes.copy(photos, place) else changes.move(photos, place)) ?: return@work
        val name = place.path.trimEnd('/').substringAfterLast('/')
        val sum = context.resources.getQuantityString(if (copy) R.plurals.copied else R.plurals.moved, done, done, name)
        messages.show(if (done == photos.size) sum else "$sum ${text(R.string.not_all)}")
    }

    fun rename(photo: Photo, name: String) = work {
        if (changes.rename(photo, name) == 0) {
            messages.show(text(R.string.not_renamed))
        }
    }

    fun share(photos: List<Photo>) {
        val uris = ArrayList(photos.map { it.uri })
        val type = photos.map { it.mime }.distinct().singleOrNull() ?: photos.map { it.mime.substringBefore('/') }.distinct().singleOrNull()?.let { "$it/*" } ?: "*/*"
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
        intent.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = clipOf(uris)
        start(Intent.createChooser(intent, null))
    }

    fun openWith(photo: Photo) =
        start(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(photo.uri, photo.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))

    // Wallpaper, picture of a contact, whatever the other apps offer
    fun useAs(photo: Photo) =
        start(
            Intent.createChooser(
                Intent(Intent.ACTION_ATTACH_DATA).setDataAndType(photo.uri, photo.mime).putExtra("mimeType", photo.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                text(R.string.use_as),
            ),
        )

    fun showOnMap(latitude: Double, longitude: Double) = start(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$latitude,$longitude?q=$latitude,$longitude")))

    fun start(intent: Intent) {
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            messages.show(text(R.string.no_app))
        }
    }
}

fun clipOf(uris: List<Uri>): ClipData = ClipData.newRawUri(null, uris[0]).apply {
    uris.drop(1).forEach { addItem(ClipData.Item(it)) }
}

@Composable
fun rememberPhotoActions(app: GalleryApp, messages: Messages): PhotoActions {
    val context = LocalContext.current
    // Android's own question before photos are changed
    val launcher = rememberLauncherForActivityResult(StartIntentSenderForResult()) { app.changes.answer(it.resultCode == android.app.Activity.RESULT_OK) }
    DisposableEffect(launcher) {
        val launch = { sender: android.content.IntentSender -> launcher.launch(IntentSenderRequest.Builder(sender).build()) }
        app.changes.launch = launch
        onDispose {
            if (app.changes.launch === launch) app.changes.launch = null
        }
    }
    return remember(context, messages) { PhotoActions(app, context, messages) }
}

@Composable
fun AskBoxes(app: GalleryApp, actions: PhotoActions) {
    val close = { actions.ask = null }
    when (val ask = actions.ask) {
        null -> Unit
        is Ask.Move -> FolderBox(app.library.photos.orEmpty(), ask, close) {
            actions.put(ask.photos, it, ask.copy)
            close()
        }
        is Ask.Rename -> RenameBox(ask.photo, close) {
            actions.rename(ask.photo, it)
            close()
        }
        is Ask.DeleteForever -> Question(
            stringResource(R.string.delete_forever),
            pluralStringResource(R.plurals.delete_many, ask.photos.size, ask.photos.size),
            stringResource(R.string.delete),
            close,
            {
                actions.deleteForever(ask.photos)
                close()
            },
        )
        is Ask.Details -> DetailsBox(ask.photo, actions, close)
    }
}

// Where to move or copy to
@Composable
private fun FolderBox(all: List<Photo>, ask: Ask.Move, onClose: () -> Unit, onPick: (Place) -> Unit) {
    val hasVideo = ask.photos.any { it.isVideo }
    val hasPhoto = ask.photos.any { !it.isVideo }
    val from = ask.photos.map { it.folderId }.distinct().singleOrNull()
    val folders = remember(all) {
        foldersOf(all).filter { canHold(it.path, isVideo = hasVideo && !hasPhoto) && (ask.copy || it.id != from) }
    }
    var newName by rememberSaveable { mutableStateOf<String?>(null) }
    val name = newName
    val volume = ask.photos.map { it.volume }.distinct().singleOrNull() ?: android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY
    val make = { onPick(Place(volume, "Pictures/${fileName(name.orEmpty())}/")) }
    ActionBox(
        stringResource(if (ask.copy) R.string.copy_to else R.string.move_to),
        null,
        onClose,
        listOfNotNull(
            Action(stringResource(R.string.cancel), onClick = onClose),
            Action(stringResource(if (ask.copy) R.string.copy else R.string.move), strong = true, onClick = make).takeIf { !name.isNullOrBlank() && fileName(name).isNotEmpty() },
        ),
        scroll = false,
    ) {
        if (name != null) {
            NameField(name, { newName = it }, stringResource(R.string.folder_name)) { if (fileName(name).isNotEmpty()) make() }
        } else {
            LazyColumn(Modifier.heightIn(max = 380.dp)) {
                item { BoxRow(stringResource(R.string.new_folder), null) { newName = "" } }
                items(folders, Folder::id) { folder ->
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    BoxRow(folder.name, pluralStringResource(R.plurals.items, folder.count, folder.count)) { onPick(Place(folder.volume, folder.path)) }
                }
            }
        }
    }
}

// Characters that a file or folder can't have
fun fileName(text: String) = text.trim().trimStart('.').filter { it !in "/\\:*?\"<>|" && it >= ' ' }.take(120).trim()

@Composable
fun BoxRow(text: String, quiet: String?, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp).padding(vertical = 12.dp), Arrangement.spacedBy(2.dp)) {
        Text(text, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
        if (quiet != null) {
            Caps(quiet, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun NameField(value: String, onChange: (String) -> Unit, label: String, onDone: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Box(Modifier.fillMaxWidth()) {
        PlainField(
            value, onChange, label, Modifier.fillMaxWidth().padding(vertical = 12.dp).focusRequester(focus), label,
            KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), KeyboardActions { onDone() },
        )
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun RenameBox(photo: Photo, onClose: () -> Unit, onRename: (String) -> Unit) {
    // The ending stays, or other apps would no longer know what it is
    val ending = photo.name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
    var name by rememberSaveable { mutableStateOf(photo.name.removeSuffix(ending)) }
    val done = {
        val clean = fileName(name)
        if (clean.isEmpty() || clean + ending == photo.name) onClose() else onRename(clean + ending)
    }
    Question(stringResource(R.string.rename), null, stringResource(R.string.rename), onClose, done) {
        NameField(name, { name = it }, stringResource(R.string.name), done)
    }
}
