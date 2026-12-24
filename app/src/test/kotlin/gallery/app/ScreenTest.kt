package gallery.app

import android.Manifest.permission.ACCESS_MEDIA_LOCATION
import android.Manifest.permission.READ_MEDIA_IMAGES
import android.Manifest.permission.READ_MEDIA_VIDEO
import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.os.Looper
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.IdlingPolicies
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.launch
import org.junit.Rule
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLog

// Runs the real app without a phone, and saves pictures of it in build/screenshots
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w400dp-h800dp-xhdpi")
abstract class ScreenTest {
    protected lateinit var media: FakeMedia

    private var watcher: Thread? = null

    // The app reads the photos as soon as it starts, so they must be there before
    @get:Rule(order = 0)
    val phone = object : ExternalResource() {
        override fun before() {
            media = Robolectric.buildContentProvider(FakeMedia::class.java).create(MediaStore.AUTHORITY).get()
            shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, ACCESS_MEDIA_LOCATION)
            ShadowLog.stream = System.out
            IdlingPolicies.setMasterPolicyTimeout(20, TimeUnit.SECONDS)
            // What a test does that hangs
            val main = Thread.currentThread()
            watcher = thread(isDaemon = true) {
                try {
                    Thread.sleep(16_000)
                    repeat(12) {
                        println("SLOW windows: " + WindowInspector.getGlobalWindowViews().joinToString(" ## ") { tell(it) })
                        Thread.sleep(37)
                    }
                    repeat(6) {
                        println("SLOW main: " + main.stackTrace.take(45).joinToString(" < "))
                        Thread.sleep(300)
                    }
                    Thread.getAllStackTraces().filterKeys { "Dispatcher" in it.name }.forEach { (thread, stack) ->
                        println("SLOW ${thread.name}: " + stack.take(25).joinToString(" < "))
                    }
                } catch (_: InterruptedException) {
                    // The test is over
                }
            }
            fill()
            // Robolectric's own drawing code must not start on several background threads at once
            BitmapFactory.decodeFile(media.file(1).path)
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(media.file(1)))
        }

        override fun after() {
            watcher?.interrupt()
        }
    }

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    protected val app get() = rule.activity.application as GalleryApp

    protected fun daysAgo(days: Long, hour: Int = 12) = LocalDate.now().minusDays(days).atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    protected fun fill() {
        for (i in 0 until 6) media.add("IMG_$i.jpg", "DCIM/Camera/", daysAgo(0, i + 1), favorite = i == 2)
        for (i in 6 until 15) media.add("IMG_$i.jpg", "DCIM/Camera/", daysAgo(1, i))
        media.add("VID_1.mp4", "DCIM/Camera/", daysAgo(1, 20), "video/mp4", 75_000)
        for (i in 0 until 5) media.add("Screenshot_$i.png", "Pictures/Screenshots/", daysAgo(400 + i.toLong()), "image/png")
        media.add("Old.jpg", "DCIM/Camera/", daysAgo(3), trashed = true)
    }

    // Which views want a layout, and how large they are
    private fun tell(view: View): String {
        val root = (view as? ViewRootForTest)?.let { " pending=${it.hasPendingMeasureOrLayout}" }.orEmpty()
        val inside = (view as? ViewGroup)?.let { group -> (0 until group.childCount).mapNotNull { group.getChildAt(it) }.joinToString(" ") { tell(it) } }.orEmpty()
        return "${view.javaClass.simpleName}(${view.width}x${view.height} m${view.measuredWidth}x${view.measuredHeight} asks=${view.isLayoutRequested}$root)[$inside]"
    }

    // What the app does in the background comes back to the main thread, which is this one: it must get its turn
    protected fun waitFor(millis: Long, condition: () -> Boolean) = rule.waitUntil(millis) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    protected fun waitForPhotos(count: Int = 21) {
        waitFor(20_000) { app.library.photos?.size == count }
        rule.waitForIdle()
        // Yes to every question of Android
        rule.runOnUiThread { app.changes.launch = { app.changes.answer(true) } }
    }

    protected fun menu(entry: String) {
        rule.onNodeWithContentDescription("Menu").performClick()
        rule.onNodeWithText(entry).performClick()
        rule.waitForIdle()
    }

    protected fun longPress(photo: String) {
        rule.onNodeWithContentDescription(photo).performTouchInput { longClick() }
        rule.waitForIdle()
    }

    // Errors in there would get lost otherwise
    protected fun inApp(block: suspend () -> Unit) = rule.runOnUiThread {
        app.scope.launch {
            try {
                block()
            } catch (e: Throwable) {
                println("LOST " + e.stackTraceToString())
                throw e
            }
        }
    }

    // A blinking cursor in a dialog never lets the test get idle, so time stands still for it
    protected fun standStill(block: () -> Unit) {
        rule.mainClock.autoAdvance = false
        block()
        rule.mainClock.advanceTimeBy(600)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    protected fun menuStill(entry: String) {
        rule.onNodeWithContentDescription("Menu").performClick()
        rule.mainClock.advanceTimeBy(600)
        rule.onNodeWithText(entry).performClick()
        rule.mainClock.advanceTimeBy(600)
    }

    protected fun column(name: String, column: String) = media.rows.first { it[MediaColumns.DISPLAY_NAME] == name }[column]

    protected fun picture(name: String) {
        // Pictures are loaded in the background
        repeat(10) {
            rule.waitForIdle()
            Thread.sleep(60)
        }
        val file = File(System.getProperty("screenshots")!!, "$name.png").apply { parentFile!!.mkdirs() }
        rule.runOnUiThread {
            // The window in front, for example a menu
            val view = WindowInspector.getGlobalWindowViews().last()
            val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(image))
            file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
