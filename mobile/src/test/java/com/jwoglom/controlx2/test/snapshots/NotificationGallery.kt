package com.jwoglom.controlx2.test.snapshots

import android.app.Notification
import android.os.Build
import android.os.Looper
import com.jwoglom.controlx2.presentation.pump.PhoneBolus
import com.jwoglom.controlx2.test.snapshots.NotificationShade.Form
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Every notification of the app, as Android's shade draws it: closed, open, and over another app. They are made by the same code as on
 * the phone. The sheets are `src/test/snapshots/gallery/notify-<name>.png`.
 *
 * Record: `./gradlew :mobile:recordRoborazziDebug --tests "*NotificationGallery*"`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h923dp-420dpi")
class NotificationGallery {
    private val states = NotificationStates()
    private val pumpStates get() = states.pumpStates
    private val bolusStates get() = states.bolusStates
    private val questions get() = states.questions
    private val results get() = states.results

    @After
    fun cleanUp() {
        PhoneBolus.approval = null
        // No page here has read this change. Left lying, it keeps every page that is drawn after it in this process from coming to rest.
        shadowOf(Looper.getMainLooper()).idle()
    }

    // --- The sheets ----------------------------------------------------------------------------------------------------------------

    private fun sheet(name: String, states: List<Pair<String, () -> Notification>>, shade: NotificationShade, forms: List<Form>, perColumn: Int) {
        shade.set()
        val columns = states.chunked(perColumn).map { some ->
            shade.dark to some.flatMap { (label, make) ->
                val n = make()
                forms.map { form -> "$label, ${form.name.lowercase().replace('_', ' ')}" to shade.picture(n, form) }
            }
        }
        NotificationShade.sheet("notify-$name", columns)
    }

    private fun inBoth(name: String, states: List<Pair<String, () -> Notification>>, forms: List<Form>, perColumn: Int) {
        sheet("$name-dark", states, NotificationShade(true), forms, perColumn)
        sheet("$name-light", states, NotificationShade(false), forms, perColumn)
    }

    private val both = listOf(Form.CLOSED, Form.OPEN)
    private val all = listOf(Form.HEADS_UP, Form.CLOSED, Form.OPEN)

    @Test fun pumpCards() = inBoth("pump", pumpStates, both, 2)
    @Test fun bolusCards() = inBoth("bolus", bolusStates, both, 3)
    /** With the older templates of Android, which leave less height. */
    @Config(sdk = [26, 28, 30])
    @Test fun olderAndroid() {
        val some = pumpStates.filter { it.first in listOf("in range", "high, rising fast", "out of reach", "a Mobi", "a Mobi out of reach") } +
            bolusStates.filter { it.first in listOf("delivering", "not stopped", "no answer") } + questions.take(2) + results.filter { it.first in listOf("delivered", "stopped by an alarm", "not known") }
        sheet("android-${Build.VERSION.SDK_INT}", some, NotificationShade(false), all, 3)
    }

    @Test fun questionCards() = inBoth("question", questions, all, 1)
    @Test fun resultCards() = inBoth("result", results, all, 2)
    @Test fun noticeCards() = inBoth("notice", states.notices, all, 3)
    @Test fun noticeCardsSmall() = sheet("notice-small-phone", states.notices, NotificationShade(true, widthDp = 360), all, 3)
    @Test fun noticeCardsLarge() = sheet("notice-large-text", states.notices, NotificationShade(false, fontScale = 1.3f), all, 3)
    @Test fun noticeCardsVeryLarge() = sheet("notice-very-large-text", states.notices, NotificationShade(true, widthDp = 360, fontScale = 2.0f), all, 3)
    @Config(sdk = [26, 30])
    @Test fun noticeCardsOlderAndroid() = sheet("notice-android-${Build.VERSION.SDK_INT}", states.notices, NotificationShade(false), all, 3)

    @Test fun nightCards() = inBoth("night", states.nights, all, 3)
    @Test fun nightCardsSmall() = sheet("night-small-phone", states.nights, NotificationShade(true, widthDp = 360), all, 3)
    @Test fun nightCardsLarge() = sheet("night-large-text", states.nights, NotificationShade(false, fontScale = 1.3f), all, 3)
    @Test fun nightCardsVeryLarge() = sheet("night-very-large-text", states.nights, NotificationShade(true, widthDp = 360, fontScale = 2.0f), all, 3)
    @Config(sdk = [26, 30])
    @Test fun nightCardsOlderAndroid() = sheet("night-android-${Build.VERSION.SDK_INT}", states.nights, NotificationShade(false), all, 3)

    /** The cards that matter most, where there is little room. */
    private val few get() = listOf(pumpStates[0], pumpStates[1], pumpStates[4], pumpStates[6], pumpStates[7], pumpStates[10], pumpStates[12], bolusStates[2], bolusStates[1], bolusStates[6], bolusStates[7], questions[0], questions[1], results[0], results[2], results[4], results[5])
    private fun narrow(name: String, shade: NotificationShade) = sheet(name, few, shade, all, 2)

    @Test fun small() = narrow("small-phone", NotificationShade(true, widthDp = 360))
    @Test fun large() = narrow("large-text", NotificationShade(true, fontScale = 1.3f))
    @Test fun veryLarge() = narrow("very-large-text", NotificationShade(false, fontScale = 1.6f))
    @Test fun smallAndLarge() = narrow("small-and-large", NotificationShade(false, widthDp = 360, fontScale = 1.6f))

}
