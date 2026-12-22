package com.jwoglom.controlx2.presentation.screens.sections.components.profiles

import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.builders.IDPManager
import com.jwoglom.pumpx2.pump.messages.request.control.SetIDPSegmentRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.IDPSegmentRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.IDPSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ProfileStatusRequest
import com.jwoglom.pumpx2.pump.messages.response.control.SetIDPSegmentResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSegmentResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ProfileStatusResponse
import com.jwoglom.controlx2.shared.profiles.PumpProfile
import com.jwoglom.controlx2.shared.profiles.SegmentValues
import com.jwoglom.controlx2.shared.profiles.idpManagerAfter

/** A pump that keeps profiles and answers questions about them. Made-up values. */
class FakeProfilePump(vararg profiles: PumpProfile = arrayOf(weekday, weekend)) {
    /** In the order of the slots. The first one is active. */
    private var slots = profiles.toList()

    /** What the pump says to a change: 0 is yes. Null says nothing at all. */
    var changeStatus: Int? = 0

    /** False for a pump that says yes and does nothing. */
    var keepsChanges = true

    private fun PumpProfile.after(m: SetIDPSegmentRequest): PumpProfile {
        val changed = if (m.operation == SetIDPSegmentRequest.IDPSegmentOperation.CREATE_SEGMENT) segments + m.values()
        else segments.mapIndexed { i, s -> if (i == m.segmentIndex) m.values() else s }
        return copy(segments = changed.sortedBy { it.start })
    }

    fun activate(id: Int) {
        slots = slots.sortedBy { it.id != id }
    }

    fun answer(message: Message): Message? = when (message) {
        is ProfileStatusRequest -> {
            val ids = List(6) { slots.getOrNull(it)?.id ?: -1 }
            ProfileStatusResponse(slots.size, ids[0], ids[1], ids[2], ids[3], ids[4], ids[5], 0)
        }
        is IDPSettingsRequest -> slots.first { it.id == message.cargo[0].toInt() }.let {
            IDPSettingsResponse(it.id, it.name, it.segments.size, it.insulinDuration, 25_000, it.carbsOn)
        }
        is IDPSegmentRequest -> {
            val index = message.cargo[1].toInt()
            slots.first { it.id == message.cargo[0].toInt() }.segments[index].let {
                IDPSegmentResponse(message.cargo[0].toInt(), index, it.start, it.basal, it.carbRatio, it.target, it.correction, 15)
            }
        }
        is SetIDPSegmentRequest -> changeStatus?.let { status ->
            if (status == 0 && keepsChanges) slots = slots.map { if (it.id == message.idpId) it.after(message) else it }
            SetIDPSegmentResponse(byteArrayOf(status.toByte(), 2))
        }
        else -> null
    }

    /** All of it, already read. */
    fun manager(): IDPManager {
        var m = IDPManager()
        while (!m.isComplete) for (request in m.nextMessages()) m = idpManagerAfter(m, answer(request)!!)
        return m
    }

    companion object {
        val weekday = PumpProfile(
            id = 0, slot = 0, name = "Weekday", isActive = true, insulinDuration = 300, carbsOn = true,
            segments = listOf(
                SegmentValues(0, 700, 12_000, 110, 54),
                SegmentValues(5 * 60, 1_050, 8_500, 110, 45),
                SegmentValues(10 * 60 + 30, 800, 10_000, 110, 50),
                SegmentValues(17 * 60, 925, 9_000, 110, 50),
            ),
        )
        val weekend = PumpProfile(
            id = 1, slot = 1, name = "Weekend", isActive = false, insulinDuration = 300, carbsOn = true,
            segments = listOf(SegmentValues(0, 750, 11_000, 110, 54)),
        )
    }
}
