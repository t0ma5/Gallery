// Everything that changes photos. Without access to all files, Android itself asks the user before an app may touch photos
// it didn't make.
package gallery.app.data

import android.Manifest.permission.ACCESS_MEDIA_LOCATION
import android.app.PendingIntent
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import android.util.Log
import androidx.annotation.PluralsRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.exifinterface.media.ExifInterface
import gallery.app.R
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

// Android takes no more in one request
private const val MOST_AT_ONCE = 2000

// Where photos can be put: a folder in a volume, for example DCIM/Trip/
data class Place(val volume: String, val path: String)

// Without access to all files, Android lets apps write only below these folders. With it, everywhere but in the private folders
// of other apps. The very top has no name to move something to.
fun canHold(path: String, isVideo: Boolean, seesAll: Boolean = false): Boolean {
    if (seesAll) {
        return path.trim('/').isNotEmpty() && PrivateFolders.none { path.startsWith(it, ignoreCase = true) }
    }
    val top = path.substringBefore('/')
    return top == Environment.DIRECTORY_DCIM || top == Environment.DIRECTORY_PICTURES || isVideo && top == Environment.DIRECTORY_MOVIES
}

private val PrivateFolders = listOf("Android/data/", "Android/obb/")

// Turning only needs a note in the file, no pixel changes. Other formats have no place for it that apps can write.
fun Photo.canTurn() = mime == "image/jpeg" || mime == "image/png" || mime == "image/webp"

fun Photo.canLoseLocation() = canTurn() || canCleanVideo()

fun Photo.canLoseEverything() = mime == "image/jpeg" || canCleanVideo()

// A change of many files, which can take minutes. text: the plural for "Copying 3 of 40".
// canStop = false: half of it would be worse than none or all
class FileJob(@param:PluralsRes val text: Int, val canStop: Boolean = true) {
    var total by mutableIntStateOf(0)
        internal set
    var done by mutableIntStateOf(0)
        internal set

    // The file it is at is finished first
    var isStopping by mutableStateOf(false)
        private set

    // It ended before all files had their turn
    val wasStopped get() = isStopping && done < total

    fun stop() {
        if (canStop) isStopping = true
    }
}

// photos: those it worked for. hasFailed: Android could not do it for others, which is something else than a user who said no.
class Done(val photos: List<Photo>, val hasFailed: Boolean)

class Changes(private val context: Context, private val library: Library, private val tags: Tags, private val oldDates: OldDates) {
    private val resolver = context.contentResolver
    private val one = Mutex()
    private var waiting: CompletableDeferred<Boolean>? = null

    // One file at a time in the whole app: two that read a photo and write it back would undo or damage each other's work.
    // Fair, or a single change would have to wait until a long job is done.
    private val writing = ReentrantLock(true)

    // What the pages show, the oldest first
    var running by mutableStateOf(emptyList<FileJob>())
        private set

    val seesAll get() = library.seesAll

    // Set by the activity that is shown
    var launch: ((IntentSender) -> Unit)? = null

    fun answer(isAllowed: Boolean) {
        waiting?.complete(isAllowed)
        waiting = null
    }

    // How many it was allowed for, from the first on
    private class Allowed(val count: Int, val hasFailed: Boolean)

    // "bin" and "favorite" are done by Android then
    private suspend fun ask(photos: List<Photo>, request: (List<Uri>) -> PendingIntent): Done =
        askFor(photos.map { it.uri }, request).let { Done(photos.take(it.count), it.hasFailed) }

    private suspend fun askFor(uris: List<Uri>, request: (List<Uri>) -> PendingIntent): Allowed = one.withLock {
        var allowed = 0
        var hasFailed = false
        for (part in uris.chunked(MOST_AT_ONCE)) {
            val start = launch
            if (start == null) {
                hasFailed = true
                break
            }
            val answer = CompletableDeferred<Boolean>().also { waiting = it }
            try {
                start(request(part).intentSender)
            } catch (e: RuntimeException) {
                // For example a photo that is gone meanwhile
                Log.w("Gallery", "Android refused the request", e)
                waiting = null
                hasFailed = true
                break
            }
            if (!answer.await()) {
                break
            }
            allowed += part.size
        }
        Allowed(allowed, hasFailed)
    }

    private class State(val isTrashed: Boolean, val isFavorite: Boolean)

    // Android says yes also when it could not do it for some, so look at what is really there. isDone: gets null when the photo is gone.
    private suspend fun check(asked: Done, isDone: (State?) -> Boolean): Done {
        if (asked.photos.isEmpty()) return asked
        val done = withContext(Dispatchers.IO) {
            val states = HashMap<Long, State>()
            try {
                for (part in asked.photos.chunked(MOST_AT_ONCE)) {
                    val query = Bundle(AlsoInBin).apply { putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaColumns._ID} IN (${part.joinToString(",") { it.id.toString() }})") }
                    val columns = arrayOf(MediaColumns._ID, MediaColumns.IS_TRASHED, MediaColumns.IS_FAVORITE)
                    (resolver.query(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), columns, query, null) ?: return@withContext emptyList()).use {
                        while (it.moveToNext()) states[it.getLong(0)] = State(it.getInt(1) == 1, it.getInt(2) == 1)
                    }
                }
            } catch (e: RuntimeException) {
                Log.w("Gallery", "Can't see whether it worked", e)
                return@withContext emptyList()
            }
            // What is on an SD card that was taken out is not gone
            val isThere = asked.photos.map { it.volume }.distinct().associateWith { it == MediaStore.VOLUME_EXTERNAL_PRIMARY || directoryOf(context, it) != null }
            asked.photos.filter { isThere[it.volume] == true && isDone(states[it.id]) }
        }
        return Done(done, asked.hasFailed || done.size < asked.photos.size)
    }

    // With access to all files it is done at once, and Android is only asked for what didn't work
    private suspend fun directly(photos: List<Photo>, change: (Photo) -> Boolean, isDone: (State?) -> Boolean, request: (List<Uri>) -> PendingIntent): Done {
        val done = if (seesAll) withContext(Dispatchers.IO) { photos.filter { attempt { change(it) } } } else emptyList()
        val ids = done.mapTo(HashSet()) { it.id }
        val asked = check(ask(photos.filter { it.id !in ids }, request), isDone)
        return Done(done + asked.photos, asked.hasFailed)
    }

    private fun mark(photo: Photo, column: String, on: Boolean) = resolver.update(photo.uri, ContentValues().apply { put(column, if (on) 1 else 0) }, AlsoInBin) > 0

    suspend fun toBin(photos: List<Photo>): Done {
        val done = directly(photos, { mark(it, MediaColumns.IS_TRASHED, true) }, { it == null || it.isTrashed }) { MediaStore.createTrashRequest(resolver, it, true) }
        val ids = done.photos.map { it.id }.toSet()
        library.replace { photo -> photo.takeIf { it.id !in ids } }
        // Android reports no changes in folders with a .nomedia file
        library.refresh()
        return done
    }

    suspend fun restore(photos: List<Photo>): Done {
        val done = directly(photos, { mark(it, MediaColumns.IS_TRASHED, false) }, { it?.isTrashed == false }) { MediaStore.createTrashRequest(resolver, it, false) }
        // Another photo may have taken its name meanwhile
        withContext(Dispatchers.IO) { for (photo in done.photos) takeTags(photo, photo.uri, photo.volume, photo.path, photo.name) }
        library.refresh()
        return done
    }

    // For good. Whoever calls this has asked the user before, see PhotoActions.askDelete.
    suspend fun delete(photos: List<Photo>): Done {
        val done = directly(photos, { resolver.delete(it.uri, AlsoInBin) > 0 }, { it == null }) { MediaStore.createDeleteRequest(resolver, it) }
        val ids = done.photos.mapTo(HashSet()) { it.id }
        tags.forget(done.photos, (library.allPhotos + library.bin).filter { it.id !in ids })
        library.refresh()
        return done
    }

    suspend fun favorite(photos: List<Photo>, on: Boolean): Done {
        val done = directly(photos.filter { it.isFavorite != on }, { mark(it, MediaColumns.IS_FAVORITE, on) }, { it?.isFavorite == on }) { MediaStore.createFavoriteRequest(resolver, it, on) }
        val ids = done.photos.map { it.id }.toSet()
        library.replace { if (it.id in ids) it.copy(isFavorite = on) else it }
        return done
    }

    // Photos that were being written when the app was closed, not looked at yet
    var unfinished by mutableStateOf(emptyList<Unfinished>())
        private set

    // Only at the start of the app
    fun findUnfinished() {
        unfinished = Unfinished.find(context)
    }

    // Those of them that are broken, until the user has answered
    var broken by mutableStateOf(emptyList<Unfinished>())
        private set

    suspend fun findBroken() {
        val all = unfinished
        unfinished = emptyList()
        broken = withContext(Dispatchers.IO) { all.filter { writing.withLock { it.isBroken(resolver, this@Changes) } } }
    }

    // They are asked about again at the next start, but not for ever
    fun leaveBroken() {
        broken.filter { it.isOld }.forEach { it.forget() }
        broken = emptyList()
    }

    // Returns whether all are as they were before; null when the user said no
    suspend fun putBack(): Boolean? {
        val broken = this.broken
        this.broken = emptyList()
        val answer = if (seesAll) Allowed(broken.size, false) else askFor(broken.map { it.uri }) { MediaStore.createWriteRequest(resolver, it) }
        val allowed = broken.take(answer.count)
        if (allowed.isEmpty()) {
            return if (answer.hasFailed) false else null
        }
        val count = withContext(Dispatchers.IO) {
            allowed.count { photo ->
                attempt {
                    writing.withLock {
                        // It may have changed since the user was asked
                        if (photo.isBroken(resolver, this@Changes)) photo.putBack(resolver)
                        photo.isDone
                    }
                }
            }
        }
        library.refresh()
        return count == broken.size
    }

    // Returns how many were changed; null when the user said no
    suspend fun edit(photos: List<Photo>, job: FileJob? = null, change: (Photo) -> Boolean): Int? {
        val answer = if (seesAll) Done(photos, false) else ask(photos) { MediaStore.createWriteRequest(resolver, it) }
        val allowed = answer.photos
        if (allowed.isEmpty()) {
            return if (answer.hasFailed) 0 else null
        }
        val count = each(allowed, job) { photo ->
            // It may have been stopped while this waited
            writing.withLock { if (job?.isStopping == true) null else change(photo) }
        }
        library.refresh()
        return count
    }

    // Returns for how many it worked. change: null when it was stopped before this one.
    private suspend fun each(photos: List<Photo>, job: FileJob?, change: (Photo) -> Boolean?): Int {
        if (job == null) {
            return withContext(Dispatchers.IO) { photos.count { attempt { change(it) == true } } }
        }
        job.total = photos.size
        running += job
        try {
            return withContext(Dispatchers.IO) {
                var count = 0
                for (photo in photos) {
                    if (job.isStopping) break
                    var isSkipped = false
                    val isDone = attempt {
                        val result = change(photo)
                        isSkipped = result == null
                        result == true
                    }
                    if (isSkipped) break
                    if (isDone) count++
                    job.done++
                }
                count
            }
        } finally {
            running -= job
        }
    }

    private fun attempt(change: () -> Boolean): Boolean = try {
        change()
    } catch (e: IOException) {
        Log.w("Gallery", "A photo was not changed", e)
        false
    } catch (e: RuntimeException) {
        // The media index reports most problems this way: SecurityException, IllegalStateException, IllegalArgumentException
        Log.w("Gallery", "A photo was not changed", e)
        false
    } catch (e: OutOfMemoryError) {
        Log.w("Gallery", "Too big to change", e)
        false
    }

    // Android gives a photo another name, such as "Lake (1).jpg", when its own is taken there. So its tags go to where it really is.
    // uri: of the file it is now
    private fun takeTags(photo: Photo, uri: Uri, volume: String, path: String, name: String) {
        // Tags may also be there from a photo that is long gone
        if (tags.of(photo).isEmpty() && tags.of(photo.copy(volume = volume, path = path, name = name)).isEmpty()) return
        val now = try {
            resolver.query(uri, arrayOf(MediaColumns.RELATIVE_PATH, MediaColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) (it.getString(0) ?: path) to (it.getString(1) ?: name) else null
            }
        } catch (e: RuntimeException) {
            Log.w("Gallery", "Android doesn't tell where the photo is now", e)
            null
        }
        tags.moved(photo, volume, now?.first ?: path, now?.second ?: name, library.allPhotos + library.bin)
    }

    suspend fun move(photos: List<Photo>, place: Place): Int? = edit(photos, FileJob(R.plurals.moving)) { photo ->
        var uri: Uri? = photo.uri
        val isMoved = if (photo.volume == place.volume) {
            resolver.update(photo.uri, ContentValues().apply { put(MediaColumns.RELATIVE_PATH, place.path) }, null) > 0
        } else {
            // To or from an SD card: the old one only goes to the bin when the new one is complete
            uri = copyOne(photo, place)
            uri != null && resolver.update(photo.uri, ContentValues().apply { put(MediaColumns.IS_TRASHED, 1) }, null) > 0
        }
        if (isMoved) takeTags(photo, uri ?: photo.uri, place.volume, place.path, photo.name)
        isMoved
    }

    // parent: the path of the folder it goes into, empty for the top of the storage.
    suspend fun moveFolder(folder: Folder, parent: String, name: String): FolderResult {
        val old = folder.path
        val new = "$parent$name/"
        val isSame = new.equals(old, ignoreCase = true)
        if (new == old) return FolderResult.DONE
        if (!isSame && new.startsWith(old, ignoreCase = true)) return FolderResult.FAILED
        val all = library.allPhotos
        val root = if (seesAll) directoryOf(context, folder.volume) else null
        val isTaken = !isSame && (
            all.any { it.volume == folder.volume && it.path.startsWith(new, ignoreCase = true) } ||
                root != null && withContext(Dispatchers.IO) { !isFree(File(root, new)) }
            )
        if (isTaken) return FolderResult.EXISTS
        fun isInside(photo: Photo) = photo.volume == folder.volume && photo.path.startsWith(old)
        val inside = all.filter(::isInside)
        if (root != null && withContext(Dispatchers.IO) { renameDirectory(File(root, old), File(root, new)) }) {
            // What is in the bin went along too
            // Two of them can have the same place and name, and then the same tags
            for (photo in (inside + library.bin.filter(::isInside)).distinctBy { it.path to it.name }) tags.moved(photo, path = new + photo.path.removePrefix(old))
            library.refresh()
            return FolderResult.DONE
        }
        // Android can't tell two names apart that differ only in capitals when it moves one photo after the other
        if (isSame) return FolderResult.FAILED
        // The .nomedia file would stay behind, and every gallery would show them
        if (inside.any { it.isNoMedia }) return FolderResult.FAILED
        val count = edit(inside, FileJob(R.plurals.moving, canStop = false)) { photo ->
            val path = new + photo.path.removePrefix(old)
            val isMoved = resolver.update(photo.uri, ContentValues().apply { put(MediaColumns.RELATIVE_PATH, path) }, null) > 0
            if (isMoved) takeTags(photo, photo.uri, photo.volume, path, photo.name)
            isMoved
        }
        return when (count) {
            null -> FolderResult.REFUSED
            0 -> FolderResult.FAILED
            inside.size -> FolderResult.DONE
            else -> FolderResult.PARTLY
        }
    }

    suspend fun copy(photos: List<Photo>, place: Place): Int {
        val count = each(photos, FileJob(R.plurals.copying)) { copyOne(it, place) != null }
        library.refresh()
        return count
    }

    suspend fun rename(photo: Photo, name: String): Int? = edit(listOf(photo)) { renameOne(it, name) }

    // Inside of edit
    fun renameOne(photo: Photo, name: String): Boolean {
        // Its tags are under the name it has now, which the list may not know yet
        val old = resolver.query(photo.uri, arrayOf(MediaColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        val isRenamed = resolver.update(photo.uri, ContentValues().apply { put(MediaColumns.DISPLAY_NAME, name) }, null) > 0
        if (isRenamed) takeTags(photo.copy(name = old ?: photo.name), photo.uri, photo.volume, photo.path, name)
        return isRenamed
    }

    suspend fun turn(photos: List<Photo>, degrees: Int): Int? = edit(photos) { photo ->
        changeExif(photo.uri) { exif ->
            exif.turn(degrees)
            exif.keepDay(photo.taken)
        }
    }

    fun refresh() = library.refresh()

    // The pixels stay as they are. The photo is only replaced once its new version is complete.
    // alsoClip: false comes back when the video of a motion photo could not be cleaned as well
    fun changeExif(uri: Uri, alsoClip: Boolean = false, change: (ExifInterface) -> Unit): Boolean {
        if (!seesLocation) {
            // What Android leaves out while reading must not get lost by writing it back
            return resolver.openFileDescriptor(uri, "rw")?.use { file ->
                val exif = ExifInterface(file.fileDescriptor)
                change(exif)
                exif.saveAttributes()
                !alsoClip || cleanClip(FileInputStream(file.fileDescriptor).channel, FileOutputStream(file.fileDescriptor).channel, isBlind = true)
            } ?: false
        }
        val folder = File(context.cacheDir, "exif").apply { mkdirs() }
        val work = File.createTempFile("new", null, folder)
        try {
            openOriginal(uri).use { input -> work.outputStream().use { input.copyTo(it) } }
            ExifInterface(work).apply {
                change(this)
                saveAttributes()
            }
            val isClean = !alsoClip || RandomAccessFile(work, "rw").use { cleanClip(it.channel, it.channel, isBlind = false) }
            replaceContent(context, this, uri, work)
            return isClean
        } finally {
            work.delete()
        }
    }

    private fun cleanClip(input: FileChannel, output: FileChannel, isBlind: Boolean): Boolean = attempt {
        MotionPhoto.find(input)?.let { cleanVideo(input, output, everything = false, it.start, it.start + it.length, isBlind) }
        true
    }

    // In the file itself: only what tells something is written over, which goes fast even for a long video
    fun cleanVideo(uri: Uri, everything: Boolean): Boolean = resolver.openFileDescriptor(uri, "rw")?.use { file ->
        cleanVideo(FileInputStream(file.fileDescriptor).channel, FileOutputStream(file.fileDescriptor).channel, everything, isBlind = !seesLocation)
        true
    } ?: false

    // Into the file, see Dates.kt. change: what the old one is noted in, before anything is written
    fun setDate(photo: Photo, millis: Long, change: File): Boolean {
        if (!photo.isVideo) {
            return changeExif(photo.uri) { exif ->
                val old = exif.dateTags()
                exif.setDate(millis)
                oldDates.add(change, OldDate(photo.id, millis, exif.writtenDate(), photo.taken, old))
            }
        }
        return changeVideo(photo) { input, output ->
            val old = videoDate(input)
            oldDates.add(change, OldDate(photo.id, millis, "${millis / 1000}", old ?: photo.taken, null))
            setVideoDate(input, output, millis)
            true
        }
    }

    // false: it has another date by now, so this one is not the one before
    fun restoreDate(photo: Photo, old: OldDate): Boolean {
        if (photo.isVideo) {
            return changeVideo(photo) { input, output ->
                val isSame = videoDate(input)?.let { "${it / 1000}" } == old.written
                if (isSame) setVideoDate(input, output, old.before)
                isSame
            }
        }
        if (openOriginal(photo.uri).use { ExifInterface(it).writtenDate() } != old.written) return false
        // It may have had no date. Then Android took the time the file was changed, which is now: so it gets the day it was shown at.
        return changeExif(photo.uri) { exif -> if (old.tags != null) exif.setDateTags(old.tags, old.before) else exif.setDate(old.before) }
    }

    private fun changeVideo(photo: Photo, change: (FileChannel, FileChannel) -> Boolean): Boolean = resolver.openFileDescriptor(photo.uri, "rw")?.use { file ->
        change(FileInputStream(file.fileDescriptor).channel, FileOutputStream(file.fileDescriptor).channel)
    } ?: false

    // Not while the photo is being written. A video can take minutes and is never written over as a whole, so nobody waits for that.
    fun copyOne(photo: Photo, place: Place, name: String = photo.name): Uri? =
        if (photo.isVideo) copyNow(photo, place, name) else writing.withLock { copyNow(photo, place, name) }

    private fun copyNow(photo: Photo, place: Place, name: String): Uri? = create(name, photo.mime, place, photo.taken) { output ->
        val copied = openOriginal(photo.uri).use { it.copyTo(output) }
        if (photo.size in 1..<Long.MAX_VALUE && copied < photo.size) {
            throw IOException("Only $copied of ${photo.size} bytes")
        }
    }

    // Without this permission Android blanks the place in every photo it hands out
    val seesLocation get() = context.checkSelfPermission(ACCESS_MEDIA_LOCATION) == PERMISSION_GRANTED

    // With the place where it was taken, which Android leaves out otherwise
    fun openOriginal(uri: Uri): InputStream {
        val source = if (uri.authority == MediaStore.AUTHORITY && seesLocation) MediaStore.setRequireOriginal(uri) else uri
        return resolver.openInputStream(source) ?: throw IOException("Can't open $uri")
    }

    // A new file. Others see it only when it is complete; when something goes wrong nothing is left behind.
    fun create(name: String, mime: String, place: Place, taken: Long?, write: (OutputStream) -> Unit): Uri? {
        val isVideo = mime.startsWith("video/")
        val collection = if (isVideo) MediaStore.Video.Media.getContentUri(place.volume) else MediaStore.Images.Media.getContentUri(place.volume)
        val values = ContentValues().apply {
            put(MediaColumns.DISPLAY_NAME, name)
            put(MediaColumns.MIME_TYPE, mime)
            put(MediaColumns.RELATIVE_PATH, place.path)
            if (taken != null) put(MediaColumns.DATE_TAKEN, taken)
            put(MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: return null
        var isDone = false
        try {
            (resolver.openOutputStream(uri, "w") ?: throw IOException("Can't write $uri")).use(write)
            if (taken != null) keepTime(uri, taken)
            isDone = resolver.update(uri, ContentValues().apply { put(MediaColumns.IS_PENDING, 0) }, null) > 0
        } finally {
            if (!isDone) {
                resolver.delete(uri, null, null)
            }
        }
        return uri
    }

    // Android forgets the date it was told as soon as it reads the file. When there is none inside, as in a screenshot, it goes by the
    // time of the file.
    private fun keepTime(uri: Uri, taken: Long) {
        val isKept = attempt {
            val path = resolver.query(uri, arrayOf(MediaColumns.DATA), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
            path != null && File(path).setLastModified(taken)
        }
        if (!isKept) Log.w("Gallery", "The new file has the time of now")
    }
}

// Android leaves out what is in the bin otherwise
internal val AlsoInBin = Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE) }

// ExifInterface leaves a photo as it is when it doesn't say which side is up, as in most screenshots
fun ExifInterface.turn(degrees: Int, isMirrored: Boolean = false) {
    if (getAttributeInt(ExifInterface.TAG_ORIENTATION, 0) !in ExifInterface.ORIENTATION_NORMAL..ExifInterface.ORIENTATION_ROTATE_270) {
        setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
    }
    if (isMirrored) flipHorizontally()
    rotate(degrees)
}
