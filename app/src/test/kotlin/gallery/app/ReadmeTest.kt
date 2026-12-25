package gallery.app

import android.provider.MediaStore.MediaColumns
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import gallery.app.data.folderKey
import org.junit.Test

// Makes the pictures of the README, in build/screenshots/readme: the real app with drawn photos
class ReadmeTest : ScreenTest() {
    private class Album(val name: String, val path: String, val count: Int, val megabytes: Double, val newest: Long)

    private val albums = listOf(
        Album("Camera", "DCIM/Camera/", 2481, 5.7, 0),
        Album("Family", "Pictures/Family/", 812, 4.8, 9),
        Album("Lapland 2026", "Pictures/Lapland 2026/", 346, 6.1, 20),
        Album("Screenshots", "Pictures/Screenshots/", 655, 0.6, 1),
        Album("WhatsApp Images", "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/", 1930, 0.3, 2),
        Album("Download", "Download/", 74, 1.3, 3),
        Album("Tampere", "Pictures/Tampere/", 208, 5.3, 4),
        Album("Food", "Pictures/Food/", 131, 4.1, 5),
        Album("Work", "Pictures/Work/", 89, 2.3, 6),
        Album("Summer cottage", "Pictures/Summer cottage/", 417, 6.2, 30),
        Album("Cats", "Pictures/Cats/", 533, 3.4, 31),
        Album("Collages", "Pictures/Collages/", 12, 3.2, 32),
        Album("Recipes", "Pictures/Recipes/", 46, 1.5, 33),
        Album("Concerts", "Pictures/Concerts/", 97, 45.4, 34),
        Album("Wallpapers", "Pictures/Wallpapers/", 28, 2.3, 35),
        Album("Edited", "Pictures/Edited/", 63, 3.0, 36),
        Album("Movies", "Movies/", 19, 384.2, 37),
        Album("Scans", "Pictures/Scans/", 41, 1.3, 38),
        Album("Garden", "Pictures/Garden/", 154, 4.6, 39),
        Album("Old phone", "Pictures/Old phone/", 1204, 2.2, 40),
        Album("Boat", "Pictures/Boat/", 66, 5.1, 41),
    )

    @Test
    fun `pictures for the README`() {
        waitForPhotos()
        media.isColorful = true
        media.rows.clear()
        for (album in albums) {
            for (i in 0 until album.count) {
                // Several on each day, the last day has 11
                val day = album.newest + (i + 7) / 18
                media.add("IMG_${4000 - i}.jpg", album.path, daysAgo(day, 21 - i % 18), favorite = i % 9 == 4, size = (album.megabytes * 1_000_000).toLong())
            }
        }
        // The test tool can only show the large view of a format that is read as a whole
        val open = media.rows.first { it[MediaColumns.DISPLAY_NAME] == "IMG_3998.jpg" }
        open[MediaColumns.DISPLAY_NAME] = "Lake.avif"
        open[MediaColumns.MIME_TYPE] = "image/avif"
        media.changed()
        waitForPhotos(albums.sumOf { it.count })
        rule.runOnUiThread { app.settings.pinned = setOf("DCIM/Camera/", "Pictures/Family/", "Pictures/Lapland 2026/").map { folderKey("external_primary", it) }.toSet() }

        rule.runOnUiThread { app.settings.lastPlaces = listOf("Pictures/Tampere/", "Pictures/Cats/").joinToString("\n") { folderKey("external_primary", it) } }

        screen("photos")
        rule.onNodeWithText("FOLDERS").performClick()
        screen("folders")
        rule.onNodeWithText("Lapland 2026").performTouchInput { longClick() }
        screen("folder-menu")
        rule.onNodeWithText("Unpin").performClick()
        rule.waitForIdle()
        menu("Settings")
        screen("settings")
        rule.onNodeWithText("Folders as tiles").performClick()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.waitForIdle()
        screen("folder-list")
        rule.onNodeWithText("Family").performClick()
        longPress("Photo, IMG_3996.jpg")
        rule.onNodeWithContentDescription("Menu").performClick()
        screen("cover")
        rule.onNodeWithText("Move to folder").performClick()
        screen("move")
        rule.onNodeWithText("CANCEL").performClick()
        rule.onNodeWithContentDescription("Photo, IMG_3995.jpg").performClick()
        rule.onNodeWithContentDescription("Photo, IMG_3992.jpg").performClick()
        rule.onNodeWithContentDescription("Photo, IMG_3990.jpg").performClick()
        menu("Collage")
        waitFor(20_000) { rule.onAllNodesWithText("SAVE").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("GRID").performClick()
        screen("collage")
        rule.onNodeWithText("CANCEL").performClick()
        rule.onNodeWithContentDescription("Cancel").performClick()
        rule.onNodeWithContentDescription("Back").performClick()

        rule.onNodeWithText("ALL").performClick()
        rule.onNodeWithContentDescription("Photo, Lake.avif").performClick()
        screen("viewer")
        rule.onNodeWithContentDescription("Details").performClick()
        screen("details")
        rule.onNodeWithText("CLOSE").performClick()
        rule.onNodeWithContentDescription("Edit").performClick()
        waitFor(20_000) { rule.onAllNodesWithText("1200 × 900").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Colors").performClick()
        rule.onNodeWithContentDescription("Saturation").performTouchInput { click(centerRight - Offset(60f, 0f)) }
        screen("editor-colors")
        rule.onNodeWithContentDescription("Filters").performClick()
        waitFor(20_000) { rule.onAllNodesWithText("STRUCK").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("STRUCK").performClick()
        screen("editor-filters")
        rule.onNodeWithContentDescription("Crop").performClick()
        rule.onNodeWithContentDescription("Straighten").performTouchInput { click(center + Offset(60f, 0f)) }
        screen("editor-crop")
        // Out of the tool, then out of the editor
        repeat(2) {
            rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
            rule.waitForIdle()
        }
        rule.onNodeWithText("DISCARD").performClick()
        rule.onNodeWithContentDescription("Back").performClick()

        rule.onNodeWithContentDescription("Search").performClick()
        rule.onNodeWithContentDescription("Search").performTextInput("garden")
        screen("search")
        rule.onNodeWithContentDescription("Close search").performClick()
        rule.runOnUiThread {
            app.settings.light = true
            app.settings.folderList = false
        }
        rule.onNodeWithText("FOLDERS").performClick()
        screen("light")
    }
}
