package com.jwoglom.controlx2.presentation.pump

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ProfileStatusRequest

/**
 * Reads the pump's profiles in the background of a page. They take three rounds: the list, then each profile's settings, then their segments. Each
 * answer that completes a round sets the next one going, so that they are there within seconds. What was asked once is not asked again at once.
 *
 * @param wholly begins with the list as well, and asks again for what went unanswered in this [round]. Otherwise the page asks for the list itself.
 */
@Composable
fun ReadProfiles(connected: Boolean, wholly: Boolean = false, round: Any? = null, send: (SendType, List<Message>) -> Unit) {
    val manager by LocalDataStore.current.idpManager.observeAsState()
    val asked = remember { mutableSetOf<String>() }
    var askedIn by remember { mutableStateOf(round) }
    LaunchedEffect(manager, connected, round) {
        val known = manager
        if (!connected || known == null) return@LaunchedEffect
        if (askedIn != round) {
            askedIn = round
            asked.clear()
        }
        val next = known.nextMessages().filter { wholly || it !is ProfileStatusRequest }
        if (next.isEmpty()) asked.clear()
        val fresh = next.filter { asked.add(it.javaClass.simpleName + it.cargo.joinToString()) }
        if (fresh.isNotEmpty()) send(SendType.STANDARD, fresh)
    }
}
