package com.jwoglom.controlx2.sync.xdrip

import org.json.JSONObject
import timber.log.Timber
import java.time.Duration
import java.time.Instant

/** Where [XdripSent] is written down, so that it outlives the app. */
interface XdripSentStore {
    fun load(): String?
    fun save(text: String)
}

/** A bolus, or the later part of an extended bolus, that has come to its end. [pumpTime] is the pump's own clock. */
internal data class EndedBolus(val id: Int, val isLaterPart: Boolean, val milliUnits: Long, val pumpTime: Instant) {
    /** The pump gives both parts of an extended bolus the same id. */
    val key: String get() = if (isLaterPart) "$id-later" else "$id"
}

/**
 * What xDrip+ has been given already. The pump repeats its last bolus and its last reading whenever it is asked, and
 * xDrip+ adds up every bolus it gets and has no way to take one back. So each goes out once, across restarts of the app.
 */
internal class XdripSent(private val store: XdripSentStore) {
    private var pump: Int = NO_PUMP
    private var bolusesSince: Instant? = null
    private val boluses = LinkedHashMap<String, Long>()
    private var lastReading: Long = 0

    init {
        try {
            store.load()?.let(::JSONObject)?.let { json ->
                pump = json.optInt(PUMP, NO_PUMP)
                bolusesSince = json.optLong(SINCE, 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli)
                json.optJSONObject(BOLUSES)?.let { all -> all.keys().forEach { boluses[it] = all.getLong(it) } }
                lastReading = json.optLong(READING, 0)
            }
        } catch (e: Exception) {
            Timber.e(e, "What was sent to xDrip+ cannot be read, starting anew")
        }
    }

    /** Bolus numbers and readings belong to one pump. With another one everything starts anew. */
    fun usePump(sid: Int) {
        if (sid == pump) return
        pump = sid
        bolusesSince = null
        boluses.clear()
        lastReading = 0
        save()
    }

    /** Boluses are sent from now on. One that ended before this is not new, however often the pump names it. */
    fun startBoluses(now: Instant) {
        if (bolusesSince != null) return
        bolusesSince = now
        save()
    }

    /** Boluses are switched off. What is given meanwhile is not made up for when they are switched on again. */
    fun stopBoluses() {
        if (bolusesSince == null) return
        bolusesSince = null
        save()
    }

    fun isNew(bolus: EndedBolus, endedAt: Instant, now: Instant): Boolean {
        val since = bolusesSince ?: return false
        return bolus.key !in boluses && endedAt >= since && endedAt >= now.minus(SEND_WITHIN)
    }

    fun add(bolus: EndedBolus, endedAt: Instant, now: Instant) {
        boluses[bolus.key] = endedAt.toEpochMilli()
        val oldest = now.minus(REMEMBER_FOR).toEpochMilli()
        boluses.values.removeAll { it < oldest }
        save()
    }

    fun isNewReading(pumpSeconds: Long) = pumpSeconds != lastReading

    fun addReading(pumpSeconds: Long) {
        lastReading = pumpSeconds
        save()
    }

    private fun save() = store.save(
        JSONObject()
            .put(PUMP, pump)
            .put(SINCE, bolusesSince?.toEpochMilli() ?: 0)
            .put(BOLUSES, JSONObject(boluses as Map<*, *>))
            .put(READING, lastReading)
            .toString()
    )

    private companion object {
        const val NO_PUMP = -1
        const val PUMP = "pump"
        const val SINCE = "bolusesSince"
        const val BOLUSES = "boluses"
        const val READING = "lastReading"

        /** The pump's history can bring boluses from a time without a connection. Older ones no longer matter to xDrip+. */
        val SEND_WITHIN: Duration = Duration.ofDays(2)

        /** Longer than [SEND_WITHIN], also when the pump's clock is set to another day in between. */
        val REMEMBER_FOR: Duration = Duration.ofDays(5)
    }
}
