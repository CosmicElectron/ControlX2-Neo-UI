package com.jwoglom.controlx2.test.snapshots

import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ComposePreviewSnapshotTests {

    @get:Rule
    val composeTestRule = createComposeRule()


    // Bolus screen
    @Test fun snapshot_EmptyPreview() = snapshot { com.jwoglom.controlx2.presentation.ui.EmptyPreview() }
    @Test fun snapshot_ConditionAcknowledgedPreview() = snapshot { com.jwoglom.controlx2.presentation.ui.ConditionAcknowledgedPreview() }


    private fun snapshot(content: @androidx.compose.runtime.Composable () -> Unit) {
        composeTestRule.setContent { content() }
        val methodName = Throwable().stackTrace.first { it.methodName.startsWith("snapshot_") }.methodName
        val outputPath = "src/test/snapshots/roborazzi/ComposePreviewSnapshotTests/$methodName.png"
        File(outputPath).parentFile?.mkdirs()
        composeTestRule.onRoot().captureRoboImage(filePath = outputPath)
    }
}
