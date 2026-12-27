package gallery.app

import android.app.KeyguardManager
import android.graphics.Color
import android.os.SystemClock
import android.provider.MediaStore.MediaColumns
import androidx.activity.compose.setContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import gallery.app.data.coversOf
import gallery.app.data.foldersOf
import gallery.app.ui.GalleryScreens
import gallery.app.ui.GalleryTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

class ScreensTest : ScreenTest() {
    @Test
    fun `photos by day, folders and favorites`() {
        waitForPhotos()
        rule.onNodeWithText("Today").assertIsDisplayed()
        rule.onNodeWithText("Yesterday").assertIsDisplayed()
        rule.onNodeWithContentDescription("Video, VID_1.mp4, 1:15").assertIsDisplayed()
        rule.onNodeWithContentDescription("Photo, Old.jpg").assertDoesNotExist()
        assertEquals(1, app.library.bin.size)
        picture("photos")
        button("Folders").performClick()
        rule.onNodeWithText("Camera").assertIsDisplayed()
        rule.onNodeWithText("16 · 19.8 MB").assertIsDisplayed()
        picture("folders")
        rule.onNodeWithText("Screenshots").performClick()
        rule.onNodeWithContentDescription("Photo, Screenshot_0.png").assertIsDisplayed()
        picture("folder")
        rule.onNodeWithContentDescription("Back").performClick()
        button("Favorites").performClick()
        rule.onNodeWithContentDescription("Photo, IMG_2.jpg").assertIsDisplayed()
        rule.onNodeWithContentDescription("Photo, IMG_3.jpg").assertDoesNotExist()
        rule.onNodeWithContentDescription("Menu").performClick()
        picture("menu")
        rule.onNodeWithText("Settings").performClick()
        picture("settings")
        rule.onNodeWithText("Light theme").performClick()
        picture("settings-light")
        rule.onNodeWithContentDescription("Back").performClick()
        button("All").performClick()
        picture("light")
        assertTrue(app.settings.light)
    }

    @Test
    fun `the icons can be seen on the bars, in dark and light`() {
        waitForPhotos()
        // How bright the menu icon and what is around it are
        fun shades(name: String): List<Int> {
            val area = rule.onNodeWithContentDescription("Menu").fetchSemanticsNode().boundsInRoot
            val image = picture(name)
            return (area.left.toInt() until area.right.toInt()).flatMap { x -> (area.top.toInt() until area.bottom.toInt()).map { y -> Color.red(image.getPixel(x, y)) } }
        }
        val dark = shades("icons-dark")
        assertTrue("${dark.max()} on ${dark.min()}", dark.max() > 200 && dark.min() < 40)
        rule.runOnUiThread { app.settings.light = true }
        rule.waitForIdle()
        val light = shades("icons-light")
        assertTrue("${light.min()} on ${light.max()}", light.min() < 60 && light.max() > 240)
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
        rule.onNodeWithText("Today").assertDoesNotExist()
        button("Folders").performClick()
        rule.onNodeWithText("Screenshots").performClick()
        menu("Hide folder")
        rule.onNodeWithText("Screenshots").assertDoesNotExist()
        rule.onNodeWithText("Camera").assertIsDisplayed()
        menu("Hidden folders")
        rule.onNodeWithText("Screenshots").performClick()
        menu("Show folder again")
        rule.onNodeWithText("No hidden folders").assertIsDisplayed()
        assertTrue(app.settings.hidden.isEmpty())
    }

    @Test
    fun `what was deleted from a hidden folder is in a bin of its own`() {
        media.add("Secret.jpg", "DCIM/Private/", daysAgo(2), trashed = true)
        media.changed()
        waitForPhotos()
        waitFor(5_000) { app.library.bin.size == 2 }
        rule.runOnUiThread { app.settings.hidden = setOf("external_primary:DCIM/Private/") }
        menu("Bin")
        rule.onNodeWithContentDescription("Photo, Old.jpg").assertIsDisplayed()
        rule.onNodeWithContentDescription("Photo, Secret.jpg").assertDoesNotExist()
        // It empties only what it shows
        menu("Empty bin")
        rule.onNodeWithText("1 item will be gone for good.").assertIsDisplayed()
        button("Delete").performClick()
        waitFor(5_000) { media.rows.none { it[MediaColumns.DISPLAY_NAME] == "Old.jpg" } }
        assertTrue(media.rows.any { it[MediaColumns.DISPLAY_NAME] == "Secret.jpg" })
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Back").performClick()
        menu("Hidden folders")
        menu("Bin of hidden folders")
        rule.onNodeWithContentDescription("Photo, Secret.jpg").assertIsDisplayed()
        picture("hidden-bin")
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("No hidden folders").assertIsDisplayed()
    }

    @Test
    fun `another app opens one photo of a hidden folder, not all`() {
        waitForPhotos()
        rule.runOnUiThread { app.settings.hidden = setOf("external_primary:DCIM/Camera/") }
        val photo = app.library.photos!!.first { it.name == "IMG_4.jpg" }
        rule.runOnUiThread { rule.activity.setContent { GalleryTheme(false) { GalleryScreens(app, single = photo) } } }
        rule.onNodeWithContentDescription("Photo, IMG_4.jpg").assertExists()
        // The pages beside the open one are there already
        rule.onNodeWithContentDescription("Photo, IMG_5.jpg").assertDoesNotExist()
        rule.onNodeWithContentDescription("Photo, IMG_3.jpg").assertDoesNotExist()
        rule.runOnUiThread { app.settings.hidden = emptySet() }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Photo, IMG_3.jpg").assertExists()
    }

    @Test
    fun `folders as tiles or as a list, pinned ones first`() {
        waitForPhotos()
        button("Folders").performClick()
        fun left(folder: String) = rule.onNodeWithText(folder).fetchSemanticsNode().boundsInRoot.left
        assertTrue(left("Camera") < left("Screenshots"))
        rule.onNodeWithText("Screenshots").performTouchInput { longClick() }
        rule.waitForIdle()
        picture("folder-menu")
        rule.onNodeWithText("Pin to the top").performClick()
        rule.waitForIdle()
        assertTrue(left("Screenshots") < left("Camera"))
        rule.onNodeWithContentDescription("Pinned").assertIsDisplayed()
        picture("pinned")
        settings("Folders as tiles")
        assertTrue(app.settings.folderList)
        fun top(folder: String) = rule.onNodeWithText(folder).fetchSemanticsNode().boundsInRoot.top
        assertTrue(top("Screenshots") < top("Camera"))
        picture("folder-list")
        // The same from inside the folder
        rule.onNodeWithText("Screenshots").performClick()
        menu("Unpin")
        rule.onNodeWithContentDescription("Back").performClick()
        rule.waitForIdle()
        assertTrue(top("Camera") < top("Screenshots"))
        assertTrue(app.settings.pinned.isEmpty())
    }

    @Test
    fun `the cover of a folder and what is shown on it`() {
        waitForPhotos()
        fun cover() = foldersOf(app.library.photos!!, covers = coversOf(app.settings.covers)).first { it.name == "Screenshots" }.cover.name
        button("Folders").performClick()
        rule.onNodeWithText("Screenshots").performClick()
        assertEquals("Screenshot_0.png", cover())
        longPress("Photo, Screenshot_3.png")
        menu("Make folder cover")
        assertEquals("Screenshot_3.png", cover())
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Screenshots").performTouchInput { longClick() }
        rule.onNodeWithText("Use newest as cover").performClick()
        rule.waitForIdle()
        assertEquals("Screenshot_0.png", cover())
        settings("Name", "Size of the folder", page = "folder-info")
        rule.onNodeWithText("Camera").assertDoesNotExist()
        rule.onNodeWithText("16").assertIsDisplayed()
        // Screen readers still say everything
        rule.onNodeWithContentDescription("Camera, 16 items, 19.8 MB").assertIsDisplayed()
        picture("folders-no-names")
    }

    @Test
    fun `only the favorites of a folder`() {
        waitForPhotos()
        button("Folders").performClick()
        rule.onNodeWithText("Camera").performClick()
        menu("Only favorites")
        rule.onNodeWithContentDescription("Photo, IMG_2.jpg").assertIsDisplayed()
        rule.onNodeWithContentDescription("Photo, IMG_3.jpg").assertDoesNotExist()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Screenshots").performClick()
        rule.onNodeWithContentDescription("Photo, Screenshot_0.png").assertIsDisplayed()
        menu("Only favorites")
        rule.onNodeWithText("No favorites here").assertIsDisplayed()
    }

    @Test
    fun `access to all files is asked for once`() {
        waitForPhotos()
        rule.runOnUiThread { app.settings.askedAll = false }
        rule.onNodeWithText("Move photos to any folder").assertIsDisplayed()
        picture("all-files")
        button("Open settings").performClick()
        assertEquals("android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION", shadowOf(rule.activity).nextStartedActivity.action)
        button("Not now").performClick()
        rule.onNodeWithText("Today").assertIsDisplayed()
        assertTrue(app.settings.askedAll)
    }

    @Test
    fun `settings that need Android`() {
        waitForPhotos()
        // No screen lock on this phone
        settings("App lock")
        assertFalse(app.settings.lock)
        // The message about it covers the last rows for a moment
        rule.mainClock.advanceTimeBy(5_000)
        settings("Folders hidden by apps")
        assertEquals("android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION", shadowOf(rule.activity).nextStartedActivity.action)
        // It was not allowed, so it must not begin by itself later
        rule.runOnUiThread { app.library.refresh() }
        waitFor(5_000) { !app.settings.noMedia }
        settings("Change without asking")
        assertEquals("android.settings.REQUEST_MANAGE_MEDIA", shadowOf(rule.activity).nextStartedActivity.action)
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(true)
        settings("App lock")
        assertTrue(app.settings.lock)
        // The screen lock of the phone is gone: nobody can be asked, and it can still be turned off
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(false)
        rule.mainClock.advanceTimeBy(5_000)
        settings("App lock")
        assertFalse(app.settings.lock)
    }

    @Test
    fun `the settings keep touches and stay open while locked`() {
        waitForPhotos()
        menu("Settings")
        // Where the menu of the gallery is, under the page
        rule.onRoot().performTouchInput { click(topRight + Offset(-40f, 60f)) }
        rule.waitForIdle()
        rule.onNodeWithText("Bin").assertDoesNotExist()
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(true)
        rule.runOnUiThread {
            app.lock.turn(true)
            app.lock.onActivityStopped(rule.activity)
            app.lock.comeBack(SystemClock.elapsedRealtime() + 61_000)
        }
        rule.onNodeWithText("Light theme").assertDoesNotExist()
        rule.runOnUiThread { app.lock.unlock() }
        rule.onNodeWithText("Light theme").assertIsDisplayed()
    }

    @Test
    fun `the end of the settings leads to GitHub`() {
        waitForPhotos()
        menu("Settings")
        rule.onNodeWithText("Source code on GitHub").performScrollTo().performClick()
        val intent = shadowOf(rule.activity).nextStartedActivity
        assertEquals("android.intent.action.VIEW https://github.com/t0ma5/Gallery", "${intent.action} ${intent.data}")
        rule.onNodeWithText("About").assertIsDisplayed()
        rule.onNodeWithText("Running version ", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Check for updates").performClick()
        assertEquals("https://github.com/t0ma5/Gallery/releases/latest", shadowOf(rule.activity).nextStartedActivity.data.toString())
        picture("settings-end")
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
        rule.onNodeWithText("Today").assertIsDisplayed()
        rule.runOnUiThread { app.lock.comeBack(SystemClock.elapsedRealtime() + 61_000) }
        rule.onNodeWithText("Today").assertDoesNotExist()
        rule.onNodeWithText("Unlock").assertIsDisplayed()
        picture("locked")
        rule.runOnUiThread { app.lock.unlock() }
        rule.onNodeWithText("Today").assertIsDisplayed()
    }

    @Test
    fun `a new photo appears by itself`() {
        waitForPhotos()
        media.add("New.jpg", "DCIM/Camera/", daysAgo(0, 23))
        media.changed()
        waitForPhotos(22)
        rule.onNodeWithContentDescription("Photo, New.jpg").assertIsDisplayed()
    }

    @Test
    fun `no favorites and no videos say so`() {
        media.rows.removeAll { it[MediaColumns.MIME_TYPE] == "video/mp4" }
        media.rows.forEach { it[MediaColumns.IS_FAVORITE] = 0 }
        media.changed()
        waitForPhotos(20)
        button("Favorites").performClick()
        rule.onNodeWithText("No favorites yet").assertIsDisplayed()
        button("Videos").performClick()
        rule.onNodeWithText("No videos yet").assertIsDisplayed()
    }
}
