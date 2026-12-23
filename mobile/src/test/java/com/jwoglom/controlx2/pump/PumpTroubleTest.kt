package com.jwoglom.controlx2.pump

import com.jwoglom.controlx2.shared.alerts.AlertSeverity
import com.jwoglom.controlx2.shared.alerts.alertEntries
import com.jwoglom.pumpx2.pump.messages.models.NotificationEnum
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse.AlarmResponseType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse.AlertResponseType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMAlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMAlertStatusResponse.CGMAlert
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HomeScreenMirrorResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HomeScreenMirrorResponse.BasalStatusIcon
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.InsulinStatusResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

class PumpTroubleTest {
    private val trouble = PumpTrouble()

    private fun bits(vararg of: NotificationEnum): BigInteger = of.fold(BigInteger.ZERO) { all, it -> all.setBit(it.id) }
    private fun alarms(vararg of: AlarmResponseType) = AlarmStatusResponse(bits(*of))
    private fun alerts(vararg of: AlertResponseType) = AlertStatusResponse(bits(*of))
    private fun mirror(icon: BasalStatusIcon) = HomeScreenMirrorResponse(0, 255, 0, 0, 0, icon.id(), 0, false, true)

    @Test
    fun anAlarmIsThereAsLongAsThePumpHasIt() {
        assertNull(trouble.now())
        assertTrue(trouble.onMessage(alarms(AlarmResponseType.OCCLUSION_ALARM)))
        assertEquals(Trouble("Occlusion", "Insulin is blocked and has stopped"), trouble.now())
        assertFalse("the same again is nothing new", trouble.onMessage(alarms(AlarmResponseType.OCCLUSION_ALARM)))
        assertTrue(trouble.onMessage(alarms()))
        assertNull(trouble.now())
    }

    @Test
    fun stoppedInsulinIsNamedAndAnAlarmSaysWhy() {
        assertTrue(trouble.onMessage(mirror(BasalStatusIcon.SUSPEND)))
        assertEquals("Insulin is stopped", trouble.now()?.title)
        trouble.onMessage(alerts(AlertResponseType.entries.first { it.id == 3 }))
        assertEquals("the battery comes after it", "Insulin is stopped", trouble.now()?.title)
        trouble.onMessage(alarms(AlarmResponseType.OCCLUSION_ALARM))
        assertEquals("Occlusion +1", trouble.now()?.title)
        trouble.onMessage(alarms())
        trouble.onMessage(mirror(BasalStatusIcon.BASAL))
        assertEquals(Trouble("Battery very low", "Insulin stops within 30 minutes"), trouble.now())
    }

    @Test
    fun whatCanWaitOrIsOnTheCardAlreadyIsNotTrouble() {
        trouble.onMessage(alerts(AlertResponseType.entries.first { it.id == 0 }, AlertResponseType.entries.first { it.id == 2 }))
        trouble.onMessage(CGMAlertStatusResponse(bits(*CGMAlert.entries.filter { it.id in listOf(1, 3) }.toTypedArray()).toLong()))
        assertNull(trouble.now())
        assertFalse(trouble.onMessage(InsulinStatusResponse(142, 0, 20)))
    }

    @Test
    fun afterTheConnectionWasLostNothingOldIsSaid() {
        trouble.onMessage(alarms(AlarmResponseType.OCCLUSION_ALARM))
        trouble.onMessage(mirror(BasalStatusIcon.SUSPEND))
        trouble.forget()
        assertNull(trouble.now())
    }

    /** One line of the card. It must not be cut, and it must not end in the middle of a sentence. */
    @Test
    fun everyAlarmHasShortWords() {
        for (entry in alertEntries(AlarmResponseType.entries + AlertResponseType.entries).filter { it.severity == AlertSeverity.DANGER }) {
            val t = trouble(listOf(entry), isStopped = false)!!
            assertEquals(entry.title, t.title)
            assertTrue("${t.title}: ${t.line}", t.line == null || t.line!!.length <= 44 && !t.line!!.endsWith("."))
            assertTrue("${t.title}: ${t.line}", t.line == null || entry.line.startsWith(t.line!!))
        }
    }
}
