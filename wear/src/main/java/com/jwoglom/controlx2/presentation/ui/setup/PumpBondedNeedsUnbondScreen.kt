package com.jwoglom.controlx2.presentation.ui.setup

import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material.Text
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.MainActivity
import com.jwoglom.controlx2.WearPrefs
import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.design.WxList
import com.jwoglom.controlx2.presentation.design.WxRow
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
    WxList(title = BondedText.TITLE) {
        item {
            Text(
                BondedText.line(pumpName), style = WxType.Body, color = Wx.colors.textSecondary, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp),
            )
        }
        if (noSettings) item { WxRow(BondedText.NO_SETTINGS_TITLE, icon = Icons.Rounded.ErrorOutline, note = BondedText.NO_SETTINGS, tone = WxTone.WARNING) }
        if (stillThere) item { WxRow(BondedText.STILL_THERE_TITLE, icon = Icons.Rounded.ErrorOutline, note = BondedText.STILL_THERE_LINE, tone = WxTone.WARNING) }
        item { WxRow(BondedText.OPEN, icon = Icons.Rounded.Bluetooth, note = BondedText.OPEN_NOTE, tone = WxTone.ACCENT, onClick = onOpenSettings) }
        item { WxRow(BondedText.RETRY, icon = Icons.Rounded.Check, note = BondedText.RETRY_NOTE, onClick = onRetry) }
    }
}
