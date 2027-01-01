package com.jwoglom.controlx2.testutil

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.net.Uri
import android.os.Looper
import com.jwoglom.controlx2.pump.TandemApp
import org.robolectric.Shadows.shadowOf

/** Tandem's own app on the pretended phone. */
class PretendedTandemApp(private val context: Context, private val id: String = TandemApp.TSLIM, private val name: String = "t:connect") {
    private fun put(isStopped: Boolean = false, isOn: Boolean = true) = shadowOf(context.packageManager).installPackage(
        PackageInfo().apply {
            packageName = id
            applicationInfo = ApplicationInfo().apply {
                packageName = id
                nonLocalizedLabel = this@PretendedTandemApp.name
                enabled = isOn
                flags = if (isStopped) ApplicationInfo.FLAG_STOPPED else 0
            }
        },
    )

    fun isThere() = put()
    fun isStopped() = put(isStopped = true)
    fun isSwitchedOff() = put(isOn = false)
    fun isRemoved() = shadowOf(context.packageManager).removePackage(id)

    /** As Android says it. */
    fun tells(action: String = Intent.ACTION_PACKAGE_RESTARTED, of: String = id) {
        context.sendBroadcast(Intent(action, Uri.fromParts("package", of, null)))
        shadowOf(Looper.getMainLooper()).idle()
    }
}
