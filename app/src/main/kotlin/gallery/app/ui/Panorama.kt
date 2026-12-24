// Looks around in a 360° photo, by finger or by turning the phone
package gallery.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import gallery.app.R
import gallery.app.data.Photo
import gallery.app.data.readBitmap
import gallery.app.panorama.PanoramaGLSurfaceView
import gallery.app.panorama.PanoramaGLSurfaceView.Projection
import java.io.IOException
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Every phone can show at least that much on a ball
private const val LONGEST = 4096

@Composable
fun PanoramaScreen(photo: Photo, onClose: () -> Unit) {
    val context = LocalContext.current
    val view = remember { PanoramaGLSurfaceView(context) }
    var follows by rememberSaveable { mutableStateOf(false) }
    val sensors = remember { context.getSystemService(Context.SENSOR_SERVICE) as SensorManager }
    val sensor = remember { sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) }
    val image by produceState<Bitmap?>(null, photo.uri) {
        value = withContext(Dispatchers.IO) {
            try {
                readBitmap(context, photo.uri, LONGEST, mutable = true)
            } catch (e: IOException) {
                Log.w("Gallery", "Can't show it as 360°", e)
                null
            } catch (e: RuntimeException) {
                Log.w("Gallery", "Can't show it as 360°", e)
                null
            }
        }
        if (value == null) onClose()
    }
    BackHandler(onBack = onClose)
    LaunchedEffect(image) {
        image?.let { view.setBitmap(it, if (it.width >= it.height * 1.9f) Projection.SPHERE else Projection.CYLINDER) }
    }
    LifecycleResumeEffect(view) {
        view.onResume()
        onPauseOrDispose { view.onPause() }
    }
    if (follows && sensor != null) {
        LifecycleResumeEffect(sensor) {
            val listener = Follower(view)
            sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
            onPauseOrDispose { sensors.unregisterListener(listener) }
        }
    }
    val label = stringResource(R.string.photo_label, photo.name)
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        AndroidView({ view }, Modifier.fillMaxSize().semantics { contentDescription = label })
        Box(Modifier.statusBarsPadding().padding(6.dp).background(MaterialTheme.colorScheme.background)) {
            IconAction(R.drawable.ic_back, stringResource(R.string.back), onClose)
        }
        if (sensor != null) {
            Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(24.dp).background(MaterialTheme.colorScheme.background)) {
                LineButton(stringResource(if (follows) R.string.look_by_finger else R.string.look_by_phone), { follows = !follows })
            }
        }
    }
}

private class Follower(private val view: PanoramaGLSurfaceView) : SensorEventListener {
    private val rotation = FloatArray(9)
    private val angles = FloatArray(3)
    private var lastYaw: Float? = null
    private var lastPitch = 0f

    override fun onSensorChanged(event: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(rotation, event.values)
        SensorManager.getOrientation(rotation, angles)
        val yaw = Math.toDegrees(angles[0].toDouble()).toFloat()
        val pitch = Math.toDegrees(angles[1].toDouble()).toFloat()
        lastYaw?.let { last ->
            var turn = yaw - last
            if (turn > 180) turn -= 360
            if (turn < -180) turn += 360
            // A jump is an error of the sensor
            if (abs(turn) < 40 && abs(pitch - lastPitch) < 40) view.addRotation(turn, pitch - lastPitch)
        }
        lastYaw = yaw
        lastPitch = pitch
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
