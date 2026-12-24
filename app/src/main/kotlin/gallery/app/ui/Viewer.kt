// One photo on the whole screen; swiping shows the next one
package gallery.app.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import gallery.app.R
import gallery.app.data.Photo
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage
import me.saket.telephoto.zoomable.rememberZoomableImageState
import me.saket.telephoto.zoomable.rememberZoomableState

private const val MAX_ZOOM = 8f
private val WhenTaken = DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm", Locale.ENGLISH)

@Composable
fun Viewer(photos: List<Photo>, start: Int, onShown: (Photo) -> Unit, onClose: () -> Unit) {
    val pager = rememberPagerState(start.coerceIn(photos.indices)) { photos.size }
    var showBars by rememberSaveable { mutableStateOf(true) }
    val photo = photos[pager.currentPage.coerceIn(photos.indices)]
    BackHandler(onBack = onClose)
    LaunchedEffect(photo.id) { onShown(photo) }
    SystemBars(showBars)

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, pageSpacing = 16.dp, key = { photos[it].id }) { page ->
            ZoomableAsyncImage(
                photos[page].uri,
                stringResource(R.string.photo_label, photos[page].name),
                Modifier.fillMaxSize(),
                state = rememberZoomableImageState(rememberZoomableState(ZoomSpec(maxZoomFactor = MAX_ZOOM))),
                onClick = { showBars = !showBars },
            )
        }
        AnimatedVisibility(showBars, Modifier.align(Alignment.TopCenter), fadeIn(), fadeOut()) {
            Box(Modifier.background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
                TopRow {
                    IconAction(R.drawable.ic_back, stringResource(R.string.back), onClose, Modifier.padding(start = 6.dp))
                    Caps(
                        Instant.ofEpochMilli(photo.taken).atZone(ZoneId.systemDefault()).format(WhenTaken),
                        Modifier.padding(start = 6.dp),
                        MaterialTheme.typography.labelSmall,
                        MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

// The bars of Android go away together with those of the viewer, and come back when it closes
@Composable
fun SystemBars(show: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val bars = WindowCompat.getInsetsController(window, window.decorView)
    LaunchedEffect(show) {
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (show) bars.show(WindowInsetsCompat.Type.systemBars()) else bars.hide(WindowInsetsCompat.Type.systemBars())
    }
    DisposableEffect(Unit) {
        onDispose { bars.show(WindowInsetsCompat.Type.systemBars()) }
    }
}
