package gallery.app

import android.Manifest.permission.ACCESS_MEDIA_LOCATION
import android.Manifest.permission.READ_MEDIA_IMAGES
import android.Manifest.permission.READ_MEDIA_VIDEO
import android.app.AppOpsManager
import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.os.Looper
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import android.view.Gravity
import android.view.WindowManager
import android.view.inspector.WindowInspector
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.core.graphics.withTranslation
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.IdlingPolicies
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.launch
import org.junit.Rule
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowEnvironment
import org.robolectric.shadows.ShadowLog

// Runs the real app without a phone, and saves pictures of it in build/screenshots
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w400dp-h800dp-xhdpi")
abstract class ScreenTest {
    protected lateinit var media: FakeMedia

    // The app reads the photos as soon as it starts, so they must be there before
    @get:Rule(order = 0)
    val phone = object : ExternalResource() {
        override fun before() {
            media = Robolectric.buildContentProvider(FakeMedia::class.java).create(MediaStore.AUTHORITY).get()
            shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, ACCESS_MEDIA_LOCATION)
            ShadowLog.stream = System.out
            IdlingPolicies.setMasterPolicyTimeout(20, TimeUnit.SECONDS)
            // Android looks at the first storage of the phone to tell whether an app may see all files; Robolectric has none
            ShadowEnvironment.addExternalDir("phone")
            setAllFiles(false)
            // The question for it has a test of its own
            ApplicationProvider.getApplicationContext<GalleryApp>().settings.askedAll = true
            fill()
            // Robolectric's own drawing code must not start on several background threads at once
            BitmapFactory.decodeFile(media.file(1).path)
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(media.file(1)))
        }
    }

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    protected val app get() = rule.activity.application as GalleryApp

    protected fun setAllFiles(on: Boolean) {
        val phone = ApplicationProvider.getApplicationContext<Application>()
        val mode = if (on) AppOpsManager.MODE_ALLOWED else AppOpsManager.MODE_ERRORED
        shadowOf(phone.getSystemService(AppOpsManager::class.java)).setMode("android:manage_external_storage", phone.applicationInfo.uid, phone.packageName, mode)
    }

    protected fun daysAgo(days: Long, hour: Int = 12) = LocalDate.now().minusDays(days).atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    protected fun fill() {
        for (i in 0 until 6) media.add("IMG_$i.jpg", "DCIM/Camera/", daysAgo(0, i + 1), favorite = i == 2)
        for (i in 6 until 15) media.add("IMG_$i.jpg", "DCIM/Camera/", daysAgo(1, i))
        media.add("VID_1.mp4", "DCIM/Camera/", daysAgo(1, 20), "video/mp4", 75_000)
        for (i in 0 until 5) media.add("Screenshot_$i.png", "Pictures/Screenshots/", daysAgo(400 + i.toLong()), "image/png")
        media.add("Old.jpg", "DCIM/Camera/", daysAgo(3), trashed = true)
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

    // A tab or a button. The title of a box may have the same words.
    protected fun button(text: String) = rule.onNode(hasText(text) and hasClickAction())

    // substring: entries that are on have a dot behind their name
    protected fun menu(entry: String, substring: Boolean = false) {
        rule.onNodeWithContentDescription("Menu").performClick()
        rule.onNodeWithText(entry, substring).performClick()
        rule.waitForIdle()
    }

    // Opens the page of settings, changes some and goes back
    protected fun settings(vararg names: String, page: String? = null) {
        menu("Settings")
        for (name in names) rule.onNode(hasText(name) and isToggleable()).performScrollTo().performClick()
        rule.waitForIdle()
        if (page != null) picture(page)
        rule.onNodeWithContentDescription("Back").performClick()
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

    // While the clock stands still
    protected fun menuStill(entry: String) {
        rule.onNodeWithContentDescription("Menu").performClick()
        rule.mainClock.advanceTimeBy(600)
        rule.onNodeWithText(entry).performClick()
        rule.mainClock.advanceTimeBy(600)
    }

    protected fun column(name: String, column: String) = media.rows.first { it[MediaColumns.DISPLAY_NAME] == name }[column]

    // Pictures are loaded in the background
    private fun settle() = repeat(10) {
        rule.waitForIdle()
        Thread.sleep(60)
    }

    // The whole screen, with menus and boxes where they are
    protected fun screen(name: String) {
        settle()
        val file = File(System.getProperty("screenshots")!!, "readme/$name.png").apply { parentFile!!.mkdirs() }
        rule.runOnUiThread {
            val views = WindowInspector.getGlobalWindowViews().filter { it.width > 0 && it.height > 0 }
            val image = Bitmap.createBitmap(views[0].width, views[0].height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(image)
            for (view in views) {
                val window = view.layoutParams as WindowManager.LayoutParams
                if (window.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND != 0) canvas.drawColor(Color.argb((window.dimAmount * 255).toInt(), 0, 0, 0))
                val place = Rect()
                Gravity.apply(if (window.gravity == 0) Gravity.CENTER else window.gravity, view.width, view.height, Rect(0, 0, image.width, image.height), window.x, window.y, place)
                canvas.withTranslation(place.left.toFloat(), place.top.toFloat()) { view.draw(this) }
            }
            file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    protected fun picture(name: String): Bitmap {
        settle()
        val file = File(System.getProperty("screenshots")!!, "$name.png").apply { parentFile!!.mkdirs() }
        lateinit var image: Bitmap
        rule.runOnUiThread {
            // The window in front, for example a menu
            val view = WindowInspector.getGlobalWindowViews().last { it.width > 0 && it.height > 0 }
            image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(image))
            file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return image
    }
}
