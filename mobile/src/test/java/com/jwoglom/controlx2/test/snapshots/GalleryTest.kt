package com.jwoglom.controlx2.test.snapshots

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.design.CxNotices
import com.jwoglom.controlx2.presentation.screens.CxPreview
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Pictures of whole screens, dark and light, at the size of a Pixel 9.
 *
 * Written next to the tests as `src/test/snapshots/gallery/<name>-dark.png` and `-light.png`. Dialogs are in the
 * picture too, because the whole screen is captured and not only the first window.
 *
 * Record: `./gradlew :mobile:recordRoborazziDebug --tests "*HomeGallery*"`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h923dp-420dpi")
abstract class GalleryTest {
    @get:Rule
    val rule: ComposeContentTestRule = createComposeRule()

    /** What an earlier picture left behind must not show up in this one. */
    @Before
    fun startClean() {
        CxNotices.current = null
        Prefs(ApplicationProvider.getApplicationContext()).setServiceEnabled(true)
    }

    /**
     * @param prepare fills the store, then returns what to draw. It runs once for each theme.
     * @param act what to do on the screen before the picture is taken: tap, type, scroll
     */
    @OptIn(ExperimentalRoborazziApi::class, ExperimentalTestApi::class)
    protected fun shoot(
        name: String,
        themes: List<Boolean> = listOf(true, false),
        act: ComposeContentTestRule.() -> Unit = {},
        prepare: () -> (@Composable () -> Unit),
    ) {
        var dark by mutableStateOf(themes.first())
        var screen by mutableStateOf<(@Composable () -> Unit)?>(null)
        rule.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                CxPreview(dark) { screen?.invoke() }
            }
        }
        for (theme in themes) {
            rule.runOnUiThread {
                screen = null
                dark = theme
            }
            rule.waitForIdle()
            rule.runOnUiThread { screen = prepare() }
            rule.waitForIdle()
            rule.act()
            rule.waitForIdle()
            val file = File("src/test/snapshots/gallery/$name-${if (theme) "dark" else "light"}.png")
            file.parentFile?.mkdirs()
            captureScreenRoboImage(filePath = file.path)
        }
    }
}
