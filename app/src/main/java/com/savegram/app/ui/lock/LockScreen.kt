package com.savegram.app.ui.lock

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.savegram.app.R
import com.savegram.app.ui.common.BarSymbols
import com.savegram.app.ui.common.LocalCurtain
import com.savegram.app.ui.common.MainButton
import com.savegram.app.ui.common.colorField
import com.savegram.app.ui.theme.fieldOf
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.launch

/** Whether the app waits for its owner. Only counts for those who have turned the lock on. */
@Singleton
class AppLock @Inject constructor(@ApplicationContext context: Context) {
    private val keyguard = context.getSystemService(KeyguardManager::class.java)
    private var leftAt = 0L

    var shut by mutableStateOf(true)
        private set

    /** The phone itself has a PIN, a pattern or a password. Without one there is nothing to ask for. */
    val possible get() = keyguard.isDeviceSecure

    fun left() {
        leftAt = SystemClock.elapsedRealtime()
    }

    fun back() {
        shut = possible && (shut || SystemClock.elapsedRealtime() - leftAt >= STAYS_OPEN_MS)
    }

    fun open() {
        shut = false
    }

    companion object {
        /** Long enough to copy a link in another app or to choose a file. */
        const val STAYS_OPEN_MS = 60_000L
    }
}

/** Lets Android ask for the fingerprint or the lock of the phone. This app only learns whether it was right. */
@Composable
fun rememberOwnerCheck(onEnd: (Boolean) -> Unit): () -> Unit {
    val end by rememberUpdatedState(onEnd)
    val activity = LocalActivity.current
    val context = LocalContext.current
    val title = stringResource(R.string.lock_ask)
    val screen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { end(it.resultCode == Activity.RESULT_OK) }
    return {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            activity?.ask(title) { end(it) }
        } else {
            // Before Android 11 the prompt cannot fall back to the PIN by itself; this screen of Android's takes both.
            @Suppress("DEPRECATION")
            val ask = context.getSystemService(KeyguardManager::class.java).createConfirmDeviceCredentialIntent(title, null)
            if (ask == null) end(false) else screen.launch(ask)
        }
    }
}

@RequiresApi(Build.VERSION_CODES.R)
private fun Activity.ask(title: String, onEnd: (Boolean) -> Unit) = BiometricPrompt.Builder(this)
    .setTitle(title).setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL).build()
    .authenticate(CancellationSignal(), mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onEnd(true)
        override fun onAuthenticationError(code: Int, message: CharSequence) = onEnd(false)
    })

/** Takes the place of the app until its owner is there. */
@Composable
fun LockScreen(open: Boolean, onOpen: () -> Unit) {
    val curtain = LocalCurtain.current
    val scope = rememberCoroutineScope()
    var asking by remember { mutableStateOf(false) }
    val check = rememberOwnerCheck {
        asking = false
        if (it) onOpen()
    }
    fun ask() {
        asking = true
        check()
    }
    LifecycleStartEffect(Unit) {
        // Android's own screen covers the app: whoever cancels it comes back here and must not be asked again at once.
        val job = if (asking || open) null else scope.launch {
            curtain.opened()
            ask()
        }
        onStopOrDispose { job?.cancel() }
    }
    BarSymbols(top = false, bottom = false)
    val field = fieldOf(null)
    Column(
        Modifier.fillMaxSize().colorField(field, caught = open, place = 0.5f).safeDrawingPadding().padding(24.dp),
        Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.lock_title), Modifier.fillMaxWidth(0.8f), Color.White, style = MaterialTheme.typography.displaySmall)
        Text(stringResource(R.string.lock_text), color = Color.White.copy(alpha = 0.88f), style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.weight(1f))
        MainButton(stringResource(R.string.lock_open), Icons.Default.Fingerprint, ::ask, color = Color.White, onColor = field.base)
    }
}
