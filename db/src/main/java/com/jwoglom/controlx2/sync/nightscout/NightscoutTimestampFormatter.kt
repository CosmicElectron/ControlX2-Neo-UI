package com.jwoglom.controlx2.sync.nightscout

import timber.log.Timber
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean

/** Writes one time of each upload into the log. */
object NightscoutTimestampPolicy {
    private val sampleLogged = AtomicBoolean(false)

    fun resetSampleLoggingForSyncRun() {
        sampleLogged.set(false)
    }

    internal fun logSampleIfNeeded(sampleContext: String?, value: NightscoutTimestamp) {
        if (sampleContext != null && sampleLogged.compareAndSet(false, true)) {
            Timber.i(
                "Nightscout timestamp sample (%s): epoch=%d iso=%s utcOffsetMin=%d zone=%s",
                sampleContext,
                value.epochMillis,
                value.isoInstant,
                value.utcOffsetMinutes,
                value.zoneId.id
            )
        }
    }
}

/**
 * Nightscout-ready timestamp fields derived from one absolute instant.
 */
data class NightscoutTimestamp(
    val instant: Instant,
    val epochMillis: Long,
    val isoInstant: String,
    val utcOffsetMinutes: Int,
    val zoneId: ZoneId
)

/** Nightscout takes RFC3339 strings with a zone (UTC `Z`). String, epoch millis and utcOffset all say the same moment. */
fun toNightscoutTimestamp(
    instant: Instant,
    zoneId: ZoneId = ZoneId.systemDefault(),
    sampleContext: String? = null
): NightscoutTimestamp {
    val nightscoutTimestamp = NightscoutTimestamp(
        instant = instant,
        epochMillis = instant.toEpochMilli(),
        isoInstant = DateTimeFormatter.ISO_INSTANT.format(instant),
        utcOffsetMinutes = zoneId.rules.getOffset(instant).totalSeconds / 60,
        zoneId = zoneId
    )
    NightscoutTimestampPolicy.logSampleIfNeeded(sampleContext, nightscoutTimestamp)
    return nightscoutTimestamp
}
