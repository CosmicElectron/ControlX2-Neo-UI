package com.jwoglom.controlx2.presentation.ui.components

import android.app.Activity
import android.app.RemoteInput
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.wear.input.RemoteInputIntentHelper
import timber.log.Timber

/**
 * Returns a launcher that opens the Wear system text-input UI. When the user
 * confirms, [onResult] is invoked with the trimmed string; on cancel it is
 * invoked with `null`.
 *
 * For free text that the watch has no pad for: the Nightscout address and
 * secret, and the CGM codes. The system input shows the phone's keyboard, or
 * takes the words by voice. The 6-digit pairing code has a number pad of its
 * own (`ui/setup/CodePad`).
 *
 * Note: `androidx.wear:wear-input:1.2.0-alpha02` doesn't expose
 * `putInputTypeExtra`, so we can't constrain the input to URI/password here.
 * The caller still gets a free-form text field.
 */
@Composable
fun rememberRemoteTextInputLauncher(
    label: String,
    onResult: (String?) -> Unit,
): () -> Unit {
    val key = remember(label) { "remote_input_${label.hashCode()}" }
    val launcher: ActivityResultLauncher<android.content.Intent> =
        rememberLauncherForActivityResult(StartActivityForResult()) { result ->
            if (result.resultCode != Activity.RESULT_OK) {
                onResult(null)
                return@rememberLauncherForActivityResult
            }
            val value = result.data?.let { RemoteInput.getResultsFromIntent(it) }
                ?.getCharSequence(key)
                ?.toString()
                ?.trim()
            onResult(value)
        }

    return {
        val remoteInput = RemoteInput.Builder(key).setLabel(label).build()
        val intent = RemoteInputIntentHelper.createActionRemoteInputIntent()
        RemoteInputIntentHelper.putRemoteInputsExtra(intent, listOf(remoteInput))
        try {
            launcher.launch(intent)
        } catch (e: Exception) {
            Timber.e(e, "rememberRemoteTextInputLauncher: failed to launch RemoteInputIntent")
            onResult(null)
        }
    }
}
