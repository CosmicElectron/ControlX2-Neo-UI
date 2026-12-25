package com.jwoglom.controlx2.presentation.pump

import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import com.jwoglom.controlx2.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import timber.log.Timber
import kotlin.coroutines.resume

/** Whether it is the owner who holds the phone. */
interface OwnerCheck {
    enum class State {
        READY,

        /** The phone has no screen lock, so there is nothing to ask for. */
        NO_SCREEN_LOCK,

        /** Android before 11 has no sheet that takes the finger as well as the screen lock. */
        NOT_ON_THIS_PHONE,
    }

    val state: State

    /**
     * Asks for the finger, the face or the screen lock, with [title] on the sheet. True only after a yes. When the coroutine is
     * cancelled the sheet goes away.
     */
    suspend fun isOwner(title: String): Boolean
}

/** Android's own sheet. It counts the tries, and it says itself what went wrong. */
internal class PhoneOwnerCheck(private val context: Context) : OwnerCheck {
    override val state: OwnerCheck.State
        get() = when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.R -> OwnerCheck.State.NOT_ON_THIS_PHONE
            context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure != true -> OwnerCheck.State.NO_SCREEN_LOCK
            else -> OwnerCheck.State.READY
        }

    override suspend fun isOwner(title: String): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && state == OwnerCheck.State.READY) ask(title) else false

    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun ask(title: String): Boolean = suspendCancellableCoroutine { answer ->
        val sheet = CancellationSignal()
        answer.invokeOnCancellation { sheet.cancel() }
        try {
            BiometricPrompt.Builder(context)
                .setTitle(title)
                .setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL)
                // A face alone, seen in passing, is not a yes.
                .setConfirmationRequired(true)
                .build()
                .authenticate(sheet, context.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = say(true)

                    /** The sheet is gone: closed, too many tries, or something else came in front. One wrong finger does not end it. */
                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                        Timber.i("owner check ended without a yes: %d %s", errorCode, errString)
                        say(false)
                    }

                    private fun say(yes: Boolean) {
                        if (answer.isActive) answer.resume(yes)
                    }
                })
        } catch (e: RuntimeException) {
            Timber.e(e, "the owner check cannot be shown")
            if (answer.isActive) answer.resume(false)
        }
    }
}

/** The words, the same in Settings and on the bolus page. */
internal object OwnerText {
    const val TITLE = "Fingerprint before a bolus"
    const val HOW = "Or your screen lock. Asked right after \"Deliver\"."
    const val NO_LOCK = "Set a screen lock on your phone first"
    const val NO_LOCK_ON_PAGE = "Or switch off \"$TITLE\" in Settings. Nothing was sent."

    /** On the sheet when it is switched off. */
    const val SWITCH_OFF = "Switch off the fingerprint"
}

/** For tests and pictures: another way to ask than the sheet of the phone. */
val LocalOwnerCheck = staticCompositionLocalOf<OwnerCheck?> { null }

@Composable
internal fun rememberOwnerCheck(): OwnerCheck {
    val context = LocalContext.current
    return LocalOwnerCheck.current ?: remember(context) { PhoneOwnerCheck(context) }
}

/** Whom to ask before a bolus of this phone. Null while the owner has not asked for it. */
@Composable
internal fun rememberBolusOwnerCheck(): OwnerCheck? {
    val check = rememberOwnerCheck()
    return check.takeIf { Prefs(LocalContext.current).ownerCheckBeforeBolus() && it.state != OwnerCheck.State.NOT_ON_THIS_PHONE }
}

/** One sheet at a time, for one thing. What it was asked for happens only after a yes, and at most once. */
@Stable
internal class OwnerQuestion(private val scope: CoroutineScope) {
    private var job: Job? = null

    var isOpen by mutableStateOf(false)
        private set

    /** It could not even be asked, because the phone has no screen lock any more. */
    var lacksLock by mutableStateOf(false)
        private set

    /** @param check null: nobody is to be asked, so it happens at once */
    fun ask(check: OwnerCheck?, title: String, onYes: () -> Unit) {
        if (isOpen) return
        if (check == null) return onYes()
        lacksLock = check.state == OwnerCheck.State.NO_SCREEN_LOCK
        if (lacksLock) return
        isOpen = true
        job = scope.launch { if (check.isOwner(title)) onYes() }.also { it.invokeOnCompletion { isOpen = false } }
    }

    /** What it was asked for no longer stands, or nobody looks at it any more. */
    fun close() {
        lacksLock = false
        if (isOpen) takenAway++
        job?.cancel()
    }

    companion object {
        /** How often a sheet was taken away before anybody answered. A button that gives insulin and lay under it is new again then, on whatever page it is. */
        var takenAway by mutableIntStateOf(0)
            private set
    }
}
