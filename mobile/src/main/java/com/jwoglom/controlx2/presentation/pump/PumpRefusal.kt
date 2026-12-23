package com.jwoglom.controlx2.presentation.pump

import android.content.Context
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.pump.toldApiVersion
import com.jwoglom.controlx2.shared.pump.REFUSED_WORDS
import com.jwoglom.controlx2.shared.util.determinePumpModel
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.ApiVersion
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.request.control.ChangeControlIQSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.control.CreateIDPRequest
import com.jwoglom.pumpx2.pump.messages.request.control.DeleteIDPRequest
import com.jwoglom.pumpx2.pump.messages.request.control.RenameIDPRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetActiveIDPRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetIDPSegmentRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetIDPSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetMaxBasalLimitRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetMaxBolusLimitRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetModesRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetPumpSoundsRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetQuickBolusSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetSleepScheduleRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetTempRateRequest
import com.jwoglom.pumpx2.pump.messages.request.control.StopTempRateRequest
import com.jwoglom.pumpx2.pump.messages.response.ErrorResponse

/*
 * What a t:slim X2 does with changes from a phone.
 *
 * People with recent software on a t:slim X2 report that it answers some changes with a general error and takes only
 * boluses. The library does not say so, and one report is not proof for every pump. So every page stays. But once a pump
 * has refused one kind of change this way, the app says that it does not take it from a phone, where to do it on the pump,
 * and does not offer to try again and again.
 */

/** A kind of change that a t:slim X2 may not take from a phone, and where it is done on the pump. [place] is null where no guide says it. */
internal enum class ChangeGroup(val what: String, val place: String?) {
    LIMITS("the maximum bolus or the maximum basal rate", "Options, My Pump, Personal Profiles, Pump Settings"),
    PROFILES("a change to a profile", "Options, My Pump, Personal Profiles"),
    TEMP_RATE("a temp rate", "Options, Activity, Temp Rate"),
    MODES("exercise or sleep", "Options, Activity"),
    CONTROL_IQ("a change to the Control-IQ settings", null),
    SLEEP_SCHEDULE("a sleep schedule", "Options, Activity, Sleep Schedules"),
    QUICK_BOLUS("the quick bolus setting", null),
    SOUNDS("a change to the sounds", "Options, Device Settings, Sound Volume");

    /** After a refusal. Plain, and it does not say "try again". */
    val refusedWords: String
        get() = "This pump does not take this change from a phone. " + (place?.let { "Do it on the pump: $it." } ?: "Do it on the pump itself.")

    /** Before the next try, when the pump has refused this kind once. The change stays possible. */
    val earlierWords: String
        get() = "This pump refused $what from a phone before, so it may refuse it again. " +
            (place?.let { "You can do it on the pump: $it. " } ?: "It can be done on the pump itself. ") +
            "You can still send it from here."
}

/** Which kind of change this request is, or null for everything that is not a setting (a bolus never is one). */
internal fun changeGroupOf(request: Message): ChangeGroup? = when (request) {
    is SetMaxBolusLimitRequest, is SetMaxBasalLimitRequest -> ChangeGroup.LIMITS
    is SetIDPSegmentRequest, is SetIDPSettingsRequest, is CreateIDPRequest, is RenameIDPRequest, is DeleteIDPRequest,
    is SetActiveIDPRequest -> ChangeGroup.PROFILES
    is SetTempRateRequest, is StopTempRateRequest -> ChangeGroup.TEMP_RATE
    is SetModesRequest -> ChangeGroup.MODES
    is ChangeControlIQSettingsRequest -> ChangeGroup.CONTROL_IQ
    is SetSleepScheduleRequest -> ChangeGroup.SLEEP_SCHEDULE
    is SetQuickBolusSettingsRequest -> ChangeGroup.QUICK_BOLUS
    is SetPumpSoundsRequest -> ChangeGroup.SOUNDS
    else -> null
}

/** The pump's general error codes that mean "this request is not for me", as against "busy" or "wrong code". */
private val NOT_KNOWN_CODES = setOf(null, ErrorResponse.ErrorCode.UNDEFINED_ERROR.id(), ErrorResponse.ErrorCode.BAD_OPCODE.id())

/** A general error without a name can be a no to a change only with these codes. Busy, a bad checksum or a wrong key are about the link. */
internal fun errorIsARefusal(errorCodeId: Int?): Boolean =
    errorMeansNotTaken(errorCodeId) || errorCodeId == ErrorResponse.ErrorCode.INVALID_REQUIRED_PARAMETER.id()

/** The pump's general error, and whether it is the kind that says the request is not taken at all. */
internal fun errorMeansNotTaken(errorCodeId: Int?): Boolean = errorCodeId in NOT_KNOWN_CODES

/** The pump's reason in words, where it gives one. Plain, and no number from the protocol. */
internal fun errorWords(errorCodeId: Int?): String = when (errorCodeId) {
    ErrorResponse.ErrorCode.BAD_OPCODE.id() -> "The pump does not know this request. Look at the pump's screen to see why."
    ErrorResponse.ErrorCode.INVALID_REQUIRED_PARAMETER.id() -> "The pump did not accept a value in this. Look at the pump's screen to see why."
    ErrorResponse.ErrorCode.MESSAGE_BUFFER_FULL.id(), ErrorResponse.ErrorCode.TRANSACTION_ID_MISMATCH.id() ->
        "The pump was busy and did not take this. Try again in a moment."
    else -> REFUSED_WORDS
}

/** What the app has learned about one pump. */
internal interface RefusalMemory {
    /** Only a t:slim X2 is judged by it: a Mobi takes these from a phone. */
    val tslimX2: Boolean
    fun has(group: ChangeGroup): Boolean
    fun add(group: ChangeGroup)

    object None : RefusalMemory {
        override val tslimX2 = false
        override fun has(group: ChangeGroup) = false
        override fun add(group: ChangeGroup) {}
    }
}

/**
 * Kept on the phone per pump and per version of its software: after an update the pump may take the change, so the
 * memory then starts over.
 */
internal class PrefsRefusalMemory(
    private val context: Context,
    private val pumpName: () -> String?,
    private val api: () -> ApiVersion? = ::toldApiVersion,
) : RefusalMemory {
    override val tslimX2: Boolean get() = pumpName()?.let(::determinePumpModel) == KnownDeviceModel.TSLIM_X2

    private fun key() = "refused-changes-" + (pumpName() ?: "unknown")
    private fun entry(group: ChangeGroup) = group.name + "@" + (api()?.let { "${it.major}.${it.minor}" } ?: "?")
    private fun stored(): Set<String> = Prefs(context).prefs().getStringSet(key(), emptySet()) ?: emptySet()

    override fun has(group: ChangeGroup) = entry(group) in stored()

    override fun add(group: ChangeGroup) {
        Prefs(context).prefs().edit().putStringSet(key(), stored() + entry(group)).apply()
    }
}
