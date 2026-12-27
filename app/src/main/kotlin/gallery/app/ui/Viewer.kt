// One photo on the whole screen; swiping shows the next one
package gallery.app.ui

import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import gallery.app.R
import gallery.app.data.Clip
import gallery.app.data.Extras
import gallery.app.data.MotionPhoto
import gallery.app.data.Photo
import gallery.app.data.Settings
import gallery.app.data.canCleanVideo
import gallery.app.data.canLoseLocation
import gallery.app.data.canSetDate
import gallery.app.data.picture
import gallery.app.data.thumb
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage
import me.saket.telephoto.zoomable.rememberZoomableImageState
import me.saket.telephoto.zoomable.rememberZoomableState

private const val MAX_ZOOM = 8f
private val WhenTaken = DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm", Locale.ENGLISH)

// isOurs: the photo is in Android's media index, so it can be changed
@Composable
fun Viewer(photos: List<Photo>, start: Int, settings: Settings, actions: PhotoActions, isOurs: Boolean, onShown: (Photo) -> Unit, onClose: () -> Unit) {
    val pager = rememberPagerState(start.coerceIn(photos.indices)) { photos.size }
    var showBars by rememberSaveable { mutableStateOf(true) }
    val photo = photos[pager.currentPage.coerceIn(photos.indices)]
    val shown by rememberUpdatedState(photo)
    val close by rememberUpdatedState(onClose)
    val down = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var isPlaying by rememberSaveable { mutableStateOf(false) }
    // The motion photo that is open, to save its video
    var motion by remember { mutableStateOf<Pair<Long, Clip>?>(null) }
    // Where the video is, to save that picture of it
    val videoPlace = remember { longArrayOf(0) }
    val toggle = {
        showBars = !showBars || isPlaying
        isPlaying = false
    }
    BackHandler(onBack = onClose)
    LaunchedEffect(photo.id) { onShown(photo) }
    SystemBars(showBars)
    WideColors()
    // Trimming and editing are pages on top of this one
    val isCovered = actions.open != null
    if (isPlaying) {
        val dragged by pager.interactionSource.collectIsDraggedAsState()
        LaunchedEffect(dragged) { if (dragged) isPlaying = false }
        LaunchedEffect(Unit) {
            while (true) {
                delay(4_000)
                // Videos are left out
                val next = (1..photos.size).map { (pager.currentPage + it) % photos.size }.firstOrNull { !photos[it].isVideo } ?: break
                if (next == pager.currentPage + 1) pager.animateScrollToPage(next, animationSpec = tween(700)) else pager.scrollToPage(next)
            }
        }
    }

    Box(
        (if (isPlaying) Modifier.keepScreenOn() else Modifier)
            .fillMaxSize()
            .graphicsLayer { alpha = 1f - (abs(down.value) / size.height).coerceIn(0f, 0.7f) }
            .background(MaterialTheme.colorScheme.background)
            // Down closes it, up shows the details. A zoomed photo and the pager take their own gestures first.
            .pointerInput(Unit) {
                val far = 110.dp.toPx()
                val back: () -> Unit = { scope.launch { down.animateTo(0f) } }
                detectVerticalDragGestures(
                    onDragCancel = back,
                    onDragEnd = {
                        when {
                            down.value > far -> close()
                            down.value < -far -> {
                                back()
                                actions.ask = Ask.Details(shown)
                            }
                            else -> back()
                        }
                    },
                ) { change, amount ->
                    change.consume()
                    scope.launch { down.snapTo(down.value + if (down.value + amount < 0) amount / 2 else amount) }
                }
            },
    ) {
        HorizontalPager(
            pager,
            Modifier.fillMaxSize().graphicsLayer { translationY = down.value },
            beyondViewportPageCount = 1,
            pageSpacing = 16.dp,
            key = { photos[it].id },
        ) { page ->
            val item = photos[page]
            val isShown = pager.settledPage == page
            if (item.isVideo) {
                VideoPage(item, isShown, isCovered, showBars, settings.muted, settings.repeatVideos, actions.videoPlaces, { settings.muted = it }, toggle, { videoPlace[0] = it }) { actions.openWith(item) }
            } else {
                PhotoPage(item, isShown && !isCovered, showBars, settings, toggle, { motion = item.id to it }) { actions.open = Open.Panorama(item) }
            }
        }
        AnimatedVisibility(showBars, Modifier.align(Alignment.TopCenter), fadeIn(), fadeOut()) {
            Column(Modifier.background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
                TopRow {
                    IconAction(R.drawable.ic_back, stringResource(R.string.back), onClose, Modifier.padding(start = 6.dp))
                    Caps(
                        Instant.ofEpochMilli(photo.taken).atZone(ZoneId.systemDefault()).format(WhenTaken),
                        Modifier.weight(1f).padding(start = 6.dp),
                        MaterialTheme.typography.labelSmall,
                        MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    MenuAction(R.drawable.ic_more, stringResource(R.string.menu)) {
                        listOfNotNull(
                            Choice(R.string.rotate) { actions.turn(listOf(photo)) }.takeIf { isOurs && !photo.isVideo },
                            Choice(R.string.trim) { actions.open = Open.Trim(photo) }.takeIf { isOurs && photo.isVideo && photo.duration > 0 },
                            Choice(R.string.save_frame) { actions.saveFrame(photo, videoPlace[0]) }.takeIf { isOurs && photo.isVideo },
                            Choice(R.string.save_motion) { motion?.let { actions.saveClip(photo, it.second) } }.takeIf { isOurs && motion?.first == photo.id },
                            Choice(R.string.slideshow) {
                                showBars = false
                                isPlaying = true
                            }.takeIf { photos.size > 1 },
                            Choice(R.string.move_to, divider = true) { actions.ask = Ask.Move(listOf(photo), copy = false) }.takeIf { isOurs },
                            Choice(R.string.copy_to) { actions.ask = Ask.Move(listOf(photo), copy = true) }.takeIf { isOurs },
                            Choice(R.string.rename) { actions.ask = Ask.Rename(photo) }.takeIf { isOurs },
                            Choice(R.string.change_date) { actions.ask = Ask.Date(listOf(photo)) }.takeIf { isOurs && photo.canSetDate() },
                            Choice(R.string.use_as_cover) { actions.useAsCover(photo) }.takeIf { isOurs },
                            Choice(R.string.tags) { actions.ask = Ask.Tag(listOf(photo)) }.takeIf { isOurs },
                            if (settings.cleanShare) {
                                Choice(R.string.share_whole, divider = true) { actions.shareWhole(listOf(photo)) }
                            } else {
                                Choice(R.string.share_clean, divider = true) { actions.shareClean(listOf(photo)) }.takeIf { !photo.isVideo || photo.canCleanVideo() }
                            },
                            Choice(R.string.remove_details) { actions.ask = Ask.Clean(listOf(photo)) }.takeIf { isOurs && photo.canLoseLocation() },
                            Choice(R.string.make_smaller) { actions.ask = Ask.Smaller(listOf(photo)) }.takeIf { isOurs && photo.mime == "image/jpeg" },
                            Choice(R.string.use_as, divider = true) { actions.useAs(photo) }.takeIf { !photo.isVideo },
                            Choice(R.string.print) { actions.print(photo) }.takeIf { !photo.isVideo },
                            Choice(R.string.open_with, divider = photo.isVideo) { actions.openWith(photo) },
                        )
                    }
                }
                JobRows(actions.running)
            }
        }
        AnimatedVisibility(showBars, Modifier.align(Alignment.BottomCenter), fadeIn(), fadeOut()) {
            Box(Modifier.background(MaterialTheme.colorScheme.background).navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = SidePadding), Arrangement.SpaceAround, Alignment.CenterVertically) {
                    if (isOurs) {
                        IconAction(
                            if (photo.isFavorite) R.drawable.ic_star_filled else R.drawable.ic_star,
                            stringResource(if (photo.isFavorite) R.string.remove_favorite else R.string.add_favorite),
                            { actions.favorite(listOf(photo), !photo.isFavorite) },
                        )
                    }
                    IconAction(R.drawable.ic_share, stringResource(R.string.share), { actions.share(listOf(photo)) })
                    if (isOurs && !photo.isVideo) {
                        IconAction(R.drawable.ic_edit, stringResource(R.string.edit), { actions.open = Open.Edit(photo) })
                    }
                    IconAction(R.drawable.ic_info, stringResource(R.string.details), { actions.ask = Ask.Details(photo) })
                    if (isOurs) {
                        IconAction(R.drawable.ic_delete, stringResource(R.string.delete), { actions.toBin(listOf(photo)) })
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoPage(photo: Photo, isShown: Boolean, showBars: Boolean, settings: Settings, onTap: () -> Unit, onMotion: (Clip) -> Unit, onPanorama: () -> Unit) {
    val context = LocalContext.current
    val label = stringResource(R.string.photo_label, photo.name)
    val extras by produceState<Extras?>(null, photo.uri, photo.modified) {
        if (photo.mime == "image/jpeg" || photo.mime == "image/heic" || photo.mime == "image/heif") {
            value = withContext(Dispatchers.IO) { MotionPhoto.find(context, photo.uri) }
        }
    }
    var video by remember(photo.id) { mutableStateOf<Uri?>(null) }
    var isTaking by remember(photo.id) { mutableStateOf(false) }
    val isStillShown by rememberUpdatedState(isShown)
    val scope = rememberCoroutineScope()
    var hasFailed by remember(photo.uri, photo.modified) { mutableStateOf(false) }
    LaunchedEffect(isShown, extras) {
        if (!isShown) video = null else extras?.clip?.let(onMotion)
    }
    Box(Modifier.fillMaxSize().semantics { contentDescription = label }, Alignment.Center) {
        ZoomableAsyncImage(
            remember(photo.uri, photo.modified) {
                // Until the whole photo is read, its small picture from the grid is there
                val cache = SingletonImageLoader.get(context).memoryCache
                val small = listOf(512, 256).map { MemoryCache.Key(photo.thumb(it).key) }.firstOrNull { cache?.get(it) != null }
                ImageRequest.Builder(context)
                    .data(photo.picture())
                    .placeholderMemoryCacheKey(small)
                    .listener(
                        onError = { _, error ->
                            Log.w("Gallery", "A photo can't be shown", error.throwable)
                            hasFailed = true
                        },
                    )
                    .build()
            },
            null,
            Modifier.fillMaxSize(),
            state = rememberZoomableImageState(rememberZoomableState(ZoomSpec(maxZoomFactor = MAX_ZOOM))),
            onClick = { onTap() },
        )
        if (hasFailed) {
            // Its small picture may be behind it
            val plate = Modifier.background(MaterialTheme.colorScheme.background).padding(horizontal = 18.dp, vertical = 14.dp)
            Text(stringResource(R.string.cant_show), plate, MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        video?.let { uri ->
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                VideoPlayer(uri, null, false, settings.muted, {}, Modifier.clickable { video = null }, label, {}) { video = null }
            }
        }
        val found = extras?.clip
        if (extras?.isPanorama == true && showBars && isShown) {
            OverPhoto(stringResource(R.string.look_around), Modifier.align(Alignment.BottomCenter), onPanorama)
        } else if (found != null && video == null && showBars && isShown) {
            OverPhoto(stringResource(R.string.play_motion), Modifier.align(Alignment.BottomCenter)) {
                if (!isTaking) {
                    isTaking = true
                    scope.launch {
                        val file = withContext(Dispatchers.IO) { MotionPhoto.takeOut(context, photo.uri, found) }
                        isTaking = false
                        // Swiped away meanwhile: it would play where nobody sees it
                        if (isStillShown) video = file?.toUri()
                    }
                }
            }
        }
    }
}

// Just above the bar of the viewer
@Composable
private fun OverPhoto(text: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .navigationBarsPadding()
            .padding(bottom = 76.dp)
            .background(MaterialTheme.colorScheme.background)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Caps(text, color = MaterialTheme.colorScheme.onSurface)
    }
}

// The bars of Android go away together with those of the viewer, and come back when it closes
@Composable
fun SystemBars(show: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val bars = remember(window) { WindowCompat.getInsetsController(window, window.decorView) }
    LaunchedEffect(show) {
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (show) bars.show(WindowInsetsCompat.Type.systemBars()) else bars.hide(WindowInsetsCompat.Type.systemBars())
    }
    DisposableEffect(bars) {
        onDispose { bars.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

// Display P3 and Ultra HDR photos as they are meant to be, where the screen can do it
@Composable
private fun WideColors() {
    val activity = LocalActivity.current ?: return
    val view = LocalView.current
    DisposableEffect(activity) {
        val screen = view.display
        activity.window.colorMode = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && screen?.isHdr == true -> ActivityInfo.COLOR_MODE_HDR
            screen?.isWideColorGamut == true -> ActivityInfo.COLOR_MODE_WIDE_COLOR_GAMUT
            else -> ActivityInfo.COLOR_MODE_DEFAULT
        }
        onDispose { activity.window.colorMode = ActivityInfo.COLOR_MODE_DEFAULT }
    }
}
