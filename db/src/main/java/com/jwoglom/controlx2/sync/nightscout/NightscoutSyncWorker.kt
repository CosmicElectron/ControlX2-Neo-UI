package com.jwoglom.controlx2.sync.nightscout

import android.content.Context
import android.content.SharedPreferences
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import com.jwoglom.controlx2.db.historylog.HistoryLogDatabase
import com.jwoglom.controlx2.db.historylog.HistoryLogRepo
import com.jwoglom.controlx2.db.historylog.HistoryReadTo
import com.jwoglom.controlx2.db.nightscout.NightscoutSyncStateDatabase
import com.jwoglom.controlx2.sync.nightscout.api.NightscoutAuthException
import com.jwoglom.controlx2.sync.nightscout.api.NightscoutClient
import com.jwoglom.controlx2.sync.nightscout.api.NightscoutHttpException
import com.jwoglom.pumpx2.pump.messages.builders.IDPManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * Worker for periodic Nightscout sync
 *
 * Can be integrated into CommService or run standalone.
 * Handles background sync on a periodic interval.
 */
class NightscoutSyncWorker(
    private val context: Context,
    private val prefs: SharedPreferences,
    private val pumpSid: Int,
    private val profileSettlesMs: Long = 5_000L,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val handler = Handler(Looper.getMainLooper())
    private var syncRunnable: Runnable? = null
    private var isRunning = false

    /** "Send now" can come while the regular upload runs. */
    private val oneAtATime = Mutex()

    private val profileSent = NightscoutProfileSent(prefs)
    private val oneProfileAtATime = Mutex()
    @Volatile private var newestProfile: IDPManager? = null

    /**
     * Start periodic sync
     */
    fun start() {
        if (isRunning) {
            Timber.w("NightscoutSyncWorker already running")
            return
        }

        val config = NightscoutSyncConfig.load(prefs)
        if (!config.enabled) {
            Timber.i("Nightscout sync is disabled, not starting worker")
            return
        }

        isRunning = true
        Timber.i("Starting NightscoutSyncWorker with ${config.syncIntervalMinutes}min interval")

        scheduleNextSync(config.syncIntervalMinutes)
    }

    /**
     * Stop periodic sync
     */
    fun stop() {
        if (!isRunning) {
            return
        }

        isRunning = false
        syncRunnable?.let { handler.removeCallbacks(it) }
        Timber.i("Stopped NightscoutSyncWorker")
    }

    /**
     * Trigger an immediate sync (does not affect periodic schedule)
     */
    fun syncNow() {
        Timber.i("Triggering immediate Nightscout sync")
        scope.launch {
            performSync()
        }
    }

    /**
     * Upload pump profile to Nightscout, unless it has this one already.
     * Call when IDPManager profile data becomes complete.
     */
    fun uploadProfile(idpManager: IDPManager) {
        newestProfile = idpManager
        scope.launch {
            // Every answer about a profile that is read again leads here, and only after the last one it is all new.
            delay(profileSettlesMs)
            if (newestProfile === idpManager) oneProfileAtATime.withLock { sendProfile(idpManager) }
        }
    }

    private suspend fun sendProfile(idpManager: IDPManager) {
        try {
            val profile = NightscoutProfileConverter.convert(idpManager)
            if (profile == null) {
                Timber.d("IDPManager data incomplete, skipping profile upload")
                return
            }

            val config = NightscoutSyncConfig.load(prefs)
            if (!config.enabled || !config.isValid()) {
                Timber.d("Nightscout sync disabled, skipping profile upload")
                return
            }

            val normalizedUrl = normalizeNightscoutUrl(config.nightscoutUrl) ?: return
            if (profileSent.has(profile, normalizedUrl)) {
                Timber.d("The site has this profile, skipping profile upload")
                return
            }
            val nightscoutClient = NightscoutClient(normalizedUrl, config.apiSecret)

            val nsDb = NightscoutSyncStateDatabase.getDatabase(context)
            val configWithModel = config.copy(
                pumpModelName = readPumpModelName(context) ?: "Tandem Pump"
            )

            val coordinator = NightscoutSyncCoordinator(
                HistoryLogRepo(HistoryLogDatabase.getDatabase(context).historyLogDao()),
                nightscoutClient,
                nsDb.nightscoutSyncStateDao(),
                nsDb.nightscoutProcessorStateDao(),
                nsDb.nightscoutSentDao(),
                configWithModel,
                pumpSid
            )

            if (coordinator.uploadProfile(profile)) profileSent.add(profile, normalizedUrl)
        } catch (e: Exception) {
            Timber.e(e, "Error uploading profile to Nightscout")
        }
    }

    /**
     * Schedule the next sync
     */
    private fun scheduleNextSync(intervalMinutes: Int) {
        if (!isRunning) {
            return
        }

        val runnable = Runnable {
            scope.launch {
                performSync()
                scheduleNextSync(intervalMinutes)
            }
        }

        syncRunnable = runnable
        handler.postDelayed(runnable, intervalMinutes * 60 * 1000L)
    }

    /**
     * Perform a sync operation
     */
    private suspend fun performSync(): Unit = oneAtATime.withLock {
        try {
            val config = NightscoutSyncConfig.load(prefs)

            if (!config.enabled) {
                Timber.d("Nightscout sync is disabled, skipping")
                return
            }

            if (!config.isValid()) {
                Timber.e("Nightscout configuration is invalid, skipping sync")
                NightscoutSyncStatusStore.recordFailure(prefs, "The address or the API secret is missing.")
                return
            }

            val normalizedUrl = normalizeNightscoutUrl(config.nightscoutUrl)
            if (normalizedUrl == null) {
                Timber.e("Nightscout URL is invalid, skipping sync")
                NightscoutSyncStatusStore.recordFailure(prefs, "The address is not a web address.")
                return
            }

            val connectivityCheck = checkNightscoutConnection(normalizedUrl, config.apiSecret)
            if (connectivityCheck.isFailure) {
                Timber.e(connectivityCheck.exceptionOrNull(), "Nightscout connection check failed")
                NightscoutSyncStatusStore.recordFailure(prefs, nightscoutFailureWords(connectivityCheck.exceptionOrNull()))
                return
            }

            val isSecretKnown = connectivityCheck.getOrThrow()

            // Create coordinator with dependencies
            val historyLogRepo = HistoryLogRepo(
                HistoryLogDatabase.getDatabase(context).historyLogDao()
            )
            val nightscoutClient = NightscoutClient(
                normalizedUrl,
                config.apiSecret
            )
            val nsDb = NightscoutSyncStateDatabase.getDatabase(context)
            val syncStateDao = nsDb.nightscoutSyncStateDao()
            val processorStateDao = nsDb.nightscoutProcessorStateDao()

            val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            val phoneBattery = batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                ?.takeIf { it in 0..100 }

            val configWithModel = config.copy(
                pumpModelName = readPumpModelName(context) ?: "Tandem Pump",
                uploaderBattery = phoneBattery
            )

            val coordinator = NightscoutSyncCoordinator(
                historyLogRepo,
                nightscoutClient,
                syncStateDao,
                processorStateDao,
                nsDb.nightscoutSentDao(),
                configWithModel,
                pumpSid,
                historyReadTo = HistoryReadTo(context).get(pumpSid),
            )

            // Perform sync
            when (val result = coordinator.syncAll()) {
                is SyncResult.Success -> {
                    if (result.uploadedCount > 0) NightscoutSyncStatusStore.recordSuccess(prefs) else recordNothingSent(isSecretKnown)
                    Timber.i(
                        "Nightscout sync completed: " +
                        "processed ${result.processedCount}, " +
                        "uploaded ${result.uploadedCount}, " +
                        "seqId ${result.seqIdRange.first}..${result.seqIdRange.second}"
                    )
                }
                is SyncResult.NoData -> {
                    recordNothingSent(isSecretKnown)
                    Timber.d("No new data to sync")
                }
                is SyncResult.Failed -> {
                    NightscoutSyncStatusStore.recordFailure(prefs, nightscoutFailureWords(result.cause))
                    Timber.e(result.cause, "Nightscout sync failed, uploaded ${result.uploadedCount}")
                }
                is SyncResult.Disabled -> {
                    Timber.d("Nightscout sync is disabled")
                }
                is SyncResult.InvalidConfig -> {
                    NightscoutSyncStatusStore.recordFailure(prefs, "The address or the API secret is missing.")
                    Timber.e("Nightscout configuration is invalid")
                }
            }
        } catch (e: Exception) {
            NightscoutSyncStatusStore.recordFailure(prefs, nightscoutFailureWords(e))
            Timber.e(e, "Error during Nightscout sync")
        }
    }

    /** Nothing was sent, so no upload has shown whether the site takes the secret. */
    private fun recordNothingSent(isSecretKnown: Boolean) {
        if (isSecretKnown) NightscoutSyncStatusStore.recordNothingNew(prefs)
        else NightscoutSyncStatusStore.recordFailure(prefs, NIGHTSCOUT_SECRET_REFUSED)
    }

    /**
     * @return whether the site knows the secret. Nightscout answers 200 to a wrong one too, and says so only in the text.
     * That alone does not stop the upload, since a site can be open to everyone.
     */
    private fun checkNightscoutConnection(baseUrl: String, apiSecret: String): Result<Boolean> {
        return runCatching {
            val statusUrl = URL("$baseUrl/api/v1/verifyauth")
            val connection = (statusUrl.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty(NightscoutApiSecretHeader, hashNightscoutApiSecret(apiSecret))
                connectTimeout = 10000
                readTimeout = 10000
                doInput = true
            }

            try {
                val responseCode = connection.responseCode
                if (responseCode !in 200..299) {
                    val errorBody = connection.errorStream?.use { stream ->
                        BufferedReader(InputStreamReader(stream)).readText()
                    } ?: ""
                    val message = "HTTP $responseCode $errorBody".trim()
                    throw if (responseCode == 401 || responseCode == 403) NightscoutAuthException(message)
                    else NightscoutHttpException(responseCode, message)
                }
                "\"UNAUTHORIZED\"" !in connection.inputStream.bufferedReader().use { it.readText() }
            } finally {
                connection.disconnect()
            }
        }
    }

    companion object {
        /**
         * Pump model name lives in the legacy "WearX2" SharedPreferences file
         * (see Prefs / WearPrefs in the host apps). Both the mobile and wear
         * apps write to the same file name and key, so the `:db` module reads
         * directly from it instead of depending on the host's Prefs class.
         */
        private const val WEARX2_PREFS_FILE = "WearX2"
        private const val PUMP_MODEL_NAME_KEY = "pump-model-name"

        private fun readPumpModelName(context: Context): String? =
            context.getSharedPreferences(WEARX2_PREFS_FILE, Context.MODE_PRIVATE)
                .getString(PUMP_MODEL_NAME_KEY, null)

        private var instance: NightscoutSyncWorker? = null

        /**
         * Get or create singleton instance
         */
        fun getInstance(context: Context, prefs: SharedPreferences, pumpSid: Int): NightscoutSyncWorker {
            return instance ?: synchronized(this) {
                instance ?: NightscoutSyncWorker(
                    context.applicationContext,
                    prefs,
                    pumpSid
                ).also { instance = it }
            }
        }

        /**
         * Start Nightscout sync worker (if enabled)
         */
        fun startIfEnabled(context: Context, prefs: SharedPreferences, pumpSid: Int) {
            val config = NightscoutSyncConfig.load(prefs)
            if (config.enabled) {
                getInstance(context, prefs, pumpSid).start()
            }
        }

        /**
         * Stop Nightscout sync worker
         */
        fun stopIfRunning() {
            instance?.stop()
        }

        /**
         * Upload pump profile to Nightscout if the worker is running.
         * Safe to call even if the worker hasn't been started.
         */
        fun uploadProfileIfRunning(idpManager: IDPManager) {
            instance?.uploadProfile(idpManager)
        }
    }
}
