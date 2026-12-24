package gallery.app

import android.app.KeyguardManager
import android.os.SystemClock
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

class ScreensTest : ScreenTest() {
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
