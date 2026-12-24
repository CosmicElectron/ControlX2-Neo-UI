package com.jwoglom.controlx2.pump

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.jwoglom.controlx2.MainActivity
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.R

/**
 * The launcher's long-press shortcuts. The one for a bolus is fixed (`shortcuts.xml`); the one for a temp rate depends on
 * the pump, because only a Tandem Mobi takes a temp rate from a phone. A manifest shortcut cannot be taken away, so this
 * one is published and withdrawn here: it is there only while the last pump was a Mobi.
 */
object PhoneShortcuts {
    internal const val TEMP_RATE_ID = "open_temp_rate"

    fun update(context: Context) {
        val app = context.applicationContext
        if (!takesTempRates(Prefs(app))) {
            ShortcutManagerCompat.removeDynamicShortcuts(app, listOf(TEMP_RATE_ID))
            return
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("com_jwoglom_controlx2://controlx2/temp-rate"), app, MainActivity::class.java)
        val shortcut = ShortcutInfoCompat.Builder(app, TEMP_RATE_ID)
            .setShortLabel(app.getString(R.string.shortcut_temp_rate_short))
            .setLongLabel(app.getString(R.string.shortcut_temp_rate_long))
            .setIcon(IconCompat.createWithResource(app, R.drawable.bolus_icon_secondary))
            .setIntent(intent)
            .build()
        ShortcutManagerCompat.setDynamicShortcuts(app, listOf(shortcut))
    }
}
