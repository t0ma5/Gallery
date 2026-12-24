package gallery.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import gallery.app.ui.GalleryScreens
import gallery.app.ui.GalleryTheme

abstract class BaseActivity : ComponentActivity() {
    val app get() = application as GalleryApp

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setBars(app.settings.light)
    }

    override fun onStart() {
        super.onStart()
        app.library.refresh()
    }

    @Composable
    fun Themed(content: @Composable () -> Unit) {
        LaunchedEffect(app.settings.light) { setBars(app.settings.light) }
        GalleryTheme(app.settings.light) {
            LockGate(app.lock) { content() }
        }
    }

    private fun setBars(light: Boolean) {
        val transparent = Color.TRANSPARENT
        val style = if (light) SystemBarStyle.light(transparent, transparent) else SystemBarStyle.dark(transparent)
        enableEdgeToEdge(style, style)
    }
}

class MainActivity : BaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            Themed { GalleryScreens(app) }
        }
    }
}
