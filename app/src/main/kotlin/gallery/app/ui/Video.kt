// Plays videos, and the short ones in motion photos
package gallery.app.ui

import android.net.Uri
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import coil3.compose.AsyncImage
import gallery.app.R
import gallery.app.data.Photo
import gallery.app.data.VideoPlaces
import gallery.app.data.clockTime
import gallery.app.data.thumb
import java.util.Locale
import kotlin.math.roundToLong
import kotlinx.coroutines.delay
import me.saket.telephoto.zoomable.rememberZoomableState
import me.saket.telephoto.zoomable.zoomable

private val Speeds = listOf(1f, 1.5f, 2f, 0.25f, 0.5f)

private val Sound = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()

@Composable
fun VideoPage(
    video: Photo,
    isShown: Boolean,
    // By a page on top of the viewer
    isCovered: Boolean,
    showBars: Boolean,
    isMuted: Boolean,
    repeats: Boolean,
    places: VideoPlaces,
    onMuted: (Boolean) -> Unit,
    onTap: () -> Unit,
    onPlace: (Long) -> Unit,
    onOpenWith: () -> Unit,
) {
    var isOpen by rememberSaveable(video.id) { mutableStateOf(false) }
    // Swiped away: the decoder is needed for the next one
    LaunchedEffect(isShown) {
        if (isShown) onPlace(0) else isOpen = false
    }
    val zoom = rememberZoomableState()
    var isFast by remember { mutableStateOf(false) }
    val label = stringResource(R.string.video_label, video.name, clockTime(video.duration))
    if (isOpen && isShown) {
        VideoPlayer(video.uri, video, showBars, isMuted, onMuted, Modifier
            // The long press begins it, lifting the finger ends it
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                    } while (event.changes.any { it.pressed })
                    isFast = false
                }
            }
            .zoomable(zoom, onClick = { onTap() }, onLongClick = { isFast = true }), label, onOpenWith, onPlace, isFast, repeats, isCovered,
            start = remember(video.id) { places.of(video) }, onLeave = { place, length -> places.leave(video, place, length) })
        return
    }
    Box(Modifier.fillMaxSize().zoomable(zoom, onClick = { onTap() }).semantics { contentDescription = label }, Alignment.Center) {
        AsyncImage(remember(video.uri, video.modified) { video.thumb(1024) }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        RoundAction(R.drawable.ic_play, stringResource(R.string.play)) { isOpen = true }
    }
}

// On top of a picture, so with a background of its own
@Composable
fun RoundAction(icon: Int, label: String, onClick: () -> Unit) {
    Box(Modifier.background(Color(0x99111111)).clickable(role = Role.Button, onClickLabel = label, onClick = onClick).padding(20.dp)) {
        Icon(painterResource(icon), label, tint = Color(0xFFE6E6E6))
    }
}

// photo: null for the video of a motion photo, which plays once and goes away
@Composable
fun VideoPlayer(
    uri: Uri,
    photo: Photo?,
    showBars: Boolean,
    isMuted: Boolean,
    onMuted: (Boolean) -> Unit,
    modifier: Modifier,
    label: String,
    onOpenWith: () -> Unit,
    onPlace: (Long) -> Unit = {},
    // While a finger holds it
    isFast: Boolean = false,
    repeats: Boolean = false,
    isCovered: Boolean = false,
    start: Long = 0,
    // Where it was stopped, and how long it is
    onLeave: (Long, Long) -> Unit = { _, _ -> },
    onEnd: () -> Unit = {},
) {
    val context = LocalContext.current
    val player = remember(uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(uri))
            setHandleAudioBecomingNoisy(true)
            playWhenReady = true
        }
    }
    var ratio by remember(uri) { mutableFloatStateOf(if (photo != null && photo.width > 0 && photo.height > 0) photo.width.toFloat() / photo.height else 1f) }
    var isPlaying by remember(uri) { mutableStateOf(true) }
    var hasFailed by remember(uri) { mutableStateOf(false) }
    var hasPicture by remember(uri) { mutableStateOf(false) }
    var hasSound by remember(uri) { mutableStateOf(false) }
    var length by remember(uri) { mutableLongStateOf(photo?.duration ?: 0) }
    var place by rememberSaveable(uri) { mutableLongStateOf(start) }
    var speed by rememberSaveable(uri) { mutableFloatStateOf(1f) }
    val ended by rememberUpdatedState(onEnd)
    val leave by rememberUpdatedState(onLeave)

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.width > 0 && size.height > 0) ratio = size.width * size.pixelWidthHeightRatio / size.height
            }

            override fun onRenderedFirstFrame() {
                hasPicture = true
            }

            // Also when another app takes the sound or the headphones are unplugged
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                isPlaying = playWhenReady
            }

            override fun onTracksChanged(tracks: Tracks) {
                hasSound = tracks.containsType(C.TRACK_TYPE_AUDIO)
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY && player.duration > 0) length = player.duration
                if (state == Player.STATE_ENDED) {
                    player.pause()
                    ended()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                hasFailed = true
            }
        }
        player.addListener(listener)
        player.seekTo(place)
        player.prepare()
        onDispose { player.release() }
    }
    LaunchedEffect(player, isMuted, hasSound) {
        player.volume = if (isMuted) 0f else 1f
        // A video that is muted or has no sound must not stop the music that is playing
        player.setAudioAttributes(Sound, hasSound && !isMuted)
    }
    LaunchedEffect(player, isCovered) { if (isCovered) player.pause() }
    LaunchedEffect(player, repeats) { player.repeatMode = if (repeats) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF }
    LaunchedEffect(player, speed, isFast) { player.setPlaybackSpeed(if (isFast) 2f else speed) }
    LaunchedEffect(player, isPlaying) {
        while (isPlaying) {
            place = player.currentPosition
            onPlace(place)
            delay(100)
        }
    }
    LifecycleStartEffect(player) {
        onStopOrDispose {
            player.pause()
            if (!hasFailed) leave(player.currentPosition, if (player.duration > 0) player.duration else length)
        }
    }

    Box(if (isPlaying && !hasFailed) Modifier.fillMaxSize().keepScreenOn() else Modifier.fillMaxSize()) {
        Box(modifier.fillMaxSize().semantics { contentDescription = label }, Alignment.Center) {
            AndroidView({ TextureView(it) }, Modifier.aspectRatio(ratio.coerceIn(0.1f, 10f)), onRelease = { player.clearVideoTextureView(it) }, update = { player.setVideoTextureView(it) })
            if (!hasPicture && photo != null) {
                AsyncImage(remember(photo.uri, photo.modified) { photo.thumb(1024) }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            }
        }
        if (isFast) {
            Box(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 72.dp).background(Color(0x99111111)).padding(horizontal = 12.dp, vertical = 6.dp)) {
                Text("2×", color = Color(0xFFE6E6E6), style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (hasFailed) {
            Box(Modifier.align(Alignment.Center).background(MaterialTheme.colorScheme.background).padding(24.dp)) {
                LineButton(stringResource(R.string.cant_play), onOpenWith)
            }
        }
        if (photo != null && showBars && !hasFailed) {
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    // Above the bar of the viewer
                    .padding(bottom = 60.dp)
                    .background(MaterialTheme.colorScheme.background)
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val togglePlay = {
                    if (isPlaying) {
                        player.pause()
                    } else {
                        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                        player.play()
                    }
                }
                IconAction(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play, stringResource(if (isPlaying) R.string.pause else R.string.play), togglePlay)
                Time(clockTime(place))
                SeekLine(
                    if (length > 0) place.toFloat() / length else 0f,
                    {
                        place = (it * length).roundToLong()
                        onPlace(place)
                        player.seekTo(place)
                    },
                    stringResource(R.string.position),
                    Modifier.weight(1f),
                    "${clockTime(place)} / ${clockTime(length)}",
                )
                Time(clockTime(length))
                Box(Modifier.clickable(role = Role.Button) { speed = Speeds[(Speeds.indexOf(speed) + 1) % Speeds.size] }.padding(horizontal = 8.dp, vertical = 16.dp)) {
                    Text(String.format(Locale.ENGLISH, "%s×", speed.toString().removeSuffix(".0")), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodySmall)
                }
                IconAction(if (isMuted) R.drawable.ic_mute else R.drawable.ic_sound, stringResource(if (isMuted) R.string.sound_on else R.string.mute), { onMuted(!isMuted) })
            }
        }
    }
}

// Stands still at one moment, for cutting
@Composable
fun FrameAt(video: Photo, at: Long) {
    val context = LocalContext.current
    val player = remember(video.uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(video.uri))
            volume = 0f
        }
    }
    DisposableEffect(player) {
        player.prepare()
        onDispose { player.release() }
    }
    LaunchedEffect(player, at) {
        // Not for every step of the finger
        delay(60)
        player.seekTo(at)
    }
    val ratio = if (video.width > 0 && video.height > 0) video.width.toFloat() / video.height else 1f
    AndroidView({ TextureView(it) }, Modifier.aspectRatio(ratio.coerceIn(0.1f, 10f)), onRelease = { player.clearVideoTextureView(it) }, update = { player.setVideoTextureView(it) })
}

@Composable
private fun Time(text: String) = Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)

// A thin line with a small square on it. value: 0 to 1; middle: the filled part starts in the middle
@Composable
fun SeekLine(value: Float, onChange: (Float) -> Unit, label: String, modifier: Modifier = Modifier, state: String? = null, middle: Boolean = false) {
    val strong = MaterialTheme.colorScheme.onSurface
    val quiet = MaterialTheme.colorScheme.outlineVariant
    val change by rememberUpdatedState(onChange)
    val at = value.coerceIn(0f, 1f)
    Box(
        modifier
            .padding(horizontal = 4.dp)
            .height(48.dp)
            .fillMaxWidth()
            .semantics {
                contentDescription = label
                if (state != null) stateDescription = state
                progressBarRangeInfo = ProgressBarRangeInfo(at, 0f..1f)
                setProgress {
                    change(it.coerceIn(0f, 1f))
                    true
                }
            }
            .pointerInput(Unit) {
                val knob = 6.dp.toPx()
                detectTapGestures { change(((it.x - knob) / (size.width - 2 * knob)).coerceIn(0f, 1f)) }
            }
            .pointerInput(Unit) {
                val knob = 6.dp.toPx()
                detectHorizontalDragGestures { event, _ ->
                    event.consume()
                    change(((event.position.x - knob) / (size.width - 2 * knob)).coerceIn(0f, 1f))
                }
            }
            .drawBehind {
                val knob = 6.dp.toPx()
                val y = size.height / 2
                val x = knob + at * (size.width - 2 * knob)
                val from = if (middle) size.width / 2 else knob
                drawLine(quiet, Offset(knob, y), Offset(size.width - knob, y), 1.dp.toPx())
                drawLine(strong, Offset(from, y), Offset(x, y), 2.dp.toPx())
                drawRect(strong, Offset(x - knob, y - knob), Size(2 * knob, 2 * knob))
            },
    )
}
