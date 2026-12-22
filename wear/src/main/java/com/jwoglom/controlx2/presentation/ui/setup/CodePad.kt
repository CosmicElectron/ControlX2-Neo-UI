package com.jwoglom.controlx2.presentation.ui.setup

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text
import com.jwoglom.controlx2.presentation.design.CapFontScale
import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.design.WxNumbers
import com.jwoglom.controlx2.presentation.design.screenSize

/*
 * A number pad for a round face. Three columns and four rows of round keys, the readout above them. Nothing is closer
 * to the edge than the circle allows, so on a 240 dp watch the keys are 48 dp and on a 192 dp watch they are as large as
 * fits (38 dp). The delete key and the pair key stand in the last row beside the 0, so that the pad needs no button
 * along the edge, which a 192 dp screen has no room for.
 */

private val Digits = listOf("123", "456", "789")

/**
 * The typed digits and the pad. [onDone] pairs; it can only be pressed when all digits are there.
 *
 * What fits is a function of the screen's width: key size 0.2 of it, readout and rows placed by the same share.
 */
@Composable
internal fun CodePad(
    code: String,
    onDigit: (Char) -> Unit,
    onBack: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val d = screenSize()
    val pitch = d * 0.2f
    // The pad has to fit the screen whole, so large text does not grow it past what the keys can hold.
    CapFontScale(1.15f) {
        Box(modifier.fillMaxSize().background(Wx.colors.background)) {
            Readout(code, Modifier.align(Alignment.TopCenter).padding(top = d * 0.058f))
            Column(Modifier.align(Alignment.TopCenter).padding(top = d * 0.158f)) {
                for (row in Digits) {
                    Row {
                        for (ch in row) Key(ch.toString(), pitch, null, ch.toString()) { onDigit(ch) }
                    }
                }
                Row {
                    Key(null, pitch, Icons.AutoMirrored.Rounded.Backspace, CodeText.DELETE, enabled = code.isNotEmpty(), onClick = onBack)
                    Key("0", pitch, null, "0") { onDigit('0') }
                    Key(null, pitch, Icons.Rounded.Check, CodeText.PAIR, enabled = codeReady(code), main = true, onClick = onDone)
                }
            }
        }
    }
}

@Composable
private fun Key(
    digit: String?,
    pitch: androidx.compose.ui.unit.Dp,
    icon: ImageVector?,
    description: String,
    enabled: Boolean = true,
    main: Boolean = false,
    onClick: () -> Unit,
) {
    val c = Wx.colors
    val back = when {
        main && enabled -> c.accent
        main -> c.surface
        icon != null -> c.surfaceInput
        else -> c.surface
    }
    val front = when {
        !enabled -> c.textMuted
        main -> c.onAccent
        else -> c.text
    }
    // The whole cell is the target, the round key sits inside it with a little air.
    Box(
        Modifier
            .size(pitch)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = null, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.padding(3.dp).fillMaxSize().clip(CircleShape).background(back), contentAlignment = Alignment.Center) {
            if (digit != null) Text(digit, style = WxNumbers.Large, color = front, textAlign = TextAlign.Center)
            if (icon != null) Icon(icon, null, tint = front, modifier = Modifier.size(pitch * 0.42f))
        }
    }
}

/** Six places, in two groups of three. A typed digit stands large; a place still to fill is a dot, the next one in colour. */
@Composable
private fun Readout(code: String, modifier: Modifier = Modifier) {
    val c = Wx.colors
    val next = code.length
    // Scaled with the screen, so that the digits stay inside the round edge on a 192 dp face.
    val size = (screenSize().value * 0.09f).sp
    Row(
        modifier.heightIn(min = screenSize() * 0.1f).semantics(mergeDescendants = true) {
            contentDescription = codeSpoken(code)
            liveRegion = LiveRegionMode.Polite
        },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        codeSlots(code).forEachIndexed { i, digit ->
            if (i == 3) Spacer(Modifier.width(screenSize() * 0.04f))
            Box(Modifier.width(screenSize() * 0.07f), contentAlignment = Alignment.Center) {
                if (digit != null) Text(digit.toString(), style = WxNumbers.Large.copy(fontSize = size, lineHeight = size * 1.15f), color = c.text, maxLines = 1)
                else Box(
                    Modifier.size(if (i == next) 7.dp else 5.dp).clip(CircleShape).background(if (i == next) c.accent else c.outline),
                )
            }
        }
    }
}
