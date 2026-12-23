package com.jwoglom.controlx2.db.historylog

import android.content.Context

/**
 * Up to which number the history of a pump has been read, as far as the pump gives it. A gap below that stays one: the
 * pump was asked for these records and did not have them. A gap above it is still being filled.
 */
class HistoryReadTo(context: Context) {
    private val prefs = context.getSharedPreferences("history_read_to", Context.MODE_PRIVATE)

    /** -1 as long as it has never been read to the end. */
    fun get(pumpSid: Int): Long = prefs.getLong(pumpSid.toString(), -1)

    fun set(pumpSid: Int, seqId: Long) = prefs.edit().putLong(pumpSid.toString(), seqId).apply()

    /** The history was emptied, so everything is missing again. */
    fun forget() = prefs.edit().clear().apply()
}
