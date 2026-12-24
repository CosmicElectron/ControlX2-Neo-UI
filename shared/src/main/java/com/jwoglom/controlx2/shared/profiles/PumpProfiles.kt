package com.jwoglom.controlx2.shared.profiles

import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.builders.IDPManager
import com.jwoglom.pumpx2.pump.messages.request.control.SetActiveIDPRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ProfileStatusRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ProfileStatusResponse
import java.util.Locale

// The pump's profiles as the phone and the watch read them. One place, so that both call the same profile the active one.

const val MINUTES_PER_DAY = 24 * 60

/** The settings of one time segment, all in the pump's own scale (see ProfileUnits). [start] is minutes after midnight. */
data class SegmentValues(val start: Int, val basal: Int, val carbRatio: Long, val target: Int, val correction: Int)

/** One profile as the pump last sent it. [slot] is its place in the pump's list, which every change has to name. */
data class PumpProfile(
    val id: Int,
    val slot: Int,
    val name: String,
    val isActive: Boolean,
    val insulinDuration: Int,
    val carbsOn: Boolean,
    val segments: List<SegmentValues>,
) {
    fun endOf(index: Int): Int = segments.getOrNull(index + 1)?.start ?: MINUTES_PER_DAY

    /** The segment that holds at this time of day. */
    fun segmentAt(minutes: Int): Int = segments.indexOfLast { it.start <= minutes }.coerceAtLeast(0)

    /** Basal of a whole day, in thousandths of a unit. */
    val basalPerDay: Long
        get() {
            val total = segments.indices.sumOf { segments[it].basal.toLong() * (endOf(it) - segments[it].start) }
            return (total + 30) / 60
        }

    /** Units per hour in each of the 24 hours of the day. An hour with two segments has the middle of both. */
    val basalByHour: List<Double>
        get() = (0..23).map { hour -> (0..59).sumOf { segments[segmentAt(hour * 60 + it)].basal } / 60_000.0 }
}

fun PumpProfile.makeActive() = SetActiveIDPRequest(id, slot)

/** A copy of what the pump sent, active profile first. Null until every profile and every segment is there. */
fun IDPManager.toProfiles(): List<PumpProfile>? {
    if (!isComplete) return null
    return profiles.map { p ->
        val s = p.idpSettingsResponse
        PumpProfile(
            id = p.idpId,
            slot = p.profileIndex,
            name = s.name.trim().ifEmpty { "Profile without a name" },
            isActive = p.profileIndex == ACTIVE_SLOT,
            insulinDuration = s.insulinDuration,
            carbsOn = s.carbEntry,
            segments = p.segments.map {
                SegmentValues(it.profileStartTime, it.profileBasalRate, it.profileCarbRatio, it.profileTargetBG, it.profileISF)
            },
        )
    }.sortedBy { it.slot }
}

/** The pump always keeps the active profile in its first slot. */
private const val ACTIVE_SLOT = 0

/**
 * Puts right which profile is the active one. pumpX2's own captures show it: with the second of two profiles active,
 * the slots read 1, 0. IDPManager however takes the profile id it finds in the first slot for the number of a slot. So
 * it calls the wrong profile active, or fails when there is no such slot. Naming slot 0 makes it look in the right place.
 */
private class FirstSlotIsActive(m: ProfileStatusResponse) : ProfileStatusResponse(
    m.numberOfProfiles, m.idpSlot0Id, m.idpSlot1Id, m.idpSlot2Id, m.idpSlot3Id, m.idpSlot4Id, m.idpSlot5Id, m.activeSegmentIndex,
) {
    override fun getActiveIdpSlotId() = ACTIVE_SLOT
}

/** The profiles after one more answer from the pump. MainActivity keeps the result. */
fun idpManagerAfter(current: IDPManager?, message: Message): IDPManager {
    val manager = current ?: IDPManager()
    return when (message) {
        is ProfileStatusResponse -> {
            // Another profile was made active, or one is gone: the profiles are in other slots now, so all is read anew.
            val moved = message.idpSlotIds.withIndex().any { (slot, id) ->
                manager.getProfileWithIdpId(id).map { it.profileIndex != slot }.orElse(false)
            }
            IDPManager((if (moved) IDPManager() else manager).processMessage(FirstSlotIsActive(message)))
        }
        // A late answer from before a reading was started over. IDPManager fails on it without the list of slots.
        is IDPSettingsResponse -> if (manager.awaitsSlots()) manager else IDPManager(manager.processMessage(message))
        else -> IDPManager(manager.processMessage(message))
    }
}

/** True while not even the list of profiles is there. */
fun IDPManager.awaitsSlots(): Boolean = nextMessages().any { it is ProfileStatusRequest }

/** A time of day: "6:00 am", or "06:00" when the phone shows 24 hours. */
fun timeText(minutes: Int, is24h: Boolean): String {
    val m = Math.floorMod(minutes, MINUTES_PER_DAY)
    val hour = m / 60
    val minute = m % 60
    return if (is24h) String.format(Locale.US, "%02d:%02d", hour, minute)
    else String.format(Locale.US, "%d:%02d %s", if (hour % 12 == 0) 12 else hour % 12, minute, if (hour < 12) "am" else "pm")
}

/** "12:00 am to 6:00 am", or "All day". */
fun timeRangeText(start: Int, end: Int, is24h: Boolean): String =
    if (start == 0 && end == MINUTES_PER_DAY) "All day" else "${timeText(start, is24h)} to ${timeText(end, is24h)}"
