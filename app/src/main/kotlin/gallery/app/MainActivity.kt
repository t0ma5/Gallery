package gallery.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import gallery.app.ui.GalleryScreens
import gallery.app.ui.GalleryTheme
import gallery.app.ui.Start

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

const val EXTRA_PLACE = "place"
const val EXTRA_PHOTO = "photo"

class MainActivity : BaseActivity() {
    private var start by mutableStateOf<Start?>(null)

    // From a shortcut or the widget
    private fun read(intent: Intent) {
        val photo = intent.getLongExtra(EXTRA_PHOTO, -1).takeIf { it >= 0 }
        val place = intent.getStringExtra(EXTRA_PLACE)
        if (photo != null || place != null) {
            start = Start(place, photo)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        read(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) read(intent)
        setContent {
            Themed { GalleryScreens(app, begin = start) }
        }
    }
}
