package gallery.app

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.espresso.IdlingPolicies
import gallery.app.ui.GalleryTheme
import gallery.app.ui.NameField
import gallery.app.ui.Question
import java.util.concurrent.TimeUnit
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "w400dp-h800dp-xhdpi")
class DialogTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    // Boxes wider than 320 dp asked for a new layout without end
    @Test
    fun `a box with a text field comes to rest`() {
        IdlingPolicies.setMasterPolicyTimeout(8, TimeUnit.SECONDS)
        rule.setContent { GalleryTheme(false) { Question("Title", null, "OK", {}, {}) { NameField("Text", {}, "Label") {} } } }
        rule.waitForIdle()
        rule.onNodeWithText("Text").assertExists()
    }
}
