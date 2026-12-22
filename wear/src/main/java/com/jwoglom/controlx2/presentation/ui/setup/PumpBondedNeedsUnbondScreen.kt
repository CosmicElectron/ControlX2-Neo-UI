package com.jwoglom.controlx2.presentation.ui.setup

import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material.Text
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.MainActivity
import com.jwoglom.controlx2.WearPrefs
import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.design.WxBadge
import com.jwoglom.controlx2.presentation.design.WxEdgeButton
import com.jwoglom.controlx2.presentation.design.WxEdgeButtonHeight
import com.jwoglom.controlx2.presentation.design.WxStill
import com.jwoglom.controlx2.presentation.design.WxTextButton
import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.design.WxType
import com.jwoglom.controlx2.shared.util.prettyPumpName
import timber.log.Timber

/** True while Android's own list of paired devices still has this address. False when it cannot be read. */
internal fun isBondedInAndroid(context: Context, address: String?): Boolean {
    if (address.isNullOrBlank()) return false
    return try {
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter?.bondedDevices
            ?.any { it.address.equals(address, ignoreCase = true) } == true
    } catch (e: SecurityException) {
        Timber.w(e, "cannot read the paired devices")
        false
    }
}

/**
 * Shown when the pump is still paired in Android's Bluetooth stack and the automatic unpairing failed: only the user can
 * remove it there. "I removed it" looks at Android's list first, and only then restarts the pump link, as the phone does.
 */
@Composable
fun PumpBondedNeedsUnbondScreen() {
    val context = LocalContext.current
    val deviceName by LocalDataStore.current.setupDeviceName.observeAsState()
    var stillThere by remember { mutableStateOf(false) }
    var noSettings by remember { mutableStateOf(false) }
    BondedContent(
        pumpName = deviceName?.takeIf { it.isNotBlank() }?.let(::prettyPumpName),
        stillThere = stillThere,
        noSettings = noSettings,
        onOpenSettings = {
            try {
                context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
                noSettings = false
            } catch (_: Exception) {
                // On some Wear devices the intent does not resolve. The page then says where else to look.
                noSettings = true
            }
        },
        onRetry = {
            stillThere = isBondedInAndroid(context, WearPrefs(context).pumpFinderPumpMac())
            if (!stillThere) (context as? MainActivity)?.forceReloadService()
        },
    )
}

@Composable
internal fun BondedContent(pumpName: String?, stillThere: Boolean, noSettings: Boolean, onOpenSettings: () -> Unit, onRetry: () -> Unit) {
    val c = Wx.colors
    Box(Modifier.fillMaxSize()) {
        WxStill(
            bottomSpace = WxEdgeButtonHeight + 4.dp,
            bottom = { WxEdgeButton(BondedText.OPEN, onOpenSettings, Modifier.align(Alignment.BottomCenter)) },
        ) {
            WxBadge(Icons.Rounded.Bluetooth, WxTone.WARNING)
            Spacer(Modifier.height(8.dp))
            Text(BondedText.TITLE, style = WxType.Title, color = c.text, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(3.dp))
            Text(BondedText.line(pumpName), style = WxType.Body, color = c.textSecondary, textAlign = TextAlign.Center)
            if (noSettings) {
                Spacer(Modifier.height(6.dp))
                Text(BondedText.NO_SETTINGS, style = WxType.Note, color = WxTone.WARNING.strong, textAlign = TextAlign.Center)
            }
            if (stillThere) {
                Spacer(Modifier.height(6.dp))
                Text(BondedText.STILL_THERE_TITLE, style = WxType.Label, color = WxTone.WARNING.strong, textAlign = TextAlign.Center)
                Text(BondedText.STILL_THERE_LINE, style = WxType.Note, color = c.textSecondary, textAlign = TextAlign.Center)
            }
            WxTextButton(BondedText.RETRY, onRetry)
        }
    }
}
