package gallery.app

import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.window.Dialog
import androidx.test.espresso.IdlingPolicies
import gallery.app.ui.GalleryTheme
import gallery.app.ui.NameField
import gallery.app.ui.PlainField
import gallery.app.ui.Question
import java.util.concurrent.TimeUnit
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = android.app.Application::class)
class DialogTest {
    @get:Rule
    val rule = createComposeRule()

    @Before
    fun impatient() = IdlingPolicies.setMasterPolicyTimeout(8, TimeUnit.SECONDS)

    private fun show(content: @Composable () -> Unit) {
        rule.setContent { GalleryTheme(false) { content() } }
        rule.waitForIdle()
        rule.onNodeWithText("x").assertExists()
    }

    @Test
    fun a() = show { Dialog({}) { Text("x") } }

    @Test
    fun b() = show { Dialog({}) { BasicTextField("x", {}) } }

    @Test
    fun c() = show { Dialog({}) { PlainField("x", {}, "l") } }

    @Test
    fun d() = show { Dialog({}) { NameField("x", {}, "l") {} } }

    @Test
    fun e() = show { NameField("x", {}, "l") {} }

    @Test
    fun f() = show { Question("t", null, "a", {}, {}) { PlainField("x", {}, "l") } }

    @Test
    fun g() = show { Question("t", null, "a", {}, {}) { NameField("x", {}, "l") {} } }
}
