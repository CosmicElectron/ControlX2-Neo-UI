package com.jwoglom.controlx2.presentation.screens.sections.components.profiles

import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import androidx.lifecycle.MutableLiveData
import com.jwoglom.controlx2.shared.profiles.ProfilesReader.Phase
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.builders.IDPManager
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ProfileStatusResponse
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import com.jwoglom.controlx2.shared.profiles.idpManagerAfter
import com.jwoglom.controlx2.shared.profiles.ProfilesReader
import com.jwoglom.controlx2.shared.profiles.GIVE_UP_MS

/** Reading the profiles is what sends them to the user's own server, so what is asked for has to stay the same. */
@OptIn(ExperimentalCoroutinesApi::class)
class ProfilesReaderTest {
    private val sent = mutableListOf<String>()
    private val asked = mutableListOf<Message>()
    private val store = MutableLiveData<IDPManager?>(IDPManager())
    private var connected = true
    private var time = Instant.parse("2026-01-05T08:00:00Z")
    private lateinit var reader: ProfilesReader

    @Before
    fun setUp() = ArchTaskExecutor.getInstance().setDelegate(object : TaskExecutor() {
        override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
        override fun postToMainThread(runnable: Runnable) = runnable.run()
        override fun isMainThread() = true
    })

    @After
    fun tearDown() = ArchTaskExecutor.getInstance().setDelegate(null)

    private fun TestScope.reader() = ProfilesReader(backgroundScope, store, { type, messages ->
        sent += "$type " + messages.joinToString { it.javaClass.simpleName + it.cargo.joinToString(",", "(", ")") }
        asked += messages
    }, { connected }, { time }).also { reader = it }

    /** The pump answers everything it was asked since the last time. */
    private fun answer(pump: FakeProfilePump, only: (Message) -> Boolean = { true }) {
        val messages = asked.filter(only)
        asked.clear()
        for (m in messages) receive(pump.answer(m)!!)
    }

    private fun receive(message: Message) {
        store.value = idpManagerAfter(store.value, message)
        reader.onStoreChanged()
    }

    @Test
    fun openingAsksForEverythingOnceAndInOrder() = runTest(StandardTestDispatcher()) {
        val pump = FakeProfilePump()
        val r = reader()
        r.read(SendType.STANDARD)
        repeat(6) {
            runCurrent()
            answer(pump)
            advanceTimeBy(251)
        }
        assertEquals(
            listOf(
                "STANDARD ProfileStatusRequest()",
                "STANDARD IDPSettingsRequest(0), IDPSettingsRequest(1)",
                "STANDARD IDPSegmentRequest(0,0), IDPSegmentRequest(0,1), IDPSegmentRequest(0,2), IDPSegmentRequest(0,3), IDPSegmentRequest(1,0)",
            ),
            sent,
        )
        assertEquals(Phase.IDLE, r.phase)
        assertEquals(2, r.profiles!!.size)
        assertEquals(time, r.readAt)
    }

    @Test
    fun everyOpeningAndEveryPullReadsAllAgain() = runTest(StandardTestDispatcher()) {
        val pump = FakeProfilePump()
        val r = reader()
        for (type in listOf(SendType.STANDARD, SendType.BUST_CACHE, SendType.STANDARD)) {
            sent.clear()
            r.read(type)
            repeat(6) {
                runCurrent()
                answer(pump)
                advanceTimeBy(251)
            }
            assertEquals(listOf("$type ProfileStatusRequest()", "STANDARD IDPSettingsRequest(0), IDPSettingsRequest(1)"), sent.take(2))
            assertEquals(3, sent.size)
            assertEquals(Phase.IDLE, r.phase)
        }
    }

    @Test
    fun theOldProfilesStayWhileNewOnesAreOnTheirWay() = runTest(StandardTestDispatcher()) {
        store.value = FakeProfilePump().manager()
        val r = reader()
        assertEquals(2, r.profiles!!.size)
        assertNull("read before this page was open", r.readAt)
        r.read(SendType.BUST_CACHE)
        runCurrent()
        assertNull(store.value)
        assertEquals(Phase.READING, r.phase)
        assertEquals(2, r.profiles!!.size)
    }

    @Test
    fun aRequestWithoutAnAnswerIsRepeatedAfterSecondsNotFourTimesASecond() = runTest(StandardTestDispatcher()) {
        val pump = FakeProfilePump()
        val r = reader()
        r.read(SendType.STANDARD)
        runCurrent()
        answer(pump)
        advanceTimeBy(300)
        // One of the two answers gets lost.
        answer(pump) { it.cargo.contentEquals(byteArrayOf(0)) }
        advanceTimeBy(3_000)
        assertEquals(3, sent.size)
        assertEquals("the segments of the one that came", "STANDARD IDPSegmentRequest(0,0), IDPSegmentRequest(0,1), IDPSegmentRequest(0,2), IDPSegmentRequest(0,3)", sent[2])
        advanceTimeBy(1_000)
        assertEquals("STANDARD IDPSettingsRequest(1)", sent[3])
    }

    @Test
    fun aSilentPumpIsSaidToBeSilent() = runTest(StandardTestDispatcher()) {
        val r = reader()
        r.read(SendType.STANDARD)
        advanceTimeBy(GIVE_UP_MS - 1_000)
        assertEquals(Phase.READING, r.phase)
        advanceTimeBy(1_500)
        assertEquals(Phase.NO_ANSWER, r.phase)
        assertEquals("asked every four seconds, and then no more", 5, sent.size)
        advanceTimeBy(30_000)
        assertEquals(5, sent.size)

        r.tick()
        runCurrent()
        assertEquals("a minute later it tries again", Phase.READING, r.phase)
        assertEquals(6, sent.size)
    }

    @Test
    fun withoutAPumpNothingIsSentAndNothingIsLost() = runTest(StandardTestDispatcher()) {
        store.value = FakeProfilePump().manager()
        connected = false
        val r = reader()
        r.read(SendType.BUST_CACHE)
        runCurrent()
        assertTrue(sent.isEmpty())
        assertNotNull(store.value)
        assertEquals(Phase.IDLE, r.phase)
        assertEquals(2, r.profiles!!.size)
    }

    @Test
    fun losingThePumpHalfWayEndsTheReading() = runTest(StandardTestDispatcher()) {
        val r = reader()
        r.read(SendType.STANDARD)
        runCurrent()
        connected = false
        advanceTimeBy(300)
        assertEquals(Phase.IDLE, r.phase)
        assertEquals(1, sent.size)
    }

    @Test
    fun aSwitchOfProfileIsReadByItself() = runTest(StandardTestDispatcher()) {
        val pump = FakeProfilePump()
        val r = reader()
        r.read(SendType.STANDARD)
        repeat(6) { runCurrent(); answer(pump); advanceTimeBy(251) }
        sent.clear()

        pump.activate(1)
        receive(ProfileStatusResponse(2, 1, 0, -1, -1, -1, -1, 0))
        repeat(6) { runCurrent(); answer(pump); advanceTimeBy(251) }
        assertEquals("STANDARD IDPSettingsRequest(1), IDPSettingsRequest(0)", sent.first())
        assertEquals(listOf(1, 0), r.profiles!!.map { it.id })
        assertTrue(r.profiles!!.first().isActive)
    }

    @Test
    fun anOpenPageReadsAgainNowAndThen() = runTest(StandardTestDispatcher()) {
        val pump = FakeProfilePump()
        val r = reader()
        r.read(SendType.STANDARD)
        repeat(6) { runCurrent(); answer(pump); advanceTimeBy(251) }
        sent.clear()
        time = time.plusSeconds(240)
        r.tick()
        runCurrent()
        assertTrue(sent.isEmpty())
        time = time.plusSeconds(61)
        r.tick()
        runCurrent()
        assertEquals(listOf("STANDARD ProfileStatusRequest()"), sent)
    }

    @Test
    fun leavingThePageStopsTheAsking() = runTest(StandardTestDispatcher()) {
        val r = reader()
        r.read(SendType.STANDARD)
        runCurrent()
        r.stop()
        advanceTimeBy(20_000)
        assertEquals(1, sent.size)
        assertFalse(r.phase == Phase.READING)
        r.read(SendType.STANDARD)
        runCurrent()
        assertEquals("and coming back starts it again", 2, sent.size)
    }
}
