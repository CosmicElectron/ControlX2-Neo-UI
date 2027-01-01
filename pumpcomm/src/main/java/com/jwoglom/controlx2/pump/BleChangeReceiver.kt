package com.jwoglom.controlx2.pump

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.IntentCompat
import timber.log.Timber

enum class BondState(val id: Int) {
    NOT_BONDED(10),
    BONDING(11),
    BONDED(12),
    ;
    companion object {
        private val map = BondState.values().associateBy(BondState::id)
        fun fromId(type: Int) = map[type]
    }
}

/**
 * Hears when Bluetooth is switched off and on, and when this phone has a link to a device, whichever app asked for it. A service listens from [listen] to [stop], and never longer than it
 * lives.
 */
class BleChangeReceiver(private val onBluetooth: (isOn: Boolean) -> Unit, private val onReached: (address: String) -> Unit) : BroadcastReceiver() {
    private var listensIn: Context? = null

    fun listen(context: Context) {
        if (listensIn != null) return
        context.registerReceiver(this, IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
        })
        listensIn = context
    }

    fun stop() {
        listensIn?.unregisterReceiver(this)
        listensIn = null
    }

    override fun onReceive(context: Context?, intent: Intent?) {
        when (intent?.action) {
            BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                val bondState = BondState.fromId(intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, Int.MIN_VALUE))
                Timber.i("BleChangeReceiver BOND_STATE_CHANGED: $bondState")
            }
            BluetoothDevice.ACTION_ACL_CONNECTED -> IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)?.address?.let(onReached)
            BluetoothAdapter.ACTION_STATE_CHANGED -> when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, Int.MIN_VALUE)) {
                BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> {
                    Timber.i("BleChangeReceiver STATE_CHANGED: off")
                    onBluetooth(false)
                }
                BluetoothAdapter.STATE_ON -> {
                    Timber.i("BleChangeReceiver STATE_CHANGED: on")
                    onBluetooth(true)
                }
            }
        }
    }
}
