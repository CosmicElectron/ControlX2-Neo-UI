package com.jwoglom.controlx2.presentation.screens.sections.components.profiles

import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.builders.IDPManager
import com.jwoglom.pumpx2.pump.messages.request.control.CreateIDPRequest
import com.jwoglom.pumpx2.pump.messages.request.control.DeleteIDPRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetActiveIDPRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetIDPSegmentRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetIDPSegmentRequest.IDPSegmentOperation
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ProfileStatusRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSegmentResponse.IDPSegmentStatus
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ProfileStatusResponse

/** The settings of one time segment, all in the pump's own scale (see ProfileUnits). [start] is minutes after midnight. */
data class SegmentValues(val start: Int, val basal: Int, val carbRatio: Long, val target: Int, val correction: Int) {
    operator fun get(value: ProfileValue): Long = when (value) {
        ProfileValue.BASAL -> basal.toLong()
        ProfileValue.CARB_RATIO -> carbRatio
        ProfileValue.CORRECTION -> correction.toLong()
        ProfileValue.TARGET -> target.toLong()
    }
}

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
}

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
internal fun IDPManager.awaitsSlots(): Boolean = nextMessages().any { it is ProfileStatusRequest }

// --- Changes ------------------------------------------------------------------------------------------------------------

private val allFields: Int = IDPSegmentStatus.toBitmask(*IDPSegmentStatus.values())

/** Names the fields that differ, as Tandem's own app does (captures in pumpX2). The pump leaves the others alone. */
internal fun changedFields(from: SegmentValues, to: SegmentValues): Int = IDPSegmentStatus.toBitmask(
    *listOfNotNull(
        IDPSegmentStatus.BASAL_RATE.takeIf { from.basal != to.basal },
        IDPSegmentStatus.CARB_RATIO.takeIf { from.carbRatio != to.carbRatio },
        IDPSegmentStatus.TARGET_BG.takeIf { from.target != to.target },
        IDPSegmentStatus.CORRECTION_FACTOR.takeIf { from.correction != to.correction },
        IDPSegmentStatus.START_TIME.takeIf { from.start != to.start },
    ).toTypedArray()
)

/** Changes the segment at [index]. Values that stay the same go back exactly as they came. */
fun PumpProfile.modifySegment(index: Int, to: SegmentValues) = SetIDPSegmentRequest(
    id, slot, index, IDPSegmentOperation.MODIFY_SEGMENT_ID,
    to.start, to.basal, to.carbRatio, to.target, to.correction, changedFields(segments[index], to),
)

/** A new segment. The pump finds its place by the start time, so the index is always 0. */
fun PumpProfile.addSegment(new: SegmentValues) = SetIDPSegmentRequest(
    id, slot, 0, IDPSegmentOperation.CREATE_SEGMENT,
    new.start, new.basal, new.carbRatio, new.target, new.correction, allFields,
)

/** What a request will really set. The question before sending shows this, not the input fields. */
fun SetIDPSegmentRequest.values() =
    SegmentValues(profileStartTime, profileBasalRate, profileCarbRatio, profileTargetBG, profileISF)

fun PumpProfile.makeActive() = SetActiveIDPRequest(id, slot)

fun PumpProfile.delete() = DeleteIDPRequest(id, slot)

/** A new profile with one segment for the whole day. Carbs are on, as in every profile this app has made. */
fun newProfile(name: String, first: SegmentValues, insulinDuration: Int) = CreateIDPRequest(
    name, Math.toIntExact(first.carbRatio), first.basal, first.target, first.correction, insulinDuration, 1,
)
