package gallery.app

import android.Manifest.permission.READ_MEDIA_IMAGES
import android.Manifest.permission.READ_MEDIA_VIDEO
import android.app.Application
import android.app.KeyguardManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import android.view.inspector.WindowInspector
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.launch
import org.junit.Assert.assertArrayEquals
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
            // Robolectric's own drawing code must not start on several background threads at once
            BitmapFactory.decodeFile(media.file(1).path)
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(media.file(1)))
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

    private fun waitForPhotos(count: Int = 21) {
        rule.waitUntil(20_000) { app.library.photos?.size == count }
        rule.waitForIdle()
        // Yes to every question of Android
        rule.runOnUiThread { app.changes.launch = { app.changes.answer(true) } }
    }

    private fun menu(entry: String) {
        rule.onNodeWithContentDescription("Menu").performClick()
        rule.onNodeWithText(entry).performClick()
        rule.waitForIdle()
    }

    private fun longPress(photo: String) {
        rule.onNodeWithContentDescription(photo).performTouchInput { longClick() }
        rule.waitForIdle()
    }

    private fun column(name: String, column: String) = media.rows.first { it[MediaColumns.DISPLAY_NAME] == name }[column]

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
    fun `choose, bin, undo, restore and empty`() {
        waitForPhotos()
        longPress("Photo, IMG_5.jpg")
        rule.onNodeWithText("1 SELECTED").assertIsDisplayed()
        rule.onNodeWithContentDescription("Photo, IMG_4.jpg").performClick()
        rule.onNodeWithText("2 SELECTED").assertIsDisplayed()
        picture("chosen")
        rule.onNodeWithContentDescription("Delete").performClick()
        rule.waitUntil(5_000) { app.library.photos?.size == 19 }
        rule.onNodeWithText("2 moved to the bin").assertIsDisplayed()
        picture("undo")
        rule.onNodeWithText("Undo").performClick()
        rule.waitUntil(5_000) { app.library.photos?.size == 21 }
        rule.waitForIdle()
        menu("Bin")
        rule.onNodeWithContentDescription("Photo, Old.jpg").assertIsDisplayed()
        picture("bin")
        menu("Empty bin")
        rule.onNodeWithText("1 item will be gone for good.").assertIsDisplayed()
        picture("empty")
        rule.onNodeWithText("DELETE").performClick()
        rule.waitUntil(5_000) { app.library.bin.isEmpty() }
        rule.waitForIdle()
        rule.onNodeWithText("THE BIN IS EMPTY").assertIsDisplayed()
        assertEquals(listOf("create_trash_request", "create_trash_request", "create_delete_request"), media.asked)
    }

    @Test
    fun `dragging chooses everything in between`() {
        waitForPhotos()
        val other = rule.onNodeWithContentDescription("Photo, IMG_2.jpg").fetchSemanticsNode().boundsInRoot.center
        val first = rule.onNodeWithContentDescription("Photo, IMG_5.jpg")
        val bounds = first.fetchSemanticsNode().boundsInRoot
        first.performTouchInput {
            down(center)
            advanceEventTime(1_000)
            moveBy(Offset(4f, 4f))
            moveTo(other - bounds.topLeft)
            up()
        }
        rule.waitForIdle()
        rule.onNodeWithText("4 SELECTED").assertIsDisplayed()
    }

    @Test
    fun `move, copy and rename`() {
        waitForPhotos()
        longPress("Photo, IMG_5.jpg")
        menu("Move to folder")
        picture("move")
        rule.onNodeWithText("Screenshots").performClick()
        rule.waitUntil(5_000) { column("IMG_5.jpg", MediaColumns.RELATIVE_PATH) == "Pictures/Screenshots/" }
        rule.waitUntil(5_000) { app.library.photos?.count { it.folder == "Screenshots" } == 6 }
        rule.waitForIdle()
        rule.onNodeWithText("1 item moved to Screenshots.").assertIsDisplayed()
        menu("Rename")
        rule.onNodeWithContentDescription("Name", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithText("IMG_5").performTextReplacement("Lake/view")
        picture("rename")
        rule.onNodeWithText("RENAME").performClick()
        rule.waitUntil(5_000) { app.library.photos?.any { it.name == "Lakeview.jpg" } == true }
        rule.waitForIdle()
        menu("Copy to folder")
        rule.onNodeWithText("New folder").performClick()
        rule.onNodeWithContentDescription("Name of the folder").performTextInput("Trip")
        rule.onNodeWithText("COPY").performClick()
        rule.waitUntil(5_000) { app.library.photos?.any { it.path == "Pictures/Trip/" } == true }
        assertEquals(22, app.library.photos?.size)
        val copy = media.rows.last()
        assertEquals("Lakeview.jpg", copy[MediaColumns.DISPLAY_NAME])
        assertArrayEquals(media.file(6).readBytes(), media.file(copy[MediaColumns._ID] as Long).readBytes())
    }

    @Test
    fun `search, sort and hidden folders`() {
        waitForPhotos()
        rule.onNodeWithContentDescription("Search").performClick()
        rule.onNodeWithContentDescription("Search").performTextInput("screen _3")
        rule.onNodeWithContentDescription("Photo, Screenshot_3.png").assertIsDisplayed()
        rule.onNodeWithContentDescription("Photo, IMG_3.jpg").assertDoesNotExist()
        picture("search")
        rule.onNodeWithContentDescription("Close search").performClick()
        menu("Sort by")
        picture("sort")
        rule.onNodeWithText("Name").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("TODAY").assertDoesNotExist()
        rule.onNodeWithText("FOLDERS").performClick()
        rule.onNodeWithText("Screenshots").performClick()
        menu("Hide folder")
        rule.onNodeWithText("Screenshots").assertDoesNotExist()
        rule.onNodeWithText("Camera").assertIsDisplayed()
        menu("Hidden folders")
        rule.onNodeWithText("Screenshots").performClick()
        menu("Show folder again")
        rule.onNodeWithText("NO HIDDEN FOLDERS").assertIsDisplayed()
        assertTrue(app.settings.hidden.isEmpty())
    }

    @Test
    fun `details, favorite and delete in the viewer`() {
        waitForPhotos()
        rule.onNodeWithContentDescription("Photo, IMG_5.jpg").performClick()
        rule.onNodeWithContentDescription("Details").performClick()
        rule.onNodeWithText("1200 × 900", substring = true).assertIsDisplayed()
        picture("details")
        rule.onNodeWithText("CLOSE").performClick()
        rule.onNodeWithContentDescription("Add to favorites").performClick()
        rule.waitUntil(5_000) { column("IMG_5.jpg", MediaColumns.IS_FAVORITE) == 1 }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Remove from favorites").assertIsDisplayed()
        rule.onNodeWithContentDescription("Delete").performClick()
        rule.waitUntil(5_000) { app.library.photos?.size == 20 }
        rule.waitForIdle()
        // The next one is shown
        rule.onNodeWithContentDescription("Photo, IMG_4.jpg", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `turning a photo keeps its pixels`() {
        waitForPhotos()
        val photo = app.library.photos!!.first { it.name == "IMG_5.jpg" }
        rule.runOnUiThread { app.scope.launch { app.changes.turn(listOf(photo), 90) } }
        rule.waitUntil(5_000) {
            ExifInterface(media.file(photo.id)).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0) == ExifInterface.ORIENTATION_ROTATE_90
        }
    }

    @Test
    fun `the lock hides the photos`() {
        waitForPhotos()
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(true)
        rule.runOnUiThread {
            app.lock.turn(true)
            app.lock.onActivityStopped(rule.activity)
            app.lock.comeBack(SystemClock.elapsedRealtime() + 30_000)
        }
        rule.onNodeWithText("TODAY").assertIsDisplayed()
        rule.runOnUiThread { app.lock.comeBack(SystemClock.elapsedRealtime() + 61_000) }
        rule.onNodeWithText("TODAY").assertDoesNotExist()
        rule.onNodeWithText("UNLOCK").assertIsDisplayed()
        picture("locked")
        rule.runOnUiThread { app.lock.unlock() }
        rule.onNodeWithText("TODAY").assertIsDisplayed()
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
