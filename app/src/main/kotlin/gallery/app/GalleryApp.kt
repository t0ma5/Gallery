package gallery.app

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.gif.AnimatedImageDecoder
import coil3.memory.MemoryCache
import gallery.app.data.Changes
import gallery.app.data.Library
import gallery.app.data.OldDates
import gallery.app.data.Settings
import gallery.app.data.Tags
import gallery.app.data.ThumbFetcher
import gallery.app.data.ThumbKeyer
import gallery.app.data.VideoPlaces
import gallery.app.data.WholePictureFetcher
import gallery.app.data.WholePictureKeyer
import gallery.app.data.removeLeftovers
import gallery.app.data.removeOldCopies
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class GalleryApp : Application(), SingletonImageLoader.Factory {
    // Work that goes on when a screen is left or the phone is rotated
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    lateinit var settings: Settings
        private set
    lateinit var library: Library
        private set
    lateinit var tags: Tags
        private set
    lateinit var oldDates: OldDates
        private set
    lateinit var changes: Changes
        private set
    lateinit var lock: AppLock
        private set
    lateinit var videoPlaces: VideoPlaces
        private set

    override fun onCreate() {
        super.onCreate()
        settings = Settings(this)
        library = Library(this, scope, settings)
        tags = Tags(this)
        oldDates = OldDates(this)
        changes = Changes(this, library, tags, oldDates)
        lock = AppLock(this, settings)
        videoPlaces = VideoPlaces(this)
        registerActivityLifecycleCallbacks(lock)
        scope.launch(Dispatchers.IO) { removeOldCopies(this@GalleryApp) }
        // At once, before anything can be saved
        removeLeftovers(this)
        changes.findUnfinished()
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components {
            add(ThumbKeyer())
            add(ThumbFetcher.Factory())
            add(WholePictureKeyer())
            add(WholePictureFetcher.Factory())
            add(AnimatedImageDecoder.Factory())
        }
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.3).build() }
        // Everything is on the phone already
        .diskCache(null)
        .build()
}
