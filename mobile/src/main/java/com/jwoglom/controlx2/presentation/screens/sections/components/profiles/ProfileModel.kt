package com.jwoglom.controlx2.presentation.screens.sections.components.profiles

import com.jwoglom.controlx2.shared.profiles.PumpProfile
import com.jwoglom.controlx2.shared.profiles.SegmentValues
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

/** The value of a segment that [value] names. */
operator fun SegmentValues.get(value: ProfileValue): Long = when (value) {
    ProfileValue.BASAL -> basal.toLong()
    ProfileValue.CARB_RATIO -> carbRatio
    ProfileValue.CORRECTION -> correction.toLong()
    ProfileValue.TARGET -> target.toLong()
}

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
