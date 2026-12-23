package com.jwoglom.controlx2.presentation.screens.sections.components

import com.jwoglom.controlx2.presentation.screens.sections.components.home.alertNotice
import com.jwoglom.controlx2.presentation.screens.sections.components.home.pumpAlerts
import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.FakeProfilePump
import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.ProfileValue
import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.SegmentDraft
import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.addSegment
import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.modifySegment
import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.values
import com.jwoglom.controlx2.shared.alerts.AlertKind
import com.jwoglom.controlx2.shared.alerts.alertEntries
import com.jwoglom.controlx2.shared.alerts.heard
import com.jwoglom.controlx2.shared.profiles.PumpProfile
import com.jwoglom.controlx2.shared.profiles.SegmentValues
import com.jwoglom.controlx2.shared.profiles.toProfiles
import com.jwoglom.controlx2.shared.PumpMessageSerializer
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.NotificationBundle
import com.jwoglom.pumpx2.pump.messages.request.control.SetIDPSegmentRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMAlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ReminderStatusResponse
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Every alert bit from the bytes to the card, Home and the tab, and the profile editor to the bytes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PumpBytesTest {
    private fun bytes(bit: Int) = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(1L shl bit).array()

    @Test
    fun everyBitGetsToTheCardAndToHome() {
        val kinds: List<Pair<AlertKind, () -> Message>> = listOf(
            AlertKind.ALERT to { AlertStatusResponse() }, AlertKind.ALARM to { AlarmStatusResponse() },
            AlertKind.CGM_ALERT to { CGMAlertStatusResponse() }, AlertKind.REMINDER to { ReminderStatusResponse() },
        )
        val bad = mutableListOf<String>()
        // The library names no alert 31 and no glucose alert 54, so there is nothing to show for them (see alerts-cgm.md).
        val unnamed = setOf(AlertKind.ALERT to 31, AlertKind.CGM_ALERT to 54)
        for ((kind, make) in kinds) for (bit in 0..63) {
            if (kind to bit in unnamed) continue
            val m = make().also { it.parse(bytes(bit)) }
            // as it travels from the service to the page
            val arrived = PumpMessageSerializer.fromBytes(PumpMessageSerializer.toBytes(m))
            val bundle = NotificationBundle().heard(arrived)
            val cards = alertEntries(bundle.get())
            val home = pumpAlerts(bundle)
            if (cards.size != 1 || cards[0].kind != kind || cards[0].title.isBlank() || cards[0].line.isBlank()) bad += "$kind $bit: card $cards"
            if (home.size != 1 || alertNotice(home) == null) bad += "$kind $bit: home"
        }
        assertEquals(emptyList<String>(), bad)
    }

    private fun round(r: SetIDPSegmentRequest) = SetIDPSegmentRequest().also { it.parse(r.cargo) }

    @Test
    fun theLongestProfileFromTheFieldToTheBytes() {
        val long = PumpProfile(
            5, 0, "Sixteen", true, 300, true,
            List(16) { SegmentValues(it * 90 + if (it == 15) 89 else 0, 700 + it, 12_000, 110, 54) },
        )
        val read = FakeProfilePump(long).manager().toProfiles()!!.single()
        assertEquals(long, read)
        val to = SegmentDraft(read.segments[15], read.segments[15].start, isNew = false)
            .type(ProfileValue.BASAL, "0,825").type(ProfileValue.CARB_RATIO, "7,5")
            .type(ProfileValue.CORRECTION, "2,9").type(ProfileValue.TARGET, "6,4").values(GlucoseUnit.MMOL)!!
        val sent = round(read.modifySegment(15, to))
        assertEquals(SegmentValues(1439, 825, 7_500, 115, 52), sent.values())
        assertEquals(15, sent.segmentIndex)
        assertEquals(5, sent.idpId)
        // id, slot, id, index, operation, then start 1439 = 0x059F, 825 = 0x0339, 7500, 115, 52, mask
        println("SECOND LOOK bytes ${sent.cargo.joinToString(" ") { "%02x".format(it) }}")
        assertArrayEquals(read.modifySegment(15, to).cargo, sent.cargo)
    }

    @Test
    fun theShortestProfileFromTheFieldToTheBytes() {
        val short = PumpProfile(3, 0, "A", true, 300, true, listOf(SegmentValues(0, 700, 12_000, 120, 54)))
        val read = FakeProfilePump(short).manager().toProfiles()!!.single()
        // only the basal changes: the target 120 shows as 6.7 and must stay 120
        val to = SegmentDraft(read.segments[0], 0, isNew = false).type(ProfileValue.BASAL, "0,7").values(GlucoseUnit.MMOL)!!
        assertEquals(short.segments[0], to)
        val more = SegmentDraft(read.segments[0], 0, isNew = false).type(ProfileValue.BASAL, "0,75").values(GlucoseUnit.MMOL)!!
        val sent = round(read.modifySegment(0, more))
        assertEquals(SegmentValues(0, 750, 12_000, 120, 54), sent.values())
        assertEquals(1, sent.statusId)
        val added = round(read.addSegment(more.copy(start = 1439)))
        assertEquals(1439, added.profileStartTime)
        assertEquals(31, added.statusId)
    }

    @Test
    fun everyMmolValueComesBackAsItWasTyped() {
        for (v in listOf(ProfileValue.TARGET to 39..138, ProfileValue.CORRECTION to 1..333)) for (t in v.second) {
            val text = "${t / 10},${t % 10}"
            val d = SegmentDraft(null, 0, isNew = true).type(v.first, text)
            val raw = (d.read(v.first, GlucoseUnit.MMOL) as com.jwoglom.controlx2.presentation.screens.sections.components.profiles.Typed.Number).raw
            assertEquals(text.replace(',', '.'), com.jwoglom.controlx2.presentation.screens.sections.components.profiles.numberText(v.first, raw, GlucoseUnit.MMOL))
        }
    }
}
