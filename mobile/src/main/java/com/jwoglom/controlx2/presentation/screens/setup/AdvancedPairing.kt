package com.jwoglom.controlx2.presentation.screens.setup

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxCard
import com.jwoglom.controlx2.presentation.design.CxPage
import com.jwoglom.controlx2.presentation.design.CxTextField
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.shared.util.triggerAppReload
import com.jwoglom.pumpx2.pump.PumpState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONException
import org.json.JSONObject
import timber.log.Timber

/** What pumpX2 reads, in the order it reads them. It writes each one at once, so a missing one would leave half a pairing. */
private val pairingParts = listOf("pairingCode", "jpakeDerivedSecret", "jpakeServerNonce", "savedBluetoothMAC", "pumpAPIVersion")

/** Why this text cannot be brought in as a pairing. Null when it is whole. */
internal fun pairingProblem(text: String): String? {
    if (text.isBlank()) return "Paste a pairing first."
    val json = try {
        JSONObject(text)
    } catch (e: JSONException) {
        return "This is not a pairing copied from ControlX2."
    }
    val missing = pairingParts.filterNot(json::has)
    return if (missing.isEmpty()) null
    else "This pairing is not whole, so nothing was changed. Missing: ${missing.joinToString(", ")}."
}

/** Copies text that belongs to nobody else: Android then keeps it out of its clipboard preview. */
private fun copySecret(context: Context, label: String, text: String) {
    val clip = ClipData.newPlainText(label, text)
    clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
}

internal fun clipboardText(context: Context): String? =
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
        ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()

/** Takes a pairing to another phone, or brings one in. For people who know what they do. */
@Composable
internal fun AdvancedPairing(onClose: () -> Unit) {
    val context = LocalContext.current
    var text by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var copied by remember { mutableStateOf<String?>(null) }
    var restarting by remember { mutableStateOf(false) }
    BackHandler(onBack = onClose)

    CxPage(
        title = "Advanced pairing",
        onBack = onClose,
        closes = true,
        innerPadding = WindowInsets.navigationBars.asPaddingValues(),
        showsLink = false,
    ) {
        item("head") {
            Headline("Move a pairing between phones", "Most people never need this. It saves pairing again when you change phones or install the app anew.")
        }
        item("warning") {
            CxBanner(
                "Keep it to yourself",
                text = "The copied text holds the keys to your pump. Whoever has it can talk to the pump as this phone does.",
                tone = CxTone.WARNING,
            )
        }
        item("copy") {
            CxCard {
                Text("Copy this phone's pairing", style = MaterialTheme.typography.titleMedium)
                Text(
                    copied ?: "Puts it on the clipboard as text.",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (copied == null) Cx.colors.textMuted else Cx.colors.textSecondary,
                )
                Spacer(Modifier.height(14.dp))
                CxButton(
                    "Copy",
                    onClick = {
                        copied = try {
                            if (PumpState.getPairingCode(context).isNullOrBlank()) {
                                "This phone is not paired with a pump, so there is nothing to copy."
                            } else {
                                copySecret(context, "ControlX2 pairing", PumpState.exportState(context))
                                "Copied. Paste it on the other phone, then delete it wherever you left it."
                            }
                        } catch (e: Exception) {
                            Timber.w(e, "cannot export the pairing")
                            "The pairing could not be read."
                        }
                    },
                    style = CxButtonStyle.TONAL,
                    icon = Icons.Rounded.ContentCopy,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        item("bring") {
            CxCard {
                Text("Bring a pairing in", style = MaterialTheme.typography.titleMedium)
                Text(
                    "It replaces the pairing on this phone. The app then restarts. Go through the steps again with the same pump: the code is filled in.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Cx.colors.textMuted,
                )
                Spacer(Modifier.height(12.dp))
                CxTextField(
                    label = "Pairing",
                    value = text,
                    onValueChange = {
                        text = it
                        problem = null
                    },
                    singleLine = false,
                    isError = problem != null,
                    hint = problem,
                    enabled = !restarting,
                    modifier = Modifier.heightIn(min = 96.dp, max = 180.dp),
                )
                Spacer(Modifier.height(10.dp))
                CxButton(
                    "Paste",
                    onClick = {
                        val pasted = clipboardText(context)
                        if (pasted.isNullOrBlank()) problem = "There is no text on the clipboard."
                        else {
                            text = pasted
                            problem = pairingProblem(pasted)
                        }
                    },
                    style = CxButtonStyle.TONAL,
                    enabled = !restarting,
                    icon = Icons.Rounded.ContentPaste,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                CxButton(
                    if (restarting) "The app restarts" else "Use this pairing and restart",
                    onClick = {
                        problem = pairingProblem(text)
                        if (problem == null) try {
                            PumpState.importState(context, text)
                            restarting = true
                            afterSaving.launch {
                                delay(1000)
                                triggerAppReload(context)
                            }
                        } catch (e: Exception) {
                            Timber.w(e, "cannot import the pairing")
                            problem = "This pairing could not be read."
                        }
                    },
                    enabled = !restarting && text.isNotBlank(),
                    busy = restarting,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
