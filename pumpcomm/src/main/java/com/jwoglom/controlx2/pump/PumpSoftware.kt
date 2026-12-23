package com.jwoglom.controlx2.pump

import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.models.ApiVersion

private val told by lazy { PumpState::class.java.getDeclaredField("pumpApiVersion").apply { isAccessible = true } }

/**
 * The version of its protocol that the pump itself has told, or null as long as it has not.
 *
 * The library keeps it, but its getter never says that it does not know. It answers with a cautious guess, 2.1 for a pump that
 * was paired with a long code. That is right for choosing a request that every pump understands. A page that takes it for the
 * truth calls a pump too old that is only out of reach.
 */
fun toldApiVersion(): ApiVersion? = runCatching { told.get(null) as ApiVersion? }.getOrNull()
