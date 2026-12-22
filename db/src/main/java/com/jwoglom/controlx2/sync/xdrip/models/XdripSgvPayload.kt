package com.jwoglom.controlx2.sync.xdrip.models

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

data class XdripSgvPayload(
    val mgdl: Int,
    val mills: Long,
    val direction: String
) {
    fun toJsonObject(): JSONObject {
        return JSONObject().apply {
            put("mgdl", mgdl)
            put("mills", mills)
            put("direction", direction)
        }
    }

    fun toJsonArrayString(): String = JSONArray().put(toJsonObject()).toString()

    companion object {
        const val EXTRA_KEY = "sgvs"

        /** What xDrip+ itself writes as LOW and as HIGH: a reading below or above the scale of the sensor. */
        const val LOW = 39
        const val HIGH = 400

        /** Dexcom's mark for "no trend". */
        private const val NO_TREND = 127

        /**
         * The arrow for the pump's trend rate, which is in tenths of a mg/dL per minute, as Dexcom sends it.
         * Thresholds follow the standard Dexcom CGM trend arrow ranges. xDrip+ hides the arrow for "NOT_COMPUTABLE", and
         * drops a reading that has no direction at all.
         */
        fun directionFromTrendRate(tenths: Int): String {
            return when {
                tenths == NO_TREND -> "NOT_COMPUTABLE"
                tenths <= -30 -> "DoubleDown"
                tenths <= -20 -> "SingleDown"
                tenths <= -10 -> "FortyFiveDown"
                tenths < 10 -> "Flat"
                tenths < 20 -> "FortyFiveUp"
                tenths < 30 -> "SingleUp"
                else -> "DoubleUp"
            }
        }

        fun fromValue(mgdl: Int, trendRate: Int, readAt: Instant): XdripSgvPayload {
            return XdripSgvPayload(
                mgdl = mgdl,
                mills = readAt.toEpochMilli(),
                direction = directionFromTrendRate(trendRate)
            )
        }
    }
}
