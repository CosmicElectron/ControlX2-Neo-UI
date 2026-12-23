package com.jwoglom.controlx2.test.snapshots

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.presentation.WearAppTheme
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.presentation.ui.bolus.BolusPage
import com.jwoglom.controlx2.test.PretendPhone
import org.junit.Test
import java.io.File
import java.time.Instant

/** The end of a bolus on the watch in motion, picture by picture, from the real page on a clock that is moved by hand. */
class WatchBolusFilm : WatchGalleryTest() {
    private val phone = PretendPhone(Instant.now())

    private fun film(name: String, runs: Int, end: PretendPhone.() -> Unit) {
        dataStore.ordinary(phone.now)
        phone.running(units = "5.65")
        phone.wait(runs)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(LocalDataStore provides dataStore) {
                WearAppTheme { Box(Modifier.fillMaxSize().background(Color.Black).clip(CircleShape)) { BolusPage({}, {}, phone.bridge, PumpLink.CONNECTED, false) } }
            }
        }
        rule.mainClock.advanceTimeBy(1200)
        phone.end()
        repeat(18) { i ->
            val file = File("src/test/snapshots/gallery/motion-$name-%02d.png".format(i))
            file.parentFile?.mkdirs()
            rule.onRoot().captureRoboImage(file)
            rule.mainClock.advanceTimeBy(48)
        }
    }

    @Test fun isDone() = film("done", 90) { wait(40) }
    @Test fun isStopped() = film("stopped", 60) { bridge.stop(); wait(3) }
}
