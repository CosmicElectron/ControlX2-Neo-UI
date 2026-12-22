package com.jwoglom.controlx2.sync.xdrip.models

import com.jwoglom.pumpx2.pump.messages.models.InsulinUnit
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

data class XdripTreatmentPayload(
    val eventType: String,
    val createdAt: String,
    val mills: Long,
    val insulin: Double,
    val notes: String
) {
    fun toJsonObject(): JSONObject {
        return JSONObject().apply {
            put("eventType", eventType)
            put("created_at", createdAt)
            put("mills", mills)
            put("insulin", insulin)
            put("notes", notes)
        }
    }

    fun toJsonArrayString(): String = JSONArray().put(toJsonObject()).toString()

    companion object {
        const val EXTRA_KEY = "treatments"

        /** A bolus that has ended: what was given, and when it ended. */
        fun bolus(bolusId: Int, deliveredMilliUnits: Long, isLaterPart: Boolean, endedAt: Instant) = XdripTreatmentPayload(
            eventType = "Bolus",
            createdAt = endedAt.toString(),
            mills = endedAt.toEpochMilli(),
            insulin = InsulinUnit.from1000To1(deliveredMilliUnits),
            notes = if (isLaterPart) "ControlX2 bolus $bolusId, extended part" else "ControlX2 bolus $bolusId",
        )
    }
}
