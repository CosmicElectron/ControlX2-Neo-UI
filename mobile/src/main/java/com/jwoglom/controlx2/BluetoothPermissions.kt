package com.jwoglom.controlx2

import android.Manifest
import android.os.Build

/** What Android has to allow before the app can look for the pump and talk to it. */
object BluetoothPermissions {
    /**
     * From Android 12 on, "Nearby devices" is all it takes: the manifest promises that a search is never used to find out
     * where the phone is (`neverForLocation`), and so Android wants no location permission for it.
     */
    fun required(sdkInt: Int, targetSdkVersion: Int): Array<String> =
        if (sdkInt >= Build.VERSION_CODES.S && targetSdkVersion >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
            )
        } else {
            // Pre-S: BLUETOOTH_SCAN doesn't exist; BLE scan requires fine
            // location at runtime (coarse alone fails on API <= 30 with
            // SecurityException from BluetoothLeScanner.startScan).
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
            )
        }
}
