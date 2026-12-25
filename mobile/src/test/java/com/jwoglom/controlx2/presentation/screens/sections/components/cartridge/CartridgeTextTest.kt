package com.jwoglom.controlx2.presentation.screens.sections.components.cartridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

/** What the cartridge pages say. */
class CartridgeTextTest {
    private val now = Instant.parse("2026-12-22T04:00:00Z")

    private fun all(c: StepCopy) = (listOf(c.title, c.text) + c.numbered).joinToString(" ").lowercase()

    // CRT-D6
    @Test
    fun theGuideSaysToDisconnectBeforeTheCartridgeAndTheTubing() {
        val disconnect = tslimGuide.indexOfFirst { it.title.lowercase().contains("off your body") }
        val change = tslimGuide.indexOfFirst { it.title.lowercase().contains("change the cartridge") }
        assertTrue(disconnect in 0 until change)
        assertTrue(DISCONNECT_TITLE.lowercase().contains("disconnect"))
    }

    @Test
    fun theGuideKeepsMenuPathsOnThePump() {
        assertTrue(tslimGuide.any { it.path == "Options, then Load, then Change Cartridge" })
        assertTrue(tslimGuide.any { it.path == "Options, then Load, then Fill Tubing" })
        assertTrue(tslimGuide.any { it.path == "Options, then Load, then Fill Cannula" })
        assertTrue(TSLIM_GUIDE_FIRST.contains("user guide"))
    }

    /** User guide 6.3 and 6.4. Holding the pump's button is how a Mobi fills its tubing. */
    @Test
    fun theGuideFillsTheTubingWithStartAndStop() {
        val fill = tslimGuide.first { it.title == "Fill the tubing" }.text
        assertFalse(fill, fill.contains("button"))
        assertTrue(fill.indexOf("Connect the tubing") < fill.indexOf("tap Start"))
        assertTrue(fill, fill.contains("until you tap Stop") && fill.contains("3 drops"))
        val change = tslimGuide.first { it.title == "Change the cartridge" }.text
        assertTrue(change, change.contains("slide the new one on") && change.contains("unlock"))
        assertFalse("the tubing goes on after the cartridge", change.contains("tubing"))
    }

    /** When the pump's word does not come, the page says so and nothing else. */
    @Test
    fun aWaitWithoutAnEndClaimsNothing() {
        assertTrue(changeCopy(ChangeStep.WAITING, overdue = true).text.contains("Do not touch the cartridge"))
        assertTrue(changeCopy(ChangeStep.DETECTING, 60, overdue = true).title.contains("not confirmed"))
        val fill = all(cannulaCopy(CannulaStep.FILLING, 3, resumed = false, overdue = true))
        assertTrue(fill, fill.contains("asked for 0.3 units") && fill.contains("not known"))
        assertFalse(fill, fill.contains("were sent"))
        assertFalse(all(cannulaCopy(CannulaStep.FILLING, 3, resumed = false, silent = true)).contains("were sent"))
        val leave = leaveWords(Workflow.FILL_CANNULA, LeaveRule(true, false), Insulin.STOPPED, filling = true, unsure = true).text
        assertTrue(leave, leave.contains("does not know") && !leave.contains("keeps filling"))
    }

    /** The button is under the words on an upright phone and beside them on one on its side. */
    @Test
    fun noStepSaysWhereItsButtonIs() {
        val steps = listOf(true, false).flatMap { late ->
            ChangeStep.entries.map { changeCopy(it, overdue = late) } + CannulaStep.entries.map { cannulaCopy(it, 3, resumed = false, overdue = late) } +
                TubingStep.entries.flatMap { step -> FillLook.entries.map { tubingCopy(step, it, late) } }
        }
        for (step in steps) assertFalse(all(step), Regex("\\b(below|above)\\b").containsMatchIn(all(step)))
    }

    @Test
    fun theGuideHasNoInternalNames() {
        val words = tslimGuide.joinToString(" ") { it.title + it.text }
        listOf("MOBI", "TSLIM", "Request", "_").forEach { assertFalse(words, words.contains(it)) }
    }

    // CRT-D10
    @Test
    fun everyLastStepSaysInsulinIsStillStopped() {
        assertTrue(all(changeCopy(ChangeStep.DONE)).contains("still stopped"))
        assertTrue(all(tubingCopy(TubingStep.DONE, FillLook.RELEASED)).contains("still stopped"))
        assertTrue(all(cannulaCopy(CannulaStep.DONE, 3, resumed = false)).contains("still stopped"))
        assertEquals("Insulin is running", cannulaCopy(CannulaStep.DONE, 3, resumed = true).title)
    }

    @Test
    fun theCannulaTextSaysTheAmountThatWasSent() {
        assertTrue(cannulaCopy(CannulaStep.FILLING, 7, false).text.contains("0.7 units"))
        assertTrue(cannulaCopy(CannulaStep.DONE, 12, false).text.contains("1.2 units"))
        assertTrue(cannulaCopy(CannulaStep.FILLING, 7, false).text.contains("cannot stop"))
    }

    @Test
    fun tubingSaysWhatToDoWithTheButton() {
        assertTrue(tubingCopy(TubingStep.FILLING, FillLook.NOT_YET).title.contains("Hold"))
        assertTrue(tubingCopy(TubingStep.FILLING, FillLook.HOLDING).title.contains("holding"))
        assertTrue(tubingCopy(TubingStep.FILLING, FillLook.RELEASED).title.contains("drop"))
        assertTrue(all(tubingCopy(TubingStep.START, FillLook.NOT_YET)).contains("off your body"))
        assertTrue(all(tubingCopy(TubingStep.EXITING, FillLook.RELEASED, unconfirmed = true)).contains("has not"))
    }

    @Test
    fun stoppingFirstExplainsBasalIq() {
        assertTrue(stopInsulinCopy("Filling", Insulin.PAUSED_BY_BASAL_IQ).text.contains("Basal-IQ"))
        assertFalse(stopInsulinCopy("Filling", Insulin.RUNNING).text.contains("Basal-IQ"))
    }

    @Test
    fun theCartridgeIsNeverSaidToComeOutBeforeTheSwapStep() {
        ChangeStep.entries.filter { it != ChangeStep.SWAP }.forEach {
            assertFalse(it.name, all(changeCopy(it)).contains("take out the old"))
        }
        assertTrue(all(changeCopy(ChangeStep.SWAP)).contains("take out the old"))
    }

    @Test
    fun menuRowsExplainThemselves() {
        val open = menuRow(Workflow.FILL_TUBING, null)
        assertEquals("Fill the new tubing, off your body", menuRowText(Workflow.FILL_TUBING, open, null))
        val shut = menuRow(Workflow.FILL_CANNULA, Workflow.FILL_TUBING)
        assertEquals("Finish fill tubing first.", menuRowText(Workflow.FILL_CANNULA, shut, Workflow.FILL_TUBING))
        val going = menuRow(Workflow.FILL_TUBING, Workflow.FILL_TUBING)
        assertTrue(menuRowText(Workflow.FILL_TUBING, going, Workflow.FILL_TUBING).contains("Not finished"))
    }

    // CRT-D8, CRT-D10
    @Test
    fun leavingSaysWhatThePumpIsLeftIn() {
        val exit = LeaveRule(ask = true, sendExit = true)
        assertTrue(leaveWords(Workflow.CHANGE_CARTRIDGE, exit, Insulin.STOPPED).text.contains("stays stopped"))
        assertEquals("End the tubing fill?", leaveWords(Workflow.FILL_TUBING, exit, Insulin.STOPPED).title)
        assertEquals("End cartridge change", leaveWords(Workflow.CHANGE_CARTRIDGE, exit, Insulin.STOPPED).confirm)
        assertTrue(leaveWords(Workflow.FILL_CANNULA, LeaveRule(true, false), Insulin.STOPPED, filling = true).text.contains("cannot stop"))
        assertTrue(leaveWords(Workflow.FILL_TUBING, LeaveRule(true, false), Insulin.STOPPED).title.contains("insulin stopped"))
        assertFalse(leaveWords(Workflow.FILL_TUBING, exit, Insulin.RUNNING).text.contains("stays stopped"))
    }

    @Test
    fun fillsAreDatedInPeoplesWords() {
        assertEquals("just now", fillAgo(now.minusSeconds(20), now))
        assertEquals("14 min ago", fillAgo(now.minusSeconds(14 * 60), now))
        assertEquals("5 h ago", fillAgo(now.minusSeconds(5 * 3600 + 60), now))
        assertEquals("1 day ago", fillAgo(now.minusSeconds(30 * 3600), now))
        assertEquals("3 days ago", fillAgo(now.minusSeconds(3 * 86400 + 600), now))
        assertEquals("Tue 22 Dec, 3:05 pm", fillDate(Instant.parse("2026-12-22T15:05:00Z"), ZoneId.of("UTC")))
        assertEquals("0.30 u", fillUnits(0.3f))
        assertEquals("287 u", cartridgeUnits(286.6f))
    }

    @Test
    fun theNewestFillOfEachKindWins() {
        val events = listOf(
            FillEvent(FillKind.CARTRIDGE, now.minusSeconds(5 * 86400), 280f),
            FillEvent(FillKind.CARTRIDGE, now.minusSeconds(2 * 86400), 290f),
            FillEvent(FillKind.CANNULA, now.minusSeconds(3600), 0.3f),
        )
        val last = lastFills(events)
        assertEquals(290f, last.getValue(FillKind.CARTRIDGE).units)
        assertEquals(0.3f, last.getValue(FillKind.CANNULA).units)
        assertFalse(last.containsKey(FillKind.TUBING))
    }
}
