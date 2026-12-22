package com.jwoglom.controlx2.sync.nightscout

import android.content.SharedPreferences
import androidx.core.content.edit

data class NightscoutSyncStatus(
    val lastSuccessfulSyncMillis: Long? = null,
    val lastError: String? = null,
    val lastErrorMillis: Long? = null,
    /** When the site was last in order, whether or not there was anything to send. */
    val lastCheckedMillis: Long? = null
)

object NightscoutSyncStatusStore {
    private const val PREF_LAST_SUCCESS = "nightscout_last_successful_sync"
    private const val PREF_LAST_ERROR = "nightscout_last_error"
    private const val PREF_LAST_ERROR_TIME = "nightscout_last_error_time"
    private const val PREF_LAST_CHECKED = "nightscout_last_checked"

    fun load(prefs: SharedPreferences): NightscoutSyncStatus {
        val success = prefs.getLong(PREF_LAST_SUCCESS, -1L).takeIf { it > 0 }
        val error = prefs.getString(PREF_LAST_ERROR, null)
        val errorTime = prefs.getLong(PREF_LAST_ERROR_TIME, -1L).takeIf { it > 0 }
        return NightscoutSyncStatus(
            lastSuccessfulSyncMillis = success,
            lastError = error,
            lastErrorMillis = errorTime,
            lastCheckedMillis = prefs.getLong(PREF_LAST_CHECKED, -1L).takeIf { it > 0 }
        )
    }

    /** Something was sent, and the site has all of it. */
    fun recordSuccess(prefs: SharedPreferences, timestampMillis: Long = System.currentTimeMillis()) {
        prefs.edit {
            putLong(PREF_LAST_SUCCESS, timestampMillis)
            putLong(PREF_LAST_CHECKED, timestampMillis)
            remove(PREF_LAST_ERROR)
            remove(PREF_LAST_ERROR_TIME)
        }
    }

    /** The site is in order, and there was nothing new to send. */
    fun recordNothingNew(prefs: SharedPreferences, timestampMillis: Long = System.currentTimeMillis()) {
        prefs.edit {
            putLong(PREF_LAST_CHECKED, timestampMillis)
            remove(PREF_LAST_ERROR)
            remove(PREF_LAST_ERROR_TIME)
        }
    }

    /** @param error words for the owner, see [nightscoutFailureWords] */
    fun recordFailure(prefs: SharedPreferences, error: String, timestampMillis: Long = System.currentTimeMillis()) {
        prefs.edit {
            putString(PREF_LAST_ERROR, error)
            putLong(PREF_LAST_ERROR_TIME, timestampMillis)
        }
    }
}
