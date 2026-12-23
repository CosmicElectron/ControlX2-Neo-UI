package com.jwoglom.controlx2.wander

import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.Messages
import com.jwoglom.pumpx2.pump.messages.request.control.*
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Random

/** The pump of [AppWanderTest] must not fall over itself, or its faults look like the app's. */
class PretendedPumpTest {
    @Test
    fun answersEveryQuestionItKnowsWithTheRightKindOfAnswer() {
        val withContent = listOf(
            SetTempRateRequest(60, 150), StopTempRateRequest(), SetMaxBolusLimitRequest(12_000), SetMaxBasalLimitRequest(5_000),
            ChangeControlIQSettingsRequest(false, 170, 45), CancelBolusRequest(7), BolusPermissionReleaseRequest(7),
            InitiateBolusRequest(1500, 7, 0, 0, 0, 0, 0, 0),
        )
        withContent.forEach { request ->
            listOf(false, true).forEach { assertEquals(request.responseClass, PretendedPump(Random(1)) { 0 }.answer(request, it)!!.first().javaClass) }
        }
        val silent = mutableListOf<String>()
        Messages.values().map { it.request().javaClass }.distinct().forEach { c ->
            val request = runCatching { c.getDeclaredConstructor().newInstance() as Message }.getOrNull()
            if (request?.cargo == null) return@forEach // it is nothing without what goes into it
            listOf(false, true).forEach { refuses ->
                val pump = PretendedPump(Random(1)) { 0 }
                val answer = runCatching { pump.answer(request, refuses) }.getOrElse { throw AssertionError("$c, refuses $refuses", it) }
                if (answer == null) silent += c.simpleName else assertEquals(request.responseClass, answer.first().javaClass)
            }
        }
        println("No answer to: ${silent.distinct()}")
    }
}
