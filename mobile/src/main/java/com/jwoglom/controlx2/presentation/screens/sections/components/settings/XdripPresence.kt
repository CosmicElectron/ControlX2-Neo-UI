package com.jwoglom.controlx2.presentation.screens.sections.components.settings

import android.content.Context
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.jwoglom.controlx2.sync.xdrip.XdripBroadcastSender
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/** Whether xDrip+ is on this phone. The manifest has the `<queries>` entry that lets Android answer. */
fun xdripPresence(context: Context): XdripPresence = try {
    context.packageManager.getPackageInfo(XDRIP_PACKAGE, 0)
    XdripPresence.INSTALLED
} catch (e: PackageManager.NameNotFoundException) {
    XdripPresence.NOT_INSTALLED
}

/** The answer, checked again each time the page comes back to the front (after installing it, say). */
@Composable
fun rememberXdripPresence(): XdripPresence {
    val context = LocalContext.current
    var presence by remember { mutableStateOf(xdripPresence(context)) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) presence = xdripPresence(context) }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return presence
}

/** The reading the test sends, as xDrip+ sees it. A real-looking one: xDrip+ cannot tell it from a sensor's. */
const val TEST_MGDL = 123
const val TEST_MMOL_TEXT = "6.8 mmol/L"

/**
 * Sends one glucose reading and one status line to xDrip+ so the link can be tried.
 * @return the words to tell the user
 */
fun sendXdripTest(context: Context, now: Instant = Instant.now()): String {
    if (xdripPresence(context) != XdripPresence.INSTALLED) return "xDrip+ is not installed on this phone, so nothing was sent."
    val sender = XdripBroadcastSender(context)
    val sgv = sender.sendSgv(
        JSONArray().put(
            JSONObject().apply {
                put("mgdl", TEST_MGDL)
                put("mills", now.toEpochMilli())
                put("direction", "Flat")
            }
        ).toString()
    )
    val line = sender.sendExternalStatusline("ControlX2 test statusline @ $now")
    return "Sent to xDrip+: reading ${if (sgv) "yes" else "skipped"}, status line ${if (line) "yes" else "skipped"}. " +
        "This only says it was handed to Android. Look in xDrip+ to see if it arrived."
}

fun toastWords(context: Context, words: String) = Toast.makeText(context, words, Toast.LENGTH_LONG).show()
