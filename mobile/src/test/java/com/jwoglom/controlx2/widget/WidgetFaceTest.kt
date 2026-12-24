package com.jwoglom.controlx2.widget

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.shared.design.GlucoseRange
import com.jwoglom.controlx2.shared.design.GlucoseTrend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What the widget says in each state: the words and rules of the pump's notification, from the same data. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class WidgetFaceTest {
    private val states = WidgetStates()
    private fun face(name: String) = states.all.first { it.first == name }.second()

    @Test
    fun aReadingHasItsNumberItsArrowItsZoneAndItsAge() {
        val f = face("in range")
        assertEquals(Kind.READING, f.kind)
        assertEquals("7.2", f.figure)
        assertEquals(GlucoseRange.IN_RANGE, f.range)
        assertEquals(GlucoseTrend.RISING_SLOWLY, f.trend)
        assertEquals(listOf("3 min ago"), f.under)
        assertEquals(Tone.MUTED, f.underTone)
        assertEquals("1.85", f.onBoard)
        assertEquals("on board", f.onBoardLabels.first())
        assertNotNull(f.chart)
    }

    /** As in the notification: never without the age, and never of a reading that is not of now. */
    @Test
    fun theChangeStandsWithTheAgeOfAReadingOfNow() {
        for ((name, make) in states.readings + states.notices) {
            val f = make()
            val change = f.underWithChange ?: continue
            assertEquals(name, states.last!!.card.glucose!!.under, change)
            assertTrue("$name: $change", change.endsWith(" · " + f.under.single()))
            assertNotNull(name, f.range)
            assertEquals(name, Tone.MUTED, f.underTone)
        }
        assertTrue(face("in range").underWithChange!!.matches(Regex("[+−±][0-9.]+ · 3 min ago")))
        for (name in listOf("old reading", "a time that is off", "LOW, below the scale", "HIGH, above the scale", "an alarm", "no sensor")) assertNull(name, face(name).underWithChange)
    }

    @Test
    fun theZoneFollowsTheNumber() {
        assertEquals(GlucoseRange.HIGH, face("high, rising fast").range.let { if (it == GlucoseRange.VERY_HIGH) GlucoseRange.HIGH else it })
        assertEquals(GlucoseRange.LOW, face("low, falling").range)
    }

    @Test
    fun lowAndHighStandAsWords() {
        assertEquals("LOW", face("LOW, below the scale").figure)
        assertEquals("HIGH", face("HIGH, above the scale").figure)
        assertEquals("178", face("mg/dL").figure)
    }

    @Test
    fun anOldReadingIsGreyAndSaysSo() {
        val f = face("old reading")
        assertNull("not the colour of a zone", f.range)
        assertEquals("Old reading, 27 min ago", f.under.first())
        assertEquals("27 min ago", f.under.last())
        assertEquals(Tone.OLD, f.underTone)
        assertTrue(f.spoken, f.spoken.contains("old reading"))
        assertTrue(f.spoken, f.spoken.contains("27 min ago"))
    }

    @Test
    fun aTimeThatIsOffIsNotTakenForNow() {
        val f = face("a time that is off")
        assertNull(f.range)
        assertEquals(listOf("Time unclear"), f.under)
    }

    @Test
    fun noSensorMakesInsulinOnBoardTheLargeNumber() {
        val f = face("no sensor")
        assertEquals(Kind.ON_BOARD, f.kind)
        assertEquals("1.85", f.figure)
        assertEquals("u", f.figureUnit)
        assertEquals("insulin on board", f.under.first())
        assertNull(f.chart)
    }

    @Test
    fun aSensorThatStartsSaysWhyBesideInsulinOnBoard() {
        val f = face("sensor starts")
        assertEquals(Kind.ON_BOARD, f.kind)
        assertEquals("Sensor starting up", f.besideNote)
    }

    @Test
    fun outOfReachIsSaidAndNoNumberStandsInItsPlace() {
        val f = face("out of reach")
        assertEquals(Kind.NOTICE, f.kind)
        assertEquals("Pump out of reach", f.title)
        assertTrue(f.line!!, f.line!!.startsWith("Last heard at "))
        assertEquals(Tone.WARNING, f.tone)
        assertNull(f.figure)
    }

    @Test
    fun whatTheLinkIsDoingIsSaid() {
        assertEquals("Bluetooth is off", face("Bluetooth is off").title)
        assertEquals("Pair the pump again", face("pair again").title)
        assertEquals("Looking for the pump", face("looking for the pump").title)
        assertEquals("Connected to the pump", face("just connected").title)
        assertEquals(Tone.ACCENT, face("just connected").tone)
    }

    @Test
    fun anAlarmStandsInRedUnderTheNumberOrInItsPlace() {
        val withNumber = face("an alarm")
        assertEquals(Kind.READING, withNumber.kind)
        assertEquals(listOf("Occlusion"), withNumber.under)
        assertEquals(Tone.ALARM, withNumber.underTone)
        val withoutNumber = face("an alarm, no sensor")
        assertEquals(Kind.NOTICE, withoutNumber.kind)
        assertEquals(Tone.ALARM, withoutNumber.tone)
        assertEquals("Pump too hot or too cold +1", withoutNumber.title)
        assertEquals(listOf("Insulin is stopped"), face("insulin stopped").under)
    }

    /** Grey alone does not say that a number is old. */
    @Test
    fun anOldNumberBesideAnAlarmHasItsAgeOrIsNotThere() {
        val old = face("an alarm, old reading")
        for (scale in listOf(1f, 1.3f, 2f)) {
            val shade = WidgetShade(true, scale)
            shade.set()
            val letters = WidgetLetters(shade.app)
            for (room in Room.entries) {
                val shown = shownAt(old, room.size, letters)
                if (shown.kind == Kind.NOTICE) assertEquals("Occlusion", shown.title)
                else assertEquals("x$scale $room", "Occlusion, 27 min ago", look(shown, room.size, letters).under!!.replace("\n", ", "))
                assertEquals("a current one stays", Kind.READING, shownAt(face("an alarm"), room.size, letters).kind)
            }
            assertEquals("x$scale", Kind.READING, shownAt(old, Room.PIXEL_4X1.size, letters).kind)
        }
    }

    @Test
    fun beforeTheServiceHasSpokenAndAfterItEndedThereIsNoNumber() {
        val waiting = face("no reading yet (after a restart)")
        assertEquals(Kind.NOTICE, waiting.kind)
        assertEquals("No reading yet", waiting.title)
        assertNull(waiting.figure)
        val ended = face("the app has ended")
        assertEquals("Pump not connected", ended.title)
        assertEquals("Open the app to go on", ended.line)
        assertNull(ended.figure)
    }

    @Test
    fun noWordIsLongerThanItNeedsToBeOrShoutsOrIsEmpty() {
        for ((name, make) in states.all) {
            val f = make()
            val words = listOfNotNull(f.title, f.line, f.besideNote) + f.under + f.onBoardLabels
            for (w in words) {
                assertFalse("$name: \"$w\"", w.isBlank() || w.contains('!') || w.contains("—") || w.contains("–"))
            }
            assertTrue("$name says nothing to a screen reader", f.spoken.isNotBlank())
        }
    }

    /** The widget and the closed notification are made from one card, so they say the same: the same words, numbers and colours. */
    @Test
    fun itNeverDisagreesWithTheNotification() {
        for ((name, make) in states.all) {
            states.forget()
            val f = make()
            val card = states.last?.card ?: continue
            val glucose = card.glucose
            when {
                card.trouble != null && (card.headline != null || glucose == null) -> assertEquals("$name: the alarm", card.trouble!!.title, f.title)
                card.headline != null -> {
                    assertEquals("$name: the headline stands before the numbers", Kind.NOTICE, f.kind)
                    assertEquals(name, card.headline, f.title)
                    assertEquals(name, card.subline, f.line)
                }
                glucose != null -> {
                    assertEquals(name, Kind.READING, f.kind)
                    assertEquals(name, glucose.text, f.figure)
                    assertEquals("$name: the zone is that of the card, grey when it is not of now", glucose.range, f.range)
                    assertEquals(name, glucose.trend, f.trend)
                    assertEquals(name, card.onBoard, f.onBoard)
                    assertEquals("$name: its age", card.trouble == null || !glucose.isCurrent, f.under.any { it.endsWith(glucose.age.orEmpty()) || it == glucose.state })
                }
                else -> {
                    assertEquals(name, Kind.ON_BOARD, f.kind)
                    assertEquals(name, card.onBoard ?: "--", f.figure)
                }
            }
        }
    }
}
