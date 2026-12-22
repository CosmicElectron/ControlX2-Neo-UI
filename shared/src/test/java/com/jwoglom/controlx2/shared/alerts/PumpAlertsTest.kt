package com.jwoglom.controlx2.shared.alerts

import com.jwoglom.pumpx2.pump.messages.models.NotificationBundle
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ActiveAamBitsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ActiveAamBitsResponse.AamType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse.AlarmResponseType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse.AlertResponseType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMAlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HighestAamResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.MalfunctionBitmaskStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ReminderStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ReminderStatusResponse.ReminderType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import java.time.Duration
import java.time.Instant

/** A malfunction that anything points to is listed, and only the pump's own answers are new. */
class PumpAlertsTest {
    private val now = Instant.parse("2031-05-06T07:08:09Z")
    private val malfunctionMark = byteArrayOf(4, -1, -1)
    private val alertMark = byteArrayOf(1, 1, 0)

    private fun bits(vararg set: Int) = MalfunctionBitmaskStatusResponse(set.fold(BigInteger.ZERO) { m, b -> m.setBit(b) })
    private fun reminder() = ReminderStatusResponse(ReminderType.toBitmask(ReminderType.SITE_CHANGE_REMINDER))

    /** The pump with nothing going on, at [at]. */
    private fun calm(at: Instant = now): PumpAlerts = PumpAlerts()
        .with(AlertStatusResponse(BigInteger.ZERO), now = at).with(AlarmStatusResponse(BigInteger.ZERO), now = at)
        .with(CGMAlertStatusResponse(0), now = at).with(ReminderStatusResponse(BigInteger.ZERO), now = at)
        .with(bits(), now = at).with(HighestAamResponse(0, 0, byteArrayOf(5, 0, 0)), now = at)

    private fun PumpAlerts.malfunctions() = alertEntries(get()).filter { it.kind == AlertKind.MALFUNCTION }

    @Test
    fun aCalmPumpHasNothing() = assertTrue(calm().get().isEmpty())

    @Test
    fun aRemindersNumberDoesNotHideAMalfunction() {
        val broken = calm().with(bits(2), now = now).with(HighestAamResponse(2, 0x1234, malfunctionMark), now = now)
        assertEquals("2-0x1234", broken.malfunctions().single().code)
        val withReminder = broken.with(reminder(), now = now)
        assertEquals("2-0x1234", withReminder.malfunctions().single().code)
        assertEquals("Pump malfunction", withReminder.malfunctions().single().title)
        assertEquals("the reminder is still there", 2, alertEntries(withReminder.get()).size)
    }

    @Test
    fun anAlarmsNumberDoesNotHideAMalfunctionEither() {
        val both = calm().with(AlarmStatusResponse(AlarmResponseType.OCCLUSION_ALARM), now = now)
            .with(bits(2), now = now).with(HighestAamResponse(2, 0x1234, malfunctionMark), now = now)
        assertEquals(listOf(AlertKind.MALFUNCTION, AlertKind.ALARM), alertEntries(both.get()).map { it.kind })
    }

    @Test
    fun aMalfunctionWithoutItsCodeIsStillShown() {
        // the code that was read belongs to an alert, or was not read at all
        val other = calm().with(bits(12), now = now).with(HighestAamResponse(0, 0x2082, alertMark), now = now)
        val entry = other.malfunctions().single()
        assertEquals(null, entry.code)
        assertTrue(entry.line, entry.line.contains("code on the pump"))
        assertEquals(1, PumpAlerts().with(bits(12), now = now).malfunctions().size)
    }

    @Test
    fun newerSoftwaresOwnListCountsToo() {
        val active = ActiveAamBitsResponse(BigInteger.ZERO, BigInteger.ZERO.setBit(9), AamType.MALFUNCTION)
        assertEquals(1, calm().with(active, now = now).malfunctions().size)
        val notAcknowledged = ActiveAamBitsResponse(BigInteger.ZERO.setBit(9), BigInteger.ZERO, AamType.MALFUNCTION)
        assertEquals(1, calm().with(notAcknowledged, now = now).malfunctions().size)
        val alarms = ActiveAamBitsResponse(BigInteger.ZERO, BigInteger.ZERO.setBit(9), AamType.ALARM)
        assertTrue("the same answer about alarms is no malfunction", calm().with(alarms, now = now).malfunctions().isEmpty())
        assertFalse("and it does not count as the answer", calm().with(alarms, now = now).lastUpdatedTimes.containsKey(ActiveAamBitsResponse::class.java))
    }

    @Test
    fun aCodeThatBelongsToAnAlertIsNoMalfunction() {
        // alert 51 has no name in the library; the pump says in the same round that there is no malfunction
        val low = calm().with(AlertStatusResponse(AlertResponseType.fromSingularId(51)!!.withBit()), now = now)
            .with(bits(), now = now).with(HighestAamResponse(51, 0x20a1, alertMark), now = now.plusSeconds(2))
        assertEquals(listOf("Control-IQ low alert"), alertEntries(low.get()).map { it.title })
        // and the ones the library knows to be harmless
        assertTrue(PumpAlerts().with(HighestAamResponse(18, 8311, byteArrayOf(2, 3, 10)), now = now).malfunctions().isEmpty())
    }

    @Test
    fun anOldNoDoesNotHideACodeThatCameLater() {
        val later = calm().with(HighestAamResponse(9, 0x1234, alertMark), now = now.plusSeconds(60))
        val entry = later.malfunctions().single()
        assertEquals("Possible malfunction", entry.title)
        assertEquals("9-0x1234", entry.code)
        assertTrue("and once the pump says no, it goes", later.with(bits(), now = now.plusSeconds(61)).malfunctions().isEmpty())
        assertEquals("marked by the pump itself", "Pump malfunction",
            calm().with(HighestAamResponse(9, 0x1234, malfunctionMark), now = now.plusSeconds(60)).malfunctions().single().title)
        assertEquals("the pump contradicts itself", "Possible malfunction",
            calm().with(HighestAamResponse(9, 0x1234, malfunctionMark), now = now).malfunctions().single().title)
    }

    @Test
    fun theLibrarysOwnBundleCanGoOnAsThisOne() {
        val plain = NotificationBundle().add(AlertStatusResponse(AlertResponseType.LOW_INSULIN_ALERT.withBit()))
        val next = plain.heard(bits(2), now = now)
        assertEquals(listOf("Pump malfunction", "Low insulin"), alertEntries(next.get()).map { it.title })
        assertNotSame(next, next.heard(bits(2), now = now))
        assertEquals(1, (null as NotificationBundle?).heard(bits(2), now = now).get().size)
    }

    @Test
    fun anAnswerFromTheAppsMemoryIsNotNew() {
        val type = AlarmStatusResponse::class.java
        val repeated = calm().with(AlarmStatusResponse(BigInteger.ZERO), fromMemory = true, now = now.plusSeconds(600))
        assertEquals(now.plusSeconds(600).minus(CACHED_ANSWER_AGE), repeated.lastUpdatedTimes[type])
        // it never makes an answer older than it is
        val soon = calm().with(AlarmStatusResponse(BigInteger.ZERO), fromMemory = true, now = now.plusSeconds(5))
        assertEquals(now, soon.lastUpdatedTimes[type])
        // a visit that begins now is not answered by it
        val opened = now.plusSeconds(5)
        assertTrue("alarms" in alertsKnowledge(soon.lastUpdatedTimes, opened, opened).missing)
        assertEquals("the one before keeps its own times", now, calm().also { it.with(bits(), now = now.plus(Duration.ofHours(1))) }.lastUpdatedTimes[MalfunctionBitmaskStatusResponse::class.java])
    }
}
