// Asks for the fingerprint, the face or the PIN of the phone before the photos are shown. It hides them from someone who
// holds the unlocked phone; it is no encryption, and other apps can still read the photos.
package gallery.app

import android.app.Activity
import android.app.Application
import android.app.KeyguardManager
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.withResumed
import gallery.app.data.Settings
import gallery.app.ui.Caps
import gallery.app.ui.LineButton

// Android's questions before a delete leave the app for a moment and must not lock it
private const val LOCK_AFTER = 60_000L

class AppLock(private val app: Application, private val settings: Settings) : Application.ActivityLifecycleCallbacks {
    private var shown = 0
    private var leftAt = 0L

    // Without a screen lock on the phone nobody could open it again
    val isPossible get() = app.getSystemService(KeyguardManager::class.java).isDeviceSecure
    val isOn get() = settings.lock

    // The hidden folders ask each time they are opened
    val asksForHidden get() = (isOn || settings.lockHidden) && isPossible

    // Not kept when Android ends the app: whoever starts it again has to unlock them again
    var isHiddenOpen by mutableStateOf(false)
        private set

    // There is something on the screen that is behind a lock
    val isPrivate get() = isOn || settings.lockHidden && isHiddenOpen

    fun openHidden() {
        isHiddenOpen = true
    }

    // Instead of unlocking: the rest of the app needs no key then
    fun closeHidden() {
        isHiddenOpen = false
        if (!isOn) isLocked = false
    }

    var isLocked by mutableStateOf(settings.lock && isPossible)
        private set

    fun turn(on: Boolean) {
        settings.lock = on
    }

    fun unlock() {
        isLocked = false
    }

    // time: since the phone was started
    fun comeBack(time: Long = SystemClock.elapsedRealtime()) {
        if (isPrivate && isPossible && leftAt > 0 && time - leftAt > LOCK_AFTER) {
            isLocked = true
        }
    }

    override fun onActivityStarted(activity: Activity) {
        if (shown++ == 0) {
            comeBack()
        }
    }

    override fun onActivityStopped(activity: Activity) {
        if (--shown == 0) {
            leftAt = SystemClock.elapsedRealtime()
        }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}

fun askForUnlock(activity: Activity, onUnlock: () -> Unit) {
    BiometricPrompt.Builder(activity)
        .setTitle(activity.getString(R.string.unlock_title))
        .setAllowedAuthenticators(Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL)
        .build()
        .authenticate(CancellationSignal(), activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = onUnlock()
        })
}

// What was open is still there after unlocking
@Composable
fun LockGate(lock: AppLock, content: @Composable () -> Unit) {
    val activity = LocalActivity.current
    val state = rememberSaveableStateHolder()
    LaunchedEffect(lock.isPrivate) {
        // The picture in the list of recent apps
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity?.setRecentsScreenshotEnabled(!lock.isPrivate)
        } else {
            activity?.window?.setFlags(if (lock.isPrivate) WindowManager.LayoutParams.FLAG_SECURE else 0, WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
    if (lock.isLocked) {
        LockScreen(lock)
    } else {
        state.SaveableStateProvider("gallery") { content() }
    }
}

@Composable
private fun LockScreen(lock: AppLock) {
    val activity = LocalActivity.current as ComponentActivity
    val ask = { askForUnlock(activity, lock::unlock) }
    LaunchedEffect(Unit) { activity.lifecycle.withResumed { ask() } }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
            Caps(stringResource(R.string.locked), color = MaterialTheme.colorScheme.onSurfaceVariant)
            LineButton(stringResource(R.string.unlock), ask, strong = true)
            if (!lock.isOn) LineButton(stringResource(R.string.close_hidden), lock::closeHidden)
        }
    }
}
