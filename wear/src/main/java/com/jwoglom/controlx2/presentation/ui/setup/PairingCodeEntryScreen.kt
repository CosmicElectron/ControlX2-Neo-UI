package com.jwoglom.controlx2.presentation.ui.setup

import android.os.SystemClock
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.Key
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.wear.compose.material.Text
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.MainActivity
import com.jwoglom.controlx2.WearPrefs
import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.design.WxBadge
import com.jwoglom.controlx2.presentation.design.WxButtonStyle
import com.jwoglom.controlx2.presentation.design.WxEdgeButton
import com.jwoglom.controlx2.presentation.design.WxEdgeButtonHeight
import com.jwoglom.controlx2.presentation.design.WxEdgeWait
import com.jwoglom.controlx2.presentation.design.WxLoading
import com.jwoglom.controlx2.presentation.design.WxStill
import com.jwoglom.controlx2.presentation.design.WxTextButton
import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.design.WxType
import com.jwoglom.controlx2.presentation.navigation.Screen
import kotlinx.coroutines.delay

/** What the code page shows. */
internal enum class CodePage { INTRO, PAD, CHECKING, SILENT, REFUSED, NOT_ASKING }

internal fun codePage(ask: CodeAsk, typing: Boolean, sent: Boolean, silent: Boolean): CodePage = when {
    ask == CodeAsk.REFUSED -> CodePage.REFUSED
    ask == CodeAsk.NOT_ASKING -> CodePage.NOT_ASKING
    sent && silent -> CodePage.SILENT
    sent -> CodePage.CHECKING
    typing -> CodePage.PAD
    else -> CodePage.INTRO
}

/**
 * The 6-digit code of the pump, typed on a pad that fits the round face.
 *
 * The code goes to [MainActivity.submitPairingCode] as before, which saves it and tells the service. That only happens in
 * the two stages in which it is taken (see [codeAsk]); in the others the page says so instead of letting the code vanish.
 * After a refusal the service has stopped, so a new code needs a fresh start: "Start over" turns the pump finder on and
 * restarts the app, as the phone's "Try again" does.
 */
@Composable
fun PairingCodeEntryScreen(navController: NavHostController) {
    val context = LocalContext.current
    val ds = LocalDataStore.current
    val stage by ds.pumpSetupStage.observeAsState()
    val ask = codeAsk(stage)

    var typing by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var sentAt by remember { mutableStateOf<Long?>(null) }
    var silent by remember { mutableStateOf(false) }
    var restarting by remember { mutableStateOf(false) }
    val inPicture = LocalInspectionMode.current

    // A refusal ends what was sent. The next try is a new one.
    LaunchedEffect(ask) {
        if (ask != CodeAsk.CODE) {
            sentAt = null
            silent = false
        }
    }
    LaunchedEffect(sentAt) {
        silent = false
        if (sentAt == null || inPicture) return@LaunchedEffect
        delay(CodeText.SILENT_AFTER_SECONDS * 1000L)
        silent = true
    }

    if (restarting) {
        WxLoading("Starting over")
        return
    }
    PairingCodeContent(
        page = codePage(ask, typing, sentAt != null, silent),
        code = code,
        onEnter = { typing = true },
        onDigit = { code = padPress(code, it) },
        onBack = { code = padBack(code) },
        onPair = {
            if (codeReady(code)) {
                (context as? MainActivity)?.submitPairingCode(code)
                sentAt = SystemClock.elapsedRealtime()
                code = ""
                typing = false
            }
        },
        onLongCode = { navController.navigate(Screen.PairingUnsupportedOnWatch.route) },
        onStartOver = {
            restarting = true
            WearPrefs(context).setPumpFinderServiceEnabled(true)
            (context as? MainActivity)?.forceReloadService()
        },
    )
}

@Composable
internal fun PairingCodeContent(
    page: CodePage,
    code: String,
    onEnter: () -> Unit,
    onDigit: (Char) -> Unit,
    onBack: () -> Unit,
    onPair: () -> Unit,
    onLongCode: () -> Unit,
    onStartOver: () -> Unit,
) {
    when (page) {
        CodePage.PAD -> CodePad(code, onDigit, onBack, onPair)
        CodePage.INTRO -> CodeNote(
            Icons.Rounded.Key, WxTone.ACCENT, CodeText.INTRO_TITLE, CodeText.INTRO_LINE,
            edge = CodeText.ENTER to onEnter, quiet = CodeText.LONG_CODE to onLongCode,
        )
        CodePage.CHECKING -> CodeNote(
            Icons.Rounded.Key, WxTone.ACCENT, CodeText.CHECKING, CodeText.CHECKING_LINE, waiting = true,
        )
        CodePage.SILENT -> CodeNote(
            Icons.Rounded.HourglassEmpty, WxTone.WARNING, CodeText.SILENT_TITLE, CodeText.SILENT_LINE,
            edge = CodeText.START_OVER to onStartOver,
        )
        CodePage.REFUSED -> CodeNote(
            Icons.Rounded.ErrorOutline, WxTone.DANGER, CodeText.REFUSED_TITLE, CodeText.REFUSED_LINE,
            edge = CodeText.START_OVER to onStartOver,
        )
        CodePage.NOT_ASKING -> CodeNote(
            Icons.Rounded.HourglassEmpty, WxTone.WARNING, CodeText.NOT_ASKING_TITLE, CodeText.NOT_ASKING_LINE,
            edge = CodeText.START_OVER to onStartOver,
        )
    }
}

/** One thing said on the whole screen: what it is, and the one way on along the lower edge. */
@Composable
private fun CodeNote(
    icon: ImageVector,
    tone: WxTone,
    title: String,
    line: String,
    edge: Pair<String, () -> Unit>? = null,
    quiet: Pair<String, () -> Unit>? = null,
    waiting: Boolean = false,
) {
    val c = Wx.colors
    Box(Modifier.fillMaxSize()) {
        WxStill(
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            bottomSpace = if (edge != null) WxEdgeButtonHeight + 4.dp else 26.dp,
            bottom = {
                if (waiting) WxEdgeWait(tone.strong)
                if (edge != null) WxEdgeButton(
                    edge.first, edge.second, Modifier.align(Alignment.BottomCenter),
                    style = if (tone == WxTone.ACCENT) WxButtonStyle.MAIN else WxButtonStyle.QUIET,
                )
            },
        ) {
            WxBadge(icon, tone)
            Spacer(Modifier.height(8.dp))
            Text(title, style = WxType.Title, color = c.text, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(3.dp))
            Text(line, style = WxType.Body, color = c.textSecondary, textAlign = TextAlign.Center)
            if (quiet != null) WxTextButton(quiet.first, quiet.second)
        }
    }
}
