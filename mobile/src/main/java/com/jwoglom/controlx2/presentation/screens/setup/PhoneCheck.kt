package com.jwoglom.controlx2.presentation.screens.setup

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.jwoglom.controlx2.BluetoothPermissions
import com.jwoglom.controlx2.pump.TandemApp
import com.jwoglom.controlx2.pump.TandemAppReceiver
import timber.log.Timber

private fun Context.allows(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

/** Reads what Android allows. A phone that cannot tell is taken as fine: this must never lock anyone out. */
internal fun readPhoneState(context: Context): PhoneState {
    val required = BluetoothPermissions.required(Build.VERSION.SDK_INT, context.applicationInfo.targetSdkVersion)
    val location = setOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
    val (locationNeeded, nearbyNeeded) = required.partition { it in location }
    val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
    return PhoneState(
        nearbyAllowed = nearbyNeeded.all(context::allows),
        locationNeeded = locationNeeded.isNotEmpty(),
        locationAllowed = locationNeeded.all(context::allows),
        locationOn = locationNeeded.isEmpty() ||
            (context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager)?.let(LocationManagerCompat::isLocationEnabled) ?: true,
        // Before Android 13 there is no permission for them, only the switch in Android's settings.
        notificationsAllowed = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) NotificationManagerCompat.from(context).areNotificationsEnabled()
            else context.allows(Manifest.permission.POST_NOTIFICATIONS),
        bluetoothOn = adapter?.isEnabled ?: true,
        tandemApps = TandemApp.allInTheWay(context),
    )
}

/** For pictures: another phone than the one they are taken on. */
internal val LocalPhoneState = staticCompositionLocalOf<PhoneState?> { null }

/** [readPhoneState], read again whenever the user comes back from a system page, when Bluetooth is switched, and when Tandem's app is stopped. */
@Composable
internal fun rememberPhoneState(): PhoneState {
    LocalPhoneState.current?.let { return it }
    if (LocalInspectionMode.current) return PhoneState()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var state by remember { mutableStateOf(readPhoneState(context)) }

    DisposableEffect(lifecycle) {
        val onResume = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) state = readPhoneState(context)
        }
        val onBluetooth = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                state = readPhoneState(context)
            }
        }
        lifecycle.addObserver(onResume)
        // A system broadcast. Other apps cannot send it.
        ContextCompat.registerReceiver(
            context, onBluetooth, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED,
        )
        val onTandemApp = TandemAppReceiver { state = readPhoneState(context) }
        onTandemApp.listen(context)
        onDispose {
            lifecycle.removeObserver(onResume)
            context.unregisterReceiver(onBluetooth)
            onTandemApp.stop()
        }
    }
    return state
}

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

/** Android's switch for location as a whole. Before Android 12 a Bluetooth search finds nothing while it is off. */
internal fun openLocationSettings(context: Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, "Android has no settings page for location", Toast.LENGTH_LONG).show()
    }
}

/** Android's switch for the notifications of this app. */
internal fun openNotificationSettings(context: Context) {
    try {
        context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (e: ActivityNotFoundException) {
        openAppSettings(context)
    }
}

/** This app's page in Android's settings: permissions, force stop, storage. */
internal fun openAppSettings(context: Context) {
    try {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, "Android has no settings page for this app", Toast.LENGTH_LONG).show()
    }
}
