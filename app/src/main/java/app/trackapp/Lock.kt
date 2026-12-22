package app.trackapp

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.compose.LifecycleStartEffect

/** Optional lock with the phone's own fingerprint, face or PIN. It hides the screens; it does not encrypt files. */
object Lock {
    private const val GRACE = 60_000L // long enough for the photo picker or a quick look elsewhere

    private fun prefs(context: Context) = context.getSharedPreferences("lock", Context.MODE_PRIVATE)
    fun isOn(context: Context) = prefs(context).getBoolean("on", false)

    /** Without a screen lock on the phone there is nothing to unlock with, so the app must not lock its owner out. */
    fun canLock(context: Context) = context.getSystemService(KeyguardManager::class.java).isDeviceSecure

    /** True after the process starts and until the user proves who they are. */
    var locked by mutableStateOf(true)
    private var leftAt = 0L

    fun onLeave() { leftAt = SystemClock.elapsedRealtime() }
    fun onReturn(context: Context) {
        if (!isOn(context) || !canLock(context)) locked = false
        else if (SystemClock.elapsedRealtime() - leftAt > GRACE) locked = true
    }

    fun set(activity: Activity, on: Boolean) {
        prefs(activity).edit { putBoolean("on", on) }
        hideInRecents(activity)
    }

    fun hideInRecents(activity: Activity) {
        val on = isOn(activity)
        if (Build.VERSION.SDK_INT >= 33) activity.setRecentsScreenshotEnabled(!on)
        else activity.window.setFlags(if (on) FLAG_SECURE else 0, FLAG_SECURE)
    }

    fun ask(activity: Activity, onOk: () -> Unit) {
        val prompt = BiometricPrompt.Builder(activity).setTitle("Unlock Bani").apply {
            if (Build.VERSION.SDK_INT >= 30) setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
            else @Suppress("DEPRECATION") setDeviceCredentialAllowed(true)
        }.build()
        prompt.authenticate(CancellationSignal(), activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onOk()
        })
    }
}

/** Shows [content] only while unlocked. Its place in the app is kept, so unlocking returns to the same screen. */
@Composable
fun Locked(content: @Composable () -> Unit) {
    val activity = LocalActivity.current ?: return
    LifecycleStartEffect(Unit) {
        Lock.onReturn(activity)
        Lock.hideInRecents(activity)
        onStopOrDispose { Lock.onLeave() }
    }
    val places = rememberSaveableStateHolder()
    if (!Lock.locked) places.SaveableStateProvider("app", content)
    else if (Lock.isOn(activity) && Lock.canLock(activity)) {
        fun unlock() = Lock.ask(activity) { Lock.locked = false }
        LaunchedEffect(Unit) { unlock() }
        Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.spacedBy(20.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            Text("Bani is locked", style = MaterialTheme.typography.headlineLarge)
            GameButton("Unlock", ::unlock, Modifier.fillMaxWidth())
        }
    }
}

@Composable
fun LockSwitch() {
    val activity = LocalActivity.current ?: return
    var on by remember { mutableStateOf(Lock.isOn(activity)) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(on, role = Role.Switch) { want ->
            if (!Lock.canLock(activity)) Toast.makeText(activity, "Set a screen lock in Android settings first", Toast.LENGTH_LONG).show()
            // Asked both ways: nobody else should be able to switch it off, and it must work before it is on.
            else Lock.ask(activity) { on = want; Lock.set(activity, want) }
        },
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Lock the app", style = MaterialTheme.typography.titleMedium)
            Text("Asks for your fingerprint, face or PIN. For all journeys.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(on, onCheckedChange = null)
    }
}
