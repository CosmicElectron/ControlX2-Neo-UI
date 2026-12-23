package com.jwoglom.controlx2.presentation.screens.sections.components.home

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.db.historylog.HistoryLogRepo
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.db.historylog.HistoryLoss
import com.jwoglom.controlx2.db.historylog.HistoryLossNews
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.sections.Dashboard
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.util.FullDao
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The history is a comfort. Without it the app still has a bolus page and a Stop button. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HistoryLossTest {
    @get:Rule
    val rule = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `the home page stays`() {
        setUpPreviewState(dataStore)
        val dao = FullDao()
        val history = HistoryLogViewModel(HistoryLogRepo(dao), 123)
        rule.setContent { CxPreview { CompositionLocalProvider(LocalDataStore provides dataStore) { Dashboard(sendMessage = { _, _ -> }, sendPumpCommands = { _, _ -> }, historyLogViewModel = history) } } }
        rule.waitForIdle()
        assertTrue("it was asked, and refused", dao.refused > 0)
        assertTrue(rule.onAllNodesWithText("3h").fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `a history that starts again is told once`() {
        val news = HistoryLossNews.of(context)
        context.getSharedPreferences("history_loss", Context.MODE_PRIVATE).edit().clear().commit()
        news.wasRead()
        rule.setContent { CxPreview { HistoryLossBanner() } }
        assertEquals(0, rule.onAllNodesWithText("The history starts again").fetchSemanticsNodes().size)
        // It is met while the page is open already.
        rule.runOnIdle { HistoryLossNews::class.java.declaredMethods.first { it.name.startsWith("tell") }.invoke(news, HistoryLoss.DAMAGED) }
        rule.onNodeWithText("The history starts again").assertIsDisplayed()
        rule.onNodeWithText("OK").performClick()
        assertEquals(0, rule.onAllNodesWithText("The history starts again").fetchSemanticsNodes().size)
        assertEquals(null, news.unread.value)
    }

    @Test
    fun `what is read again is only promised when it is`() {
        for (loss in HistoryLoss.entries) {
            assertTrue("from the pump again" in historyLossNotice(loss, isRead = true).text)
            assertTrue("from the pump again" !in historyLossNotice(loss, isRead = false).text)
        }
    }
}
