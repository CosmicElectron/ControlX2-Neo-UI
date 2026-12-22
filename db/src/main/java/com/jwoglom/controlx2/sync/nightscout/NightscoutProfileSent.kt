package com.jwoglom.controlx2.sync.nightscout

import android.content.SharedPreferences
import androidx.core.content.edit
import com.jwoglom.controlx2.sync.nightscout.models.NightscoutProfile
import java.security.MessageDigest
import java.time.Duration

/**
 * Which profile the site was sent last. The app reads the pump's profiles every few minutes while a page shows them, and
 * Nightscout adds an entry for every profile it gets, also for the same one. So the same one goes there once a day.
 */
internal class NightscoutProfileSent(private val prefs: SharedPreferences) {
    fun has(profile: NightscoutProfile, url: String, now: Long = System.currentTimeMillis()): Boolean =
        prefs.getString(PREF_PROFILE, null) == print(profile, url) && now - prefs.getLong(PREF_TIME, 0) in 0 until SEND_AGAIN_AFTER.toMillis()

    fun add(profile: NightscoutProfile, url: String, now: Long = System.currentTimeMillis()) = prefs.edit {
        putString(PREF_PROFILE, print(profile, url))
        putLong(PREF_TIME, now)
    }

    /** What is in it, without the moment it was made. */
    private fun print(profile: NightscoutProfile, url: String): String = MessageDigest.getInstance("SHA-256")
        .digest("$url ${profile.copy(startDate = "", createdAt = null)}".toByteArray())
        .joinToString("") { "%02x".format(it) }

    private companion object {
        const val PREF_PROFILE = "nightscout_profile_sent"
        const val PREF_TIME = "nightscout_profile_sent_time"
        val SEND_AGAIN_AFTER: Duration = Duration.ofDays(1)
    }
}
