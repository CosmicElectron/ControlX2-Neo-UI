package com.jwoglom.controlx2.shared.pump

import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.bluetooth.Characteristic
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.request.control.AdditionalBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.BolusPermissionReleaseRequest
import com.jwoglom.pumpx2.pump.messages.request.control.BolusPermissionRequest
import com.jwoglom.pumpx2.pump.messages.request.control.CancelBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteBgEntryRequest
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteCarbEntryRequest

/**
 * What a pump takes from a phone or a watch. This is the one rule; the phone's `changeBlocker`, the watch's and every
 * page that decides whether to offer a change ask it.
 *
 * A t:slim X2 takes a bolus and the stop of one, and nothing else: the library's README says that features which change
 * anything but a bolus are not supported in the software of a t:slim X2, and people with software 4.1 had every such
 * change refused. A Tandem Mobi takes everything. While the model is not known, nothing is offered that depends on it.
 *
 * Whether an X2 takes a dismissed alert from a phone is not shown anywhere (the library has one capture of it, from a
 * pump of unknown model), so it is not offered either.
 */
object PhoneChanges {
    /** The requests of one bolus: its permission, the bolus, what is entered with it, the release and the stop. */
    fun isBolus(request: Message): Boolean = request is BolusPermissionRequest || request is InitiateBolusRequest ||
        request is AdditionalBolusRequest || request is CancelBolusRequest || request is BolusPermissionReleaseRequest ||
        request is RemoteCarbEntryRequest || request is RemoteBgEntryRequest

    /** True where this pump takes changes of settings, modes and the like from a phone. Only a Mobi does. */
    fun takesSettings(model: KnownDeviceModel?): Boolean = model == KnownDeviceModel.MOBI

    /** Why [request] is not sent to a pump of [model], or null when it may be. A question and a bolus are not judged here. */
    fun refusal(request: Message, model: KnownDeviceModel?): Why? = when {
        isBolus(request) || request.props().characteristic != Characteristic.CONTROL -> null
        model == null -> Why.MODEL_NOT_KNOWN
        takesSettings(model) -> if (request.props().supportedDevices.supports(model)) null else Why.NOT_ON_THIS_PUMP
        else -> Why.NOT_ON_THIS_PUMP
    }

    enum class Why { NOT_ON_THIS_PUMP, MODEL_NOT_KNOWN }
}
