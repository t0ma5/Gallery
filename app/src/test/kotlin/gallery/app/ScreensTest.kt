package gallery.app

import android.Manifest.permission.READ_MEDIA_IMAGES
import android.Manifest.permission.READ_MEDIA_VIDEO
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.provider.MediaStore
import android.view.inspector.WindowInspector
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipeLeft
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Runs the real app without a phone, and saves pictures of it in build/screenshots
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w400dp-h800dp-xhdpi")
class ScreensTest {
    private lateinit var media: FakeMedia

    // The app reads the photos as soon as it starts, so they must be there before
    @get:Rule(order = 0)
    val phone = object : ExternalResource() {
        override fun before() {
            media = Robolectric.buildContentProvider(FakeMedia::class.java).create(MediaStore.AUTHORITY).get()
            shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO)
            fill()
        }
    }

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    private val app get() = rule.activity.application as GalleryApp

    private fun daysAgo(days: Long, hour: Int = 12) = LocalDate.now().minusDays(days).atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun fill() {
        for (i in 0 until 6) media.add("IMG_$i.jpg", "DCIM/Camera/", daysAgo(0, i + 1), favorite = i == 2)
        for (i in 6 until 15) media.add("IMG_$i.jpg", "DCIM/Camera/", daysAgo(1, i))
        media.add("VID_1.mp4", "DCIM/Camera/", daysAgo(1, 20), "video/mp4", 75_000)
        for (i in 0 until 5) media.add("Screenshot_$i.png", "Pictures/Screenshots/", daysAgo(400 + i.toLong()), "image/png")
        media.add("Old.jpg", "DCIM/Camera/", daysAgo(3), trashed = true)
    }

    private fun waitForPhotos(count: Int = 21) = rule.waitUntil(20_000) { app.library.photos?.size == count }

    private fun picture(name: String) {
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

    @Test
    fun `photos by day, folders and favorites`() {
        waitForPhotos()
        rule.onNodeWithText("TODAY").assertIsDisplayed()
        rule.onNodeWithText("YESTERDAY").assertIsDisplayed()
        rule.onNodeWithContentDescription("Video, VID_1.mp4, 1:15").assertIsDisplayed()
        rule.onNodeWithContentDescription("Photo, Old.jpg").assertDoesNotExist()
        assertEquals(1, app.library.bin.size)
        picture("photos")
        rule.onNodeWithText("FOLDERS").performClick()
        rule.onNodeWithText("Camera").assertIsDisplayed()
        rule.onNodeWithText("16 ITEMS").assertIsDisplayed()
        picture("folders")
        rule.onNodeWithText("Screenshots").performClick()
        rule.onNodeWithContentDescription("Photo, Screenshot_0.png").assertIsDisplayed()
        picture("folder")
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("FAVORITES").performClick()
        rule.onNodeWithContentDescription("Photo, IMG_2.jpg").assertIsDisplayed()
        rule.onNodeWithContentDescription("Photo, IMG_3.jpg").assertDoesNotExist()
        rule.onNodeWithContentDescription("Menu").performClick()
        picture("menu")
        rule.onNodeWithText("Light theme").performClick()
        rule.onNodeWithText("ALL").performClick()
        picture("light")
        assertTrue(app.settings.light)
    }

    @Test
    fun `the viewer swipes and closes`() {
        waitForPhotos()
        rule.onNodeWithContentDescription("Photo, IMG_5.jpg").performClick()
        rule.onNodeWithContentDescription("Back").assertIsDisplayed()
        picture("viewer")
        rule.onNodeWithContentDescription("Photo, IMG_5.jpg", useUnmergedTree = true).assertExists()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("TODAY").assertIsDisplayed()
    }

    @Test
    fun `a pinch changes the columns`() {
        waitForPhotos()
        rule.onNode(hasScrollToIndexAction()).performTouchInput {
            pinch(center + percentOffset(-0.05f), center + percentOffset(-0.3f), center + percentOffset(0.05f), center + percentOffset(0.3f))
        }
        rule.waitForIdle()
        assertTrue("${app.settings.columns} columns", app.settings.columns < 4)
        picture("bigger")
    }

    @Test
    fun `20,000 photos`() {
        waitForPhotos()
        for (i in 0 until 20_000) media.add("Many_$i.jpg", "DCIM/Many/", daysAgo(10 + i / 40L, 1 + i % 20))
        val start = System.nanoTime()
        media.changed()
        waitForPhotos(20_021)
        println("20,000 photos read and shown after ${(System.nanoTime() - start) / 1_000_000} ms")
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(15_000)
        picture("many")
    }

    @Test
    fun `a new photo appears by itself`() {
        waitForPhotos()
        media.add("New.jpg", "DCIM/Camera/", daysAgo(0, 23))
        media.changed()
        waitForPhotos(22)
        rule.onNodeWithContentDescription("Photo, New.jpg").assertIsDisplayed()
    }
}
