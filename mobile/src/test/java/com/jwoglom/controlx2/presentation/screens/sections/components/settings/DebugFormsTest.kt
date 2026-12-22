package com.jwoglom.controlx2.presentation.screens.sections.components.settings

import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.control.BolusPermissionReleaseRequest
import com.jwoglom.pumpx2.pump.messages.request.control.CancelBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.ChangeControlIQSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.control.CreateIDPRequest
import com.jwoglom.pumpx2.pump.messages.request.control.DismissNotificationRequest
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteBgEntryRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetPumpSoundsRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetQuickBolusSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetSleepScheduleRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetTempRateRequest
import com.jwoglom.pumpx2.pump.messages.request.control.StartDexcomG6SensorSessionRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.IDPSegmentRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TimeSinceResetRequest
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** The Debug page's message forms: the right messages, and nothing built (and nothing thrown) from bad input. */
class DebugFormsTest {
    private fun ready(spec: FormSpec, values: Map<String, String>): Message {
        val r = spec.check(spec.initial() + values)
        assertTrue("${spec.id}: $r", r is FormCheck.Ready)
        return (r as FormCheck.Ready).message
    }

    private fun spec(name: String) = FormCatalog.specFor(name)!!

    private fun sameBytes(a: Message, b: Message) {
        assertEquals(a.javaClass, b.javaClass)
        assertArrayEquals(a.getCargo(), b.getCargo())
    }

    @Test
    fun theFormsBuildWhatTheOldFormsBuilt() {
        sameBytes(ready(spec("IDPSegmentRequest"), mapOf("idp" to "1", "segment" to "2")), IDPSegmentRequest(1, 2))
        sameBytes(
            ready(spec("InitiateBolusRequest"), mapOf("units" to "1000", "bolusId" to "77")),
            InitiateBolusRequest(1000L, 77, BolusDeliveryHistoryLog.BolusType.toBitmask(BolusDeliveryHistoryLog.BolusType.FOOD2), 0L, 0L, 0, 0, 0),
        )
        sameBytes(ready(spec("CancelBolusRequest"), mapOf("bolusId" to "5")), CancelBolusRequest(5))
        sameBytes(
            ready(spec("RemoteBgEntryRequest"), mapOf("bg" to "123", "calibration" to "yes", "pumpTime" to "99", "bolusId" to "4")),
            RemoteBgEntryRequest(123, true, false, 99L, 4),
        )
        sameBytes(ready(spec("SetTempRateRequest"), mapOf("minutes" to "30", "percent" to "80")), SetTempRateRequest(30, 80))
        sameBytes(
            ready(spec("ChangeControlIQSettingsRequest"), mapOf("enabled" to "yes", "weight" to "150", "tdi" to "40")),
            ChangeControlIQSettingsRequest(true, 150, 40),
        )
        sameBytes(
            ready(spec("SetSleepScheduleRequest"), mapOf("slot" to "1", "schedule" to "1, 2,255", "flag" to "0")),
            SetSleepScheduleRequest(1, byteArrayOf(1, 2, 255.toByte()), 0),
        )
        val modes = SetQuickBolusSettingsRequest.QuickBolusMode.values().first()
        val step = SetQuickBolusSettingsRequest.QuickBolusIncrement.values().first()
        sameBytes(
            ready(spec("SetQuickBolusSettingsRequest"), mapOf("enabled" to "yes", "mode" to modes.name.lowercase(), "increment" to step.name)),
            SetQuickBolusSettingsRequest(true, modes, step),
        )
        sameBytes(
            ready(spec("DismissNotificationRequest"), mapOf("id" to "12", "type" to "2")),
            DismissNotificationRequest(DismissNotificationRequest.NotificationType.ALARM, 12L),
        )
        sameBytes(ready(spec("StartDexcomG6SensorSessionRequest"), mapOf("code" to "")), StartDexcomG6SensorSessionRequest(0))
        sameBytes(ready(spec("StartDexcomG6SensorSessionRequest"), mapOf("code" to "1234")), StartDexcomG6SensorSessionRequest(1234))
        sameBytes(
            ready(
                spec("SetPumpSoundsRequest"),
                mapOf("quickBolus" to "1", "general" to "2", "reminder" to "3", "alert" to "4", "alarm" to "5", "cgmA" to "6", "cgmB" to "7", "mask" to "-1"),
            ),
            SetPumpSoundsRequest(1, 2, 3, 4, 5, 6, 7, -1),
        )
    }

    @Test
    fun aProfileIsCreatedFromValuesOrCopiedFromAnother() {
        val create = spec("CreateIDPRequest")
        sameBytes(
            ready(create, mapOf("name" to "Day", "carbRatio" to "10", "basal" to "800", "targetBg" to "110", "isf" to "50", "duration" to "300", "carbEntry" to "1")),
            CreateIDPRequest("Day", 10, 800, 110, 50, 300, 1),
        )
        sameBytes(ready(create, mapOf("name" to "Copy", "source" to "3")), CreateIDPRequest("Copy", 3))
        val missing = create.check(create.initial() + mapOf("name" to "Day"))
        assertTrue(missing is FormCheck.Problems)
        assertTrue((missing as FormCheck.Problems).byField.keys.containsAll(listOf("carbRatio", "basal", "isf")))
    }

    @Test
    fun noFormClosesTheAppOnBlankOrOddInput() {
        for (s in FormCatalog.all) {
            val blank = s.check(s.initial())
            // A form of only optional or yes/no fields can be complete when blank, anything else is refused with a line.
            if (blank is FormCheck.Problems) assertTrue(s.id, blank.byField.isNotEmpty())
            // A form of only text fields takes any text.
            if (s.fields.all { it.kind == FieldKind.TEXT }) continue
            val garbage = s.check(s.fields.associate { it.key to "abc" })
            assertTrue("${s.id} garbage", garbage is FormCheck.Problems)
            val huge = s.check(s.fields.associate { it.key to "99999999999999999999999" })
            assertTrue("${s.id} huge", huge is FormCheck.Problems)
        }
    }

    @Test
    fun aBolusBelowTheLibrarysSmallestIsNamedBeforeSending() {
        val b = spec("InitiateBolusRequest")
        val r = b.check(b.initial() + mapOf("units" to "12", "bolusId" to "5")) as FormCheck.Problems
        assertTrue(r.byField.containsKey("units"))
        val zero = b.check(b.initial() + mapOf("units" to "100", "bolusId" to "0")) as FormCheck.Problems
        assertTrue(zero.byField.containsKey("bolusId"))
        assertTrue(b.check(b.initial() + mapOf("units" to "50", "bolusId" to "1")) is FormCheck.Ready)
    }

    @Test
    fun numbersOutsideTheirRangeAreNamedNotCut() {
        val t = spec("SetTempRateRequest")
        for (bad in listOf(mapOf("minutes" to "14", "percent" to "50"), mapOf("minutes" to "30", "percent" to "251"), mapOf("minutes" to "-5", "percent" to "50"))) {
            assertTrue(t.check(t.initial() + bad) is FormCheck.Problems)
        }
        val r = t.check(t.initial() + mapOf("minutes" to "30", "percent" to "251")) as FormCheck.Problems
        assertEquals("From 0 to 250.", r.byField["percent"])
        assertEquals("Whole numbers only.", (t.check(t.initial() + mapOf("minutes" to "1.5", "percent" to "5")) as FormCheck.Problems).byField["minutes"])
        // A sleep schedule byte outside -128 to 255 would have been cut to a different number.
        val s = spec("SetSleepScheduleRequest")
        assertTrue(s.check(s.initial() + mapOf("slot" to "1", "schedule" to "1,300", "flag" to "0")) is FormCheck.Problems)
    }

    @Test
    fun anUnknownNotificationKindIsRefusedInsteadOfBecomingAReminder() {
        val s = spec("DismissNotificationRequest")
        assertTrue(s.check(s.initial() + mapOf("id" to "1", "type" to "9")) is FormCheck.Problems)
        assertTrue(s.check(s.initial() + mapOf("id" to "1", "type" to "")) is FormCheck.Problems)
    }

    @Test
    fun theBgFormSaysMgdlAndHasNoUnitMixUp() {
        val bg = spec("RemoteBgEntryRequest").fields.first { it.key == "bg" }
        assertEquals("mg/dL", bg.unit)
        assertTrue(bg.hint!!.contains("mg/dL"))
    }

    @Test
    fun riskIsSaidForTheMessagesThatChangeThings() {
        assertEquals(Risk.DELIVER, spec("InitiateBolusRequest").risk)
        assertEquals(Risk.DELIVER, spec("SetTempRateRequest").risk)
        assertEquals(Risk.DELIVER, spec("FillCannulaRequest").risk)
        assertEquals(Risk.READ, spec("IDPSettingsRequest").risk)
        for (s in FormCatalog.all.filter { it.risk != Risk.READ }) assertTrue(s.id, s.about.isNotBlank())
        assertTrue(spec("SetMaxBolusLimitRequest").warning!!.contains("safety limit"))
        assertTrue(spec("DeleteIDPRequest").warning!!.contains("cannot be undone"))
        assertNotNull(specialWarning("ActivateShelfModeRequest"))
        assertNull(specialWarning("TimeSinceResetRequest"))
    }

    @Test
    fun theMessageListLeavesOutWhatItAlwaysLeftOut() {
        val all = listOf(
            "currentStatus.TimeSinceResetRequest", "control.SetTempRateRequest", "authentication.CentralChallengeRequest",
            "historyLog.NonexistentLogRequest", "control.FactoryResetRequest", "control.FactoryResetBRequest",
            "NonexistentErrorRequest", "control.InitiateBolusRequest", "control.ActivateShelfModeRequest",
        )
        val entries = messageEntries(all)
        assertEquals(
            listOf("InitiateBolusRequest", "SetTempRateRequest", "ActivateShelfModeRequest", "TimeSinceResetRequest").toSet(),
            entries.map { it.name }.toSet(),
        )
        // Reading messages first, so the common ones are near the top, then those that change things.
        assertEquals(Risk.READ, entries.first().risk)
        assertEquals(Risk.CHANGE, entries.first { it.name == "ActivateShelfModeRequest" }.risk)
        assertEquals(Risk.DELIVER, entries.first { it.name == "SetTempRateRequest" }.risk)
    }

    @Test
    fun searchFindsByNameOrPlainTitle() {
        val entries = messageEntries(listOf("currentStatus.TimeSinceResetRequest", "control.SetTempRateRequest", "currentStatus.BasalIQStatusRequest"))
        assertEquals(1, searchEntries(entries, "temporary").size)
        assertEquals("SetTempRateRequest", searchEntries(entries, "settemp").single().name)
        assertEquals(1, searchEntries(entries, "basal iq").size)
        assertEquals(3, searchEntries(entries, "  ").size)
        assertEquals(0, searchEntries(entries, "zzz").size)
    }

    @Test
    fun namesAreReadable() {
        assertEquals("Time since reset", humanName("TimeSinceResetRequest"))
        assertEquals("Basal IQ status", humanName("BasalIQStatusRequest"))
        assertEquals("IDP segment", humanName("IDPSegmentRequest"))
        assertEquals("Alarm status", humanName("com.example.AlarmStatusRequest"))
        assertEquals("Current battery V2", humanName("CurrentBatteryV2Response"))
    }

    @Test
    fun theBolusIdFormsBuildTheirMessageFromOneNumber() {
        val spec = FormCatalog.bolusIdSpec(BolusPermissionReleaseRequest::class.java)!!
        val msg = (spec.check(mapOf("bolusId" to "42")) as FormCheck.Ready).message
        assertTrue(msg is BolusPermissionReleaseRequest)
        assertTrue(spec.check(mapOf("bolusId" to "")) is FormCheck.Problems)
        assertTrue(spec.check(mapOf("bolusId" to "x")) is FormCheck.Problems)
        assertNull(FormCatalog.bolusIdSpec(TimeSinceResetRequest::class.java))
        assertTrue(FormCatalog.isBolusIdMessage("currentStatus.BolusPermissionChangeReasonRequest"))
    }

    @Test
    fun theGenericFormChecksEveryArgumentWithoutThrowing() {
        val ctor = usableConstructors(SetTempRateRequest::class.java).first { it.parameterCount == 2 }
        val types = ctor.parameterTypes.toList()
        assertEquals("SetTempRateRequest(int, int)", formatDebugConstructorSignature(SetTempRateRequest::class.java, ctor))
        val ok = checkConstructorArgs(types, mapOf("arg1" to "30", "arg2" to "80"))
        assertEquals(ArgsCheck.Ready(listOf(30, 80)), ok)
        val bad = checkConstructorArgs(types, mapOf("arg1" to "", "arg2" to "x")) as ArgsCheck.Problems
        assertEquals(setOf("arg1", "arg2"), bad.byField.keys)
        val cancel = usableConstructors(CancelBolusRequest::class.java).first { it.parameterCount == 1 }
        val args = (checkConstructorArgs(cancel.parameterTypes.toList(), mapOf("arg1" to "7")) as ArgsCheck.Ready).args
        assertArrayEquals(CancelBolusRequest(7).getCargo(), (cancel.newInstance(*args.toTypedArray()) as CancelBolusRequest).getCargo())
    }

    @Test
    fun theGenericFormTypesBoolsEnumsAndInstants() {
        val fields = constructorFields(listOf(Boolean::class.javaPrimitiveType!!, DismissNotificationRequest.NotificationType::class.java, Instant::class.java, Byte::class.javaPrimitiveType!!))
        assertEquals(FieldKind.YES_NO, fields[0].kind)
        assertEquals(listOf("REMINDER", "ALERT", "ALARM", "CGM_ALERT"), fields[1].choices)
        assertEquals(FieldKind.TEXT, fields[2].kind)
        assertEquals(127L, fields[3].max)
        val check = checkConstructorArgs(
            listOf(Instant::class.java), mapOf("arg1" to "not a time"),
        ) as ArgsCheck.Problems
        assertTrue(check.byField["arg1"]!!.contains("2026"))
        val good = checkConstructorArgs(listOf(Instant::class.java), mapOf("arg1" to "100")) as ArgsCheck.Ready
        assertEquals(Instant.ofEpochSecond(100), good.args.single())
        assertFalse(isSupportedDebugConstructorType(ByteArray::class.java))
    }

    @Test
    fun historyLogRangesAreRequestedAsBefore() {
        // Up to 255 apart: one request from the end of the range.
        assertEquals(listOf(LogRequest(300, 100)), historyLogRequests(200, 300))
        assertEquals(listOf(LogRequest(255, 255)), historyLogRequests(0, 255))
        assertEquals(listOf(LogRequest(5, 0)), historyLogRequests(5, 5))
        // Longer: the old loop, one request for each 256.
        assertEquals(listOf(LogRequest(254, 255), LogRequest(255, 0)), historyLogRequests(0, 256))
        val long = historyLogRequests(1000, 2000)
        assertEquals(4, long.size)
        assertEquals(LogRequest(1254, 255), long.first())
        assertEquals(LogRequest(1999, 232), long.last())
        assertTrue(historyLogRequests(10, 5).isEmpty())
        assertTrue(historyLogChunkWords(4).startsWith("That is 4 requests"))
    }

    @Test
    fun theOldLoopAndTheNewOneAgree() {
        // The loop of the old page, written out as it was, against the new function.
        fun old(start: Long, end: Long): List<LogRequest> {
            val out = mutableListOf<LogRequest>()
            for (i in start..end step 256) {
                val count = if (i + 255 > end) (end - i).toInt() else 255
                out.add(LogRequest(i + count - 1, count))
            }
            return out
        }
        for ((s, e) in listOf(0L to 256L, 0L to 1000L, 5L to 2000L, 100L to 5100L, 0L to 5000L)) assertEquals("$s..$e", old(s, e), historyLogRequests(s, e))
    }
}
