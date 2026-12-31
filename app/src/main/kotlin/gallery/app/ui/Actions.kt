// What can be done with one or several photos, from the grid and from the viewer
package gallery.app.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityManager.FLAG_CONTENT_CONTROLS
import android.view.accessibility.AccessibilityManager.FLAG_CONTENT_TEXT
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.withStarted
import androidx.print.PrintHelper
import gallery.app.GalleryApp
import gallery.app.R
import gallery.app.data.Clip
import gallery.app.data.Done
import gallery.app.data.Edit
import gallery.app.data.FileJob
import gallery.app.data.Folder
import gallery.app.data.FolderResult
import gallery.app.data.JpegOptim
import gallery.app.data.OldDate
import gallery.app.data.Painter
import gallery.app.data.Photo
import gallery.app.data.Place
import gallery.app.data.SaveResult
import gallery.app.data.canCleanVideo
import gallery.app.data.canLoseEverything
import gallery.app.data.canLoseLocation
import gallery.app.data.canSetDate
import gallery.app.data.canTurn
import gallery.app.data.cleanCopy
import gallery.app.data.coversWithFolderMoved
import gallery.app.data.editedCopy
import gallery.app.data.folderKey
import gallery.app.data.load
import gallery.app.data.numberedNames
import gallery.app.data.outputMime
import gallery.app.data.readBackup
import gallery.app.data.readSource
import gallery.app.data.removeLocation
import gallery.app.data.removeOldCopies
import gallery.app.data.replaceContent
import gallery.app.data.sizeName
import gallery.app.data.strippedJpeg
import gallery.app.data.withCover
import gallery.app.data.withFolderMoved
import gallery.app.data.writeBackup
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.Collections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

// How many folders are remembered that photos went to
private const val MOST_LAST = 3

// Long enough to read and tap, short enough not to be in the way
private const val UNDO_TIME = 5_000

private const val MOST_BACKUP = 10_000_000

// Short messages at the bottom; a new one replaces the one before
class Messages(private val scope: CoroutineScope, private val host: SnackbarHostState, private val undoLabel: String, private val accessibility: AccessibilityManager) {
    private var job: Job? = null

    fun show(text: String, undo: (() -> Unit)? = null) {
        job?.cancel()
        job = scope.launch {
            if (undo == null) {
                host.showSnackbar(text)
                return@launch
            }
            // Android gives more time to those who asked for it in its settings
            val time = accessibility.getRecommendedTimeoutMillis(UNDO_TIME, FLAG_CONTENT_TEXT or FLAG_CONTENT_CONTROLS)
            val result = withTimeoutOrNull(time.toLong()) { host.showSnackbar(text, undoLabel, duration = SnackbarDuration.Indefinite) }
            if (result == SnackbarResult.ActionPerformed) {
                undo()
            }
        }
    }
}

// A window that asks for something more
sealed interface Ask {
    class Move(val photos: List<Photo>, val copy: Boolean) : Ask
    class Rename(val photo: Photo) : Ask
    class RenameMany(val photos: List<Photo>) : Ask
    class DeleteForever(val photos: List<Photo>) : Ask
    class Details(val photo: Photo) : Ask
    class Clean(val photos: List<Photo>) : Ask
    class Smaller(val photos: List<Photo>) : Ask
    class Collage(val photos: List<Photo>) : Ask
    class Tag(val photos: List<Photo>) : Ask
    class Date(val photos: List<Photo>) : Ask
    class RenameFolder(val folder: Folder) : Ask
    class MoveFolder(val folder: Folder) : Ask
}

// A screen on top of the others
sealed interface Open {
    class Edit(val photo: Photo) : Open
    class Trim(val video: Photo) : Open
    class Panorama(val photo: Photo) : Open
    class Compare(val ids: List<Long>) : Open
    data object Duplicates : Open
    data object Settings : Open
}

// Pages with photos of their own, under what is open
enum class Page { SIMILAR, LARGE, TIDY }

class PhotoActions(private val app: GalleryApp, private val context: Context, val messages: Messages) {
    var ask by mutableStateOf<Ask?>(null)

    var open by mutableStateOf<Open?>(null)

    var tool by mutableStateOf<Page?>(null)
    val videoPlaces get() = app.videoPlaces
    val sharesClean get() = app.settings.cleanShare
    private val changes get() = app.changes
    val running get() = changes.running

    private fun text(id: Int) = context.getString(id)
    private fun count(id: Int, count: Int) = context.resources.getQuantityString(id, count, count)

    // Goes on when the screen is left or rotated
    private fun work(block: suspend () -> Unit) {
        app.scope.launch { block() }
    }

    // then: gets whether all of them are in the bin
    fun toBin(photos: List<Photo>, then: (Boolean) -> Unit = {}) = work {
        val done = changes.toBin(photos)
        tell(done, R.plurals.moved_to_bin, R.string.not_deleted) { restore(done.photos) }
        then(done.photos.size == photos.size)
    }

    fun restore(photos: List<Photo>) = work {
        tell(changes.restore(photos), R.plurals.restored, R.string.not_restored)
    }

    // Nothing at all when the user said no to Android: they know it
    private fun tell(done: Done, sum: Int, failed: Int, undo: (() -> Unit)? = null) {
        val message = listOfNotNull(
            count(sum, done.photos.size).takeIf { done.photos.isNotEmpty() },
            text(failed).takeIf { done.hasFailed },
        ).joinToString(". ")
        if (message.isNotEmpty()) messages.show(message, undo.takeIf { done.photos.isNotEmpty() })
    }

    // Android asks by itself, unless it was told not to or the app has access to all files
    fun askDelete(photos: List<Photo>) {
        val isQuiet = app.library.seesAll || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && MediaStore.canManageMedia(context)
        if (isQuiet) ask = Ask.DeleteForever(photos) else deleteForever(photos)
    }

    fun deleteForever(photos: List<Photo>) = work {
        tell(changes.delete(photos), R.plurals.deleted, R.string.not_deleted)
    }

    // Photos that broke when the app was closed. Android would ask without saying why, so the app tells it first.
    fun repair() = work {
        changes.findBroken()
        if (changes.seesAll && changes.broken.isNotEmpty()) putBack()
    }

    fun putBack() = work {
        val count = changes.broken.size
        val areBack = changes.putBack() ?: return@work
        messages.show(if (areBack) count(R.plurals.put_back_done, count) else text(R.string.not_put_back))
    }

    fun favorite(photos: List<Photo>, on: Boolean) = work { if (changes.favorite(photos, on).hasFailed) messages.show(text(R.string.not_changed)) }

    fun turn(photos: List<Photo>, degrees: Int = 90) = work {
        val (can, not) = photos.partition { it.canTurn() }
        val done = if (can.isEmpty()) 0 else changes.turn(can, degrees) ?: return@work
        if (done < photos.size) {
            messages.show(text(if (not.isNotEmpty()) R.string.cant_turn else R.string.not_changed))
        }
    }

    fun put(photos: List<Photo>, place: Place, copy: Boolean) = work {
        val done = (if (copy) changes.copy(photos, place) else changes.move(photos, place)) ?: return@work
        if (done > 0) {
            val key = folderKey(place.volume, place.path)
            app.settings.lastPlaces = (listOf(key) + app.settings.lastPlaces.lines().filter { it.isNotEmpty() && it != key }).take(MOST_LAST).joinToString("\n")
        }
        val name = place.path.trimEnd('/').substringAfterLast('/')
        val sum = context.resources.getQuantityString(if (copy) R.plurals.copied else R.plurals.moved, done, done, name)
        messages.show(if (done == photos.size) sum else "$sum ${text(R.string.not_all)}")
    }

    fun renameFolder(folder: Folder, name: String) =
        changeFolder(folder, folder.path.trimEnd('/').substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }, name, context.getString(R.string.folder_renamed, name))

    fun moveFolder(folder: Folder, parent: String) {
        val into = if (parent.isEmpty()) text(R.string.storage_top) else parent.trimEnd('/')
        changeFolder(folder, parent, folder.path.trimEnd('/').substringAfterLast('/'), context.getString(R.string.folder_moved, folder.name, into))
    }

    private fun changeFolder(folder: Folder, parent: String, name: String, done: String) = work {
        val settings = app.settings
        val old = folderKey(folder.volume, folder.path)
        val new = folderKey(folder.volume, "$parent$name/")
        // First of all, or a hidden folder would be seen for a moment under its new name
        val added = withFolderMoved(settings.hidden, old, new) - settings.hidden
        settings.hidden += added
        val result = changes.moveFolder(folder, parent, name)
        when (result) {
            FolderResult.DONE -> {
                settings.pinned = withFolderMoved(settings.pinned, old, new)
                settings.covers = coversWithFolderMoved(settings.covers, old, new)
                settings.lastPlaces = settings.lastPlaces.lines().map { if (it.startsWith(old)) new + it.removePrefix(old) else it }.distinct().joinToString("\n")
            }
            // Some are here and some are there: both stay hidden
            FolderResult.PARTLY -> Unit
            else -> settings.hidden -= added
        }
        when (result) {
            FolderResult.DONE -> messages.show(done)
            FolderResult.PARTLY -> messages.show(text(R.string.folder_partly))
            FolderResult.EXISTS -> messages.show(text(R.string.folder_exists))
            FolderResult.FAILED -> messages.show(text(R.string.folder_not_changed))
            FolderResult.REFUSED -> Unit
        }
        if (result == FolderResult.DONE && added.isNotEmpty()) {
            fun isInOld(photo: Photo) = folderKey(photo.volume, photo.path).startsWith(old)
            // Until Android's list was read again the photos are still known under the old name, and must not be seen
            val isRead = withTimeoutOrNull(60_000) { snapshotFlow { app.library.allPhotos.none(::isInOld) }.first { it } }
            // What is in the bin may come back to the old folder
            if (isRead != null && app.library.bin.none(::isInOld)) {
                settings.hidden = withFolderMoved(settings.hidden, old, new)
            }
        }
    }

    // By the number of the photo. Those that have their name already are left alone.
    fun renameMany(photos: List<Photo>, names: Map<Long, String>): Unit = work {
        val toDo = photos.filter { names[it.id].let { name -> name != null && name != it.name } }
        if (toDo.isEmpty()) return@work
        val renamed = Collections.synchronizedSet(HashSet<Long>())
        val job = FileJob(R.plurals.renaming)
        changes.edit(toDo, job) { photo -> changes.renameOne(photo, names.getValue(photo.id)).also { if (it) renamed += photo.id } } ?: return@work
        val done = toDo.filter { it.id in renamed }
        val undo = {
            val now = app.library.allPhotos.associateBy { it.id }
            // Android may have given another name, and the list may not be read again yet
            renameMany(done.map { old -> now[old.id]?.takeIf { it.name != old.name } ?: old.copy(name = names.getValue(old.id)) }, done.associate { it.id to it.name })
            Unit
        }
        messages.show(
            when {
                job.wasStopped -> context.getString(R.string.stopped, done.size, job.total)
                done.size == toDo.size -> count(R.plurals.renamed, done.size)
                else -> text(R.string.not_all_renamed)
            },
            undo.takeIf { done.isNotEmpty() },
        )
    }

    fun rename(photo: Photo, name: String) = work {
        if (changes.rename(photo, name) == 0) {
            messages.show(text(R.string.not_renamed))
        }
    }

    fun share(photos: List<Photo>) {
        if (sharesClean) shareClean(photos) else shareWhole(photos)
    }

    fun shareWhole(photos: List<Photo>) = send(photos.map { it.uri }, photos.map { it.mime })

    private fun send(list: List<Uri>, types: List<String>) {
        val uris = ArrayList(list)
        val type = types.distinct().singleOrNull() ?: types.map { it.substringBefore('/') }.distinct().singleOrNull()?.let { "$it/*" } ?: "*/*"
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
        intent.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = clipOf(uris)
        start(Intent.createChooser(intent, null))
    }

    // As it is in the editor now. Nothing is saved, old copies are removed at a later start or share.
    // screen: Android lets no app open a window from the background, so that waits until the user is back
    suspend fun shareEdit(photo: Photo, edit: Edit, painter: Painter, screen: Lifecycle) {
        val (result, file) = editedCopy(app, changes, photo, edit, painter, sharesClean)
        if (file != null) {
            screen.withStarted { }
            send(listOf(FileProvider.getUriForFile(context, "${context.packageName}.files", file)), listOf(outputMime(photo.mime)))
        } else {
            messages.show(text(if (result == SaveResult.TOO_BIG) R.string.too_big else R.string.not_shared))
        }
    }

    private var isSharing = false

    // Without place, camera and date. What can't be cleaned is left out rather than shared as it is.
    fun shareClean(photos: List<Photo>) = work {
        if (isSharing || photos.size > 5 || photos.any { it.canCleanVideo() }) {
            messages.show(text(R.string.preparing))
        }
        // Tapped again while a long video is still being copied
        if (isSharing) return@work
        isSharing = true
        try {
            shareCopies(photos)
        } finally {
            isSharing = false
        }
    }

    private suspend fun shareCopies(photos: List<Photo>) {
        val clean = withContext(Dispatchers.IO) {
            removeOldCopies(context)
            val folder = File(context.cacheDir, "share/${System.currentTimeMillis()}")
            photos.mapIndexedNotNull { i, photo -> cleanCopy(app, photo, File(folder, "$i"))?.let { it to photo } }
        }
        if (clean.size < photos.size) {
            messages.show(text(if (clean.isEmpty()) R.string.cant_clean else R.string.some_not_clean))
        }
        if (clean.isNotEmpty()) {
            send(
                clean.map { (file, _) -> FileProvider.getUriForFile(context, "${context.packageName}.files", file) },
                clean.map { (file, photo) -> if (photo.isVideo) photo.mime else if (file.extension == "png") "image/png" else "image/jpeg" },
            )
        }
    }

    fun clean(photos: List<Photo>, everything: Boolean) = work {
        val can = photos.filter { if (everything) it.canLoseEverything() else it.canLoseLocation() }
        // One of its own: another one may be at work too
        val folder = File(app.cacheDir, "clean/${System.nanoTime()}")
        val job = FileJob(R.plurals.cleaning)
        val done = if (can.isEmpty()) 0 else app.changes.edit(can, job) { photo ->
            if (photo.isVideo) {
                app.changes.cleanVideo(photo.uri, everything)
            } else if (everything) {
                folder.mkdirs()
                val clean = app.changes.openOriginal(photo.uri).use { strippedJpeg(it.readBytes(), File(folder, "clean.jpg")) }
                clean != null && replaceContent(app, app.changes, photo.uri, clean)
            } else {
                app.changes.changeExif(photo.uri, alsoClip = true, ::removeLocation)
            }
        } ?: return@work
        withContext(Dispatchers.IO) { folder.deleteRecursively() }
        messages.show(
            when {
                job.wasStopped -> context.getString(R.string.stopped, done, job.total)
                done == photos.size -> count(R.plurals.cleaned, done)
                else -> text(R.string.not_all_cleaned)
            },
        )
    }

    fun makeSmaller(photos: List<Photo>, quality: Int) = work {
        val jpegs = photos.filter { it.mime == "image/jpeg" }
        var saved = 0L
        var smaller = 0
        val job = FileJob(R.plurals.shrinking)
        val done = if (jpegs.isEmpty()) 0 else app.changes.edit(jpegs, job) { photo ->
            val bytes = JpegOptim.optimize(app, app.changes, photo, quality)
            saved += bytes ?: 0
            if (bytes != null && bytes > 0) smaller++
            bytes != null
        } ?: return@work
        messages.show(
            when {
                job.wasStopped -> context.getString(R.string.stopped_smaller, smaller, job.total, sizeName(saved))
                done == 0 -> text(R.string.not_changed)
                else -> context.getString(R.string.saved_bytes, sizeName(saved))
            },
        )
    }

    // dates: by the number of the photo. Those without a date in it are left as they are.
    fun setDates(photos: List<Photo>, dates: Map<Long, Long>) = work {
        val can = photos.filter { it.id in dates && it.canSetDate() }
        val job = FileJob(R.plurals.dating)
        val change = withContext(Dispatchers.IO) { app.oldDates.begin() }
        val done = if (can.isEmpty()) 0 else changes.edit(can, job) { changes.setDate(it, dates.getValue(it.id), change) } ?: return@work
        val undo = { undoDates(can, change); Unit }
        messages.show(
            when {
                job.wasStopped -> context.getString(R.string.stopped, done, job.total)
                done == dates.size && photos.all { it.canSetDate() } -> count(R.plurals.dated, done)
                else -> text(R.string.not_all_dated)
            },
            undo.takeIf { done > 0 },
        )
    }

    // change: only what was done then, otherwise the last time for each photo
    fun undoDates(photos: List<Photo>, change: File? = null) = work {
        val old = withContext(Dispatchers.IO) { app.oldDates.find(photos.mapTo(HashSet()) { it.id }, change) }
        val can = photos.filter { it.id in old }
        val used = Collections.synchronizedList(ArrayList<OldDate>())
        val job = FileJob(R.plurals.dating)
        val done = if (can.isEmpty()) 0 else changes.edit(can, job) { photo ->
            old.getValue(photo.id).find { changes.restoreDate(photo, it) }?.also { used += it } != null
        } ?: return@work
        withContext(Dispatchers.IO) {
            try {
                app.oldDates.forget(used)
            } catch (e: IOException) {
                // They are only in the way when the same date is given twice
                Log.w("Gallery", "Old dates are still there", e)
            }
        }
        messages.show(
            when {
                job.wasStopped -> context.getString(R.string.stopped, done, job.total)
                done == 0 || done < can.size && change == null -> text(R.string.not_all_undated)
                else -> count(R.plurals.undated, done)
            },
        )
    }

    fun print(photo: Photo) = work {
        val image = withContext(Dispatchers.IO) {
            try {
                readSource(app, photo.uri, photo.mime, 12_000_000).bitmap
            } catch (e: IOException) {
                Log.w("Gallery", "Can't print this", e)
                null
            } catch (e: RuntimeException) {
                Log.w("Gallery", "Can't print this", e)
                null
            }
        }
        if (image == null) {
            messages.show(text(R.string.cant_open))
        } else {
            PrintHelper(context).apply { scaleMode = PrintHelper.SCALE_MODE_FIT }.printBitmap(photo.name, image)
        }
    }

    fun saveFrame(video: Photo, at: Long) = work { messages.show(text(if (gallery.app.data.saveFrame(app, app.changes, video, at)) R.string.frame_saved else R.string.not_saved)) }

    fun saveClip(photo: Photo, clip: Clip) = work { messages.show(text(if (gallery.app.data.saveClip(app, app.changes, photo, clip)) R.string.saved else R.string.not_saved)) }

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

    fun useAsCover(photo: Photo) {
        app.settings.covers = withCover(app.settings.covers, folderKey(photo.volume, photo.path), photo.id)
        messages.show(context.getString(R.string.cover_set, photo.folder))
    }

    fun saveBackup(uri: Uri) = work {
        val content = writeBackup(app.settings, app.tags, app.library.allPhotos)
        val isDone = withContext(Dispatchers.IO) {
            try {
                (context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Can't write $uri")).use { it.write(content.toByteArray()) }
                true
            } catch (e: IOException) {
                Log.w("Gallery", "No backup", e)
                false
            } catch (e: RuntimeException) {
                Log.w("Gallery", "No backup", e)
                false
            }
        }
        messages.show(text(if (isDone) R.string.saved else R.string.not_saved))
    }

    fun loadBackup(uri: Uri) = work {
        val backup = withContext(Dispatchers.IO) {
            try {
                val bytes = (context.contentResolver.openInputStream(uri) ?: throw IOException("Can't read $uri")).use { input ->
                    val all = ByteArrayOutputStream()
                    val part = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(part)
                        if (count < 0) break
                        all.write(part, 0, count)
                        // Someone chose a video
                        if (all.size() > MOST_BACKUP) throw IOException("Too long for a backup")
                    }
                    all.toByteArray()
                }
                readBackup(String(bytes))
            } catch (e: IOException) {
                Log.w("Gallery", "Not loaded", e)
                null
            } catch (e: RuntimeException) {
                Log.w("Gallery", "Not loaded", e)
                null
            } catch (e: StackOverflowError) {
                // Thousands of brackets in each other
                Log.w("Gallery", "Not loaded", e)
                null
            } catch (e: OutOfMemoryError) {
                Log.w("Gallery", "Not loaded", e)
                null
            }
        }
        if (backup == null) {
            messages.show(text(R.string.no_backup))
            return@work
        }
        backup.load(app.settings, app.tags, app.library.allPhotos, app.library.seesAll)
        app.library.refresh()
        messages.show(count(R.plurals.backup_loaded, backup.tags.size))
    }

    // Android has a page of its own for this, a box to say yes doesn't exist
    fun askAllFiles() = start(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", context.packageName, null)))

    // For questions of Android that a phone may not have
    fun choose(ask: () -> Unit) {
        try {
            ask()
        } catch (_: ActivityNotFoundException) {
            messages.show(text(R.string.no_app))
        }
    }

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
    val launch = remember(launcher) { { sender: IntentSender -> launcher.launch(IntentSenderRequest.Builder(sender).build()) } }
    // Each time the activity comes to the front: a photo that another app opened has an activity of its own, which asks too
    LifecycleResumeEffect(launch) {
        app.changes.launch = launch
        onPauseOrDispose { }
    }
    DisposableEffect(launch) {
        onDispose {
            if (app.changes.launch === launch) app.changes.launch = null
        }
    }
    // Kept while the app is locked, and when Android ends it, as it does after access was taken back in its settings
    var page by rememberSaveable { mutableStateOf<String?>(null) }
    var hadTool by rememberSaveable { mutableStateOf<Page?>(null) }
    val actions = remember(context, messages) {
        PhotoActions(app, context, messages).apply {
            open = when (page) {
                "settings" -> Open.Settings
                "duplicates" -> Open.Duplicates
                else -> null
            }
            tool = hadTool
        }
    }
    val hasTool = actions.tool
    val now = when (actions.open) {
        Open.Settings -> "settings"
        Open.Duplicates -> "duplicates"
        else -> null
    }
    SideEffect {
        page = now
        hadTool = hasTool
    }
    return actions
}

@Composable
fun AskBoxes(app: GalleryApp, actions: PhotoActions) {
    val close = { actions.ask = null }
    when (val ask = actions.ask) {
        null -> Unit
        is Ask.Move -> FolderBox(app, ask, close) {
            actions.put(ask.photos, it, ask.copy)
            close()
        }
        is Ask.Rename -> RenameBox(ask.photo, close) {
            actions.rename(ask.photo, it)
            close()
        }
        is Ask.RenameMany -> RenameManyBox(ask.photos, remember(ask) { app.library.allPhotos }, close) {
            actions.renameMany(ask.photos, it)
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
            danger = true,
        )
        is Ask.RenameFolder -> RenameFolderBox(ask.folder, close) {
            actions.renameFolder(ask.folder, it)
            close()
        }
        is Ask.MoveFolder -> MoveFolderBox(app, ask.folder, close) {
            actions.moveFolder(ask.folder, it)
            close()
        }
        is Ask.Details -> DetailsBox(ask.photo, app.tags.of(ask.photo), actions, close)
        is Ask.Clean -> ChoiceBox(R.string.remove_details, R.string.clean_text, listOf(R.string.only_location, R.string.everything), close) {
            actions.clean(ask.photos, everything = it == 1)
        }
        is Ask.Smaller -> ChoiceBox(R.string.make_smaller, R.string.smaller_text, listOf(R.string.same_quality, R.string.good_quality), close) {
            actions.makeSmaller(ask.photos, if (it == 0) -1 else 85)
        }
        is Ask.Collage -> CollageBox(app, ask.photos, actions.messages, close)
        is Ask.Date -> DateBox(ask.photos, app.oldDates, close, {
            actions.undoDates(it)
            close()
        }) {
            actions.setDates(ask.photos, it)
            close()
        }
        is Ask.Tag -> TagsBox(app.tags, ask.photos, close)
    }
}

@Composable
private fun ChoiceBox(title: Int, text: Int, choices: List<Int>, onClose: () -> Unit, onChoose: (Int) -> Unit) {
    ActionBox(stringResource(title), stringResource(text), onClose, listOf(Action(stringResource(R.string.cancel), onClick = onClose))) {
        Column {
            choices.forEachIndexed { i, choice ->
                BoxRow(stringResource(choice), null) {
                    onClose()
                    onChoose(i)
                }
            }
        }
    }
}

// Characters that a file or folder can't have
fun fileName(text: String) = text.trim().trimStart('.').filter { it !in "/\\:*?\"<>|" && it >= ' ' }.take(120).trim()

@Composable
fun BoxRow(text: String, quiet: String?, modifier: Modifier = Modifier, isSentence: Boolean = false, onClick: () -> Unit) {
    Column(modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp).padding(vertical = 12.dp), Arrangement.spacedBy(2.dp)) {
        Text(text, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
        if (quiet != null && isSentence) {
            Text(quiet, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        } else if (quiet != null) {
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

@Composable
private fun RenameManyBox(photos: List<Photo>, all: List<Photo>, onClose: () -> Unit, onRename: (Map<Long, String>) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    val clean = fileName(name)
    val names = remember(photos, all, clean) { if (clean.isEmpty()) emptyMap() else numberedNames(photos, clean, all) }
    val done = { if (names.isNotEmpty()) onRename(names) }
    ActionBox(
        stringResource(R.string.rename),
        stringResource(R.string.rename_many_text),
        onClose,
        listOfNotNull(
            Action(stringResource(R.string.cancel), onClick = onClose),
            Action(stringResource(R.string.rename), strong = true, onClick = done).takeIf { names.isNotEmpty() },
        ),
    ) {
        NameField(name, { name = it }, stringResource(R.string.name), done)
        if (names.isNotEmpty()) {
            val inOrder = names.values.sorted()
            Text(stringResource(R.string.from_to, inOrder.first(), inOrder.last()), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}
