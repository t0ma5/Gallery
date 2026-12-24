package gallery.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import gallery.app.ui.GalleryScreens
import gallery.app.ui.GalleryTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as GalleryApp
        setBars(app.settings.light)
        setContent {
            LaunchedEffect(app.settings.light) { setBars(app.settings.light) }
            GalleryTheme(app.settings.light) {
                GalleryScreens(app.library, app.settings)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        (application as GalleryApp).library.refresh()
    }

    private fun setBars(light: Boolean) {
        val transparent = Color.TRANSPARENT
        val style = if (light) SystemBarStyle.light(transparent, transparent) else SystemBarStyle.dark(transparent)
        enableEdgeToEdge(style, style)
    }
}
