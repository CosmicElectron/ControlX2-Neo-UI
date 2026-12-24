package com.jwoglom.controlx2.shared.pump

import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.request.control.BolusPermissionReleaseRequest
import com.jwoglom.pumpx2.pump.messages.request.control.BolusPermissionRequest
import com.jwoglom.pumpx2.pump.messages.request.control.CancelBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.ChangeTimeDateRequest
import com.jwoglom.pumpx2.pump.messages.request.control.DismissNotificationRequest
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.PlaySoundRequest
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteBgEntryRequest
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteCarbEntryRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetMaxBolusLimitRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetTempRateRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SuspendPumpingRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HomeScreenMirrorRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TempRateRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** What goes to which pump: a bolus to every one, everything else to a Mobi. */
class PhoneChangesTest {
    private val bolus = listOf<Message>(
        BolusPermissionRequest(), InitiateBolusRequest(1000L, 1, 0, 0L, 0L, 0, 0, 0L), CancelBolusRequest(1),
        BolusPermissionReleaseRequest(1), RemoteCarbEntryRequest(10, 0L, 1), RemoteBgEntryRequest(120, true, true, 0L, 1),
    )
    private val changes = listOf<Message>(
        SuspendPumpingRequest(), SetMaxBolusLimitRequest(10_000), SetTempRateRequest(30, 50), PlaySoundRequest(),
        ChangeTimeDateRequest(Instant.ofEpochSecond(1_700_000_000)), DismissNotificationRequest(DismissNotificationRequest.NotificationType.ALERT, 1),
    )
    private val questions = listOf<Message>(HomeScreenMirrorRequest(), TempRateRequest())

    @Test
    fun aBolusGoesToEveryPump() {
        for (model in listOf(KnownDeviceModel.TSLIM_X2, KnownDeviceModel.MOBI, null)) {
            for (request in bolus) {
                assertTrue(request.javaClass.simpleName, PhoneChanges.isBolus(request))
                assertNull("${request.javaClass.simpleName} $model", PhoneChanges.refusal(request, model))
            }
        }
    }

    @Test
    fun aTslimX2TakesNoChangeButAMobiTakesThem() {
        for (request in changes) {
            assertFalse(request.javaClass.simpleName, PhoneChanges.isBolus(request))
            assertEquals(request.javaClass.simpleName, PhoneChanges.Why.NOT_ON_THIS_PUMP, PhoneChanges.refusal(request, KnownDeviceModel.TSLIM_X2))
            assertEquals(request.javaClass.simpleName, PhoneChanges.Why.MODEL_NOT_KNOWN, PhoneChanges.refusal(request, null))
        }
        assertNull(PhoneChanges.refusal(SuspendPumpingRequest(), KnownDeviceModel.MOBI))
        assertNull(PhoneChanges.refusal(SetTempRateRequest(30, 50), KnownDeviceModel.MOBI))
    }

    @Test
    fun aQuestionIsNotAChange() {
        for (model in listOf(KnownDeviceModel.TSLIM_X2, KnownDeviceModel.MOBI, null)) {
            for (request in questions) assertNull(PhoneChanges.refusal(request, model))
        }
    }

    @Test
    fun onlyAMobiTakesSettings() {
        assertTrue(PhoneChanges.takesSettings(KnownDeviceModel.MOBI))
        assertFalse(PhoneChanges.takesSettings(KnownDeviceModel.TSLIM_X2))
        assertFalse(PhoneChanges.takesSettings(null))
    }
}
