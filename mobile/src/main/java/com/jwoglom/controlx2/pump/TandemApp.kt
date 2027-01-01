package com.jwoglom.controlx2.pump

import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PatternMatcher
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.ContextCompat
import timber.log.Timber

/**
 * An app of Tandem's that talks to a pump, as it stands on this phone. A pump takes one app at a time, and Android starts Tandem's with the phone. Then this app gets through for a moment now
 * and then, or not at all.
 *
 * Whether it really holds the pump is not known, so the words are "may be". No app can stop another one. This one can name it, and open the page in Android's settings where that is done.
 *
 * @param name what Android calls it. Tandem has changed the name before, and the page in the settings is headed with it.
 */
internal data class TandemApp(val id: String, val name: String, val isForMobi: Boolean) {
    /** In a sentence. Where the app is named after the pump, as "Tandem Mobi" is, it has to be plain which of the two is meant. */
    val called: String get() = when {
        name.endsWith("app", ignoreCase = true) -> "The $name"
        "t:slim" in name || "Mobi" in name -> "The $name app"
        else -> name
    }

    /** Its page in Android's settings, where "Force stop" is. */
    fun openPage(context: Context) {
        try {
            context.startActivity(pageOf(id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, "Android has no settings page for $name", Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        const val TSLIM = "com.tandemdiabetes.tconnect"
        const val MOBI = "com.tandemdiabetes.mobi"

        internal fun pageOf(id: String) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", id, null))

        /** The one for this pump, if it can be in the way. */
        fun inTheWay(context: Context, isMobi: Boolean): TandemApp? = allInTheWay(context).firstOrNull { it.isForMobi == isMobi }

        /**
         * Installed, switched on and not stopped. An app that was stopped stays so until somebody opens it, also when the phone is started again. Running or not says nothing: Android ends and
         * starts it as it likes.
         */
        fun allInTheWay(context: Context): List<TandemApp> = listOf(TSLIM, MOBI).mapNotNull { id ->
            try {
                val info = context.packageManager.getApplicationInfo(id, 0)
                val isOff = !info.enabled || info.flags and ApplicationInfo.FLAG_STOPPED != 0
                if (isOff) null else TandemApp(id, info.loadLabel(context.packageManager).toString(), isForMobi = id == MOBI)
            } catch (e: PackageManager.NameNotFoundException) {
                null
            } catch (e: RuntimeException) {
                Timber.w(e, "cannot look for %s", id)
                null
            }
        }
    }
}

/**
 * Hears when one of Tandem's apps is stopped, switched off or on, or removed. From [listen] to [stop], and never longer than whoever listens lives.
 *
 * @param onChange whether that app has let go of the pump. Android says "changed" as well when an app switches a part of itself, and "removed" when it is brought up to date.
 */
internal class TandemAppReceiver(private val onChange: (hasLetGo: Boolean) -> Unit) : BroadcastReceiver() {
    private var listensIn: Context? = null

    fun listen(context: Context) {
        if (listensIn != null) return
        val changes = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_RESTARTED) // Android's name for "Force stop"
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
            for (id in listOf(TandemApp.TSLIM, TandemApp.MOBI)) addDataSchemeSpecificPart(id, PatternMatcher.PATTERN_LITERAL)
        }
        // Only Android can send these.
        ContextCompat.registerReceiver(context, this, changes, ContextCompat.RECEIVER_EXPORTED)
        listensIn = context
    }

    fun stop() {
        listensIn?.unregisterReceiver(this)
        listensIn = null
    }

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.data?.schemeSpecificPart
        Timber.i("Tandem's app: %s %s", intent.action, id)
        onChange(intent.action == Intent.ACTION_PACKAGE_RESTARTED || TandemApp.allInTheWay(context).none { it.id == id })
    }
}
