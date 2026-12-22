package com.jwoglom.controlx2.presentation.screens.setup

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.design.CxCard
import com.jwoglom.controlx2.presentation.design.CxIconTile
import com.jwoglom.controlx2.presentation.design.CxIcons
import com.jwoglom.controlx2.presentation.design.CxPage
import com.jwoglom.controlx2.presentation.design.CxSteps
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.presentation.theme.CxNumbers
import com.jwoglom.controlx2.presentation.theme.LocalCxColors
import com.jwoglom.controlx2.shared.design.CxDarkColors

/** One page of the pairing wizard: where the user is, what this page is about, and its buttons at the bottom. */
@Composable
internal fun WizardPage(
    step: Int,
    onBack: (() -> Unit)?,
    bottomBar: (@Composable () -> Unit)?,
    content: LazyListScope.() -> Unit,
) {
    CxPage(
        title = "Pair your pump",
        onBack = onBack,
        innerPadding = WindowInsets.navigationBars.asPaddingValues(),
        showsLink = false,
        bottomBar = bottomBar,
    ) {
        item("wizard-steps") {
            CxSteps(step, PAIRING_STEPS, Modifier.padding(top = 2.dp, bottom = 6.dp).semantics { contentDescription = "Step $step of $PAIRING_STEPS" })
        }
        content()
    }
}

/** What this page wants, large, and one or two sentences about it. */
@Composable
internal fun Headline(title: String, text: String? = null, modifier: Modifier = Modifier, centered: Boolean = false) {
    val align = if (centered) TextAlign.Center else TextAlign.Start
    Column(modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium, textAlign = align, modifier = Modifier.fillMaxWidth().semantics { heading() })
        if (text != null) {
            Text(pumpWords(text), style = MaterialTheme.typography.bodyLarge, color = Cx.colors.textSecondary, textAlign = align, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** Things to do in order. Words in *stars* are the pump's own. */
@Composable
internal fun StepsCard(steps: List<String>, modifier: Modifier = Modifier, title: String? = null) {
    CxCard(modifier) {
        if (title != null) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(14.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            steps.forEachIndexed { i, step ->
                Row(Modifier.semantics(mergeDescendants = true) {}) {
                    Box(
                        Modifier.widthIn(min = 26.dp).heightIn(min = 26.dp).clip(CircleShape).background(Cx.colors.surfaceInput),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("${i + 1}", style = MaterialTheme.typography.labelMedium, color = Cx.colors.accent)
                    }
                    Spacer(Modifier.width(14.dp))
                    Text(pumpWords(step), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(top = 2.dp))
                }
            }
        }
    }
}

/** The app listens for pumps: rings that move out from the pump and fade. */
@Composable
internal fun SearchingPicture(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "searching")
    val t by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart),
        label = "searching",
    )
    val accent = Cx.colors.accent
    Box(modifier.fillMaxWidth().height(176.dp).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(176.dp)) {
            val inner = 40.dp.toPx()
            val outer = size.minDimension / 2
            repeat(3) { i ->
                val p = (t + (i + 0.35f) / 3f) % 1f
                drawCircle(accent.copy(alpha = 0.05f * (1f - p)), radius = inner + (outer - inner) * p)
                drawCircle(accent.copy(alpha = 0.55f * (1f - p)), radius = inner + (outer - inner) * p, style = Stroke(1.5.dp.toPx()))
            }
        }
        CxIconTile(CxIcons.Pump, tone = CxTone.ACCENT, size = 72.dp)
    }
}

/** Phone and pump with a line between them: dots run along it while the two are getting together. */
@Composable
internal fun LinkPicture(dropped: Boolean, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "link")
    val t by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart),
        label = "link",
    )
    val tone = if (dropped) CxTone.WARNING else CxTone.ACCENT
    val color = if (dropped) Cx.colors.glucoseHigh else Cx.colors.accent
    Row(
        modifier.fillMaxWidth().padding(vertical = 34.dp).clearAndSetSemantics {},
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CxIconTile(Icons.Rounded.Smartphone, tone = tone, size = 72.dp)
        Canvas(Modifier.width(112.dp).height(12.dp)) {
            val dots = 5
            repeat(dots) { i ->
                val p = i / (dots - 1f)
                val near = 1f - kotlin.math.abs(((t - p + 1.5f) % 1f) - 0.5f) * 2f
                drawCircle(
                    color.copy(alpha = 0.18f + 0.82f * near),
                    radius = 3.2.dp.toPx(),
                    center = Offset(18.dp.toPx() + p * (size.width - 36.dp.toPx()), size.height / 2),
                )
            }
        }
        CxIconTile(CxIcons.Pump, tone = tone, size = 72.dp)
    }
}

/** The three things that happen while the two connect. */
@Composable
internal fun ProgressCard(progress: List<Pair<String, Progress>>, note: String?, modifier: Modifier = Modifier) {
    CxCard(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            progress.forEach { (name, state) ->
                Row(
                    Modifier.semantics(mergeDescendants = true) {
                        contentDescription = when (state) {
                            Progress.DONE -> "Done"
                            Progress.NOW -> "Now"
                            Progress.LATER -> "Still to come"
                        }
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
                        when (state) {
                            Progress.DONE -> Box(Modifier.size(26.dp).clip(CircleShape).background(Cx.colors.okSoft), contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Check, null, tint = Cx.colors.glucoseInRange, modifier = Modifier.size(17.dp))
                            }
                            Progress.NOW -> CircularProgressIndicator(Modifier.size(21.dp), color = Cx.colors.accent, strokeWidth = 2.5.dp)
                            Progress.LATER -> Box(Modifier.size(22.dp).border(2.dp, Cx.colors.outline, CircleShape))
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Text(
                        name,
                        style = if (state == Progress.NOW) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
                        color = when (state) {
                            Progress.NOW -> Cx.colors.text
                            Progress.DONE -> Cx.colors.textSecondary
                            Progress.LATER -> Cx.colors.textMuted
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            if (note != null) {
                Text(note, style = MaterialTheme.typography.bodyMedium, color = Cx.colors.textMuted)
            }
        }
    }
}

/**
 * A small drawing of the pump's Pairing Code screen, so that the user can hold the real one next to it. The pump is a
 * black device in every theme, so the drawing always uses the dark colours.
 */
@Composable
internal fun PumpCodePicture(code: String, modifier: Modifier = Modifier) {
    CompositionLocalProvider(LocalCxColors provides CxDarkColors) {
        val c = Cx.colors
        Row(
            modifier
                .clip(RoundedCornerShape(16.dp))
                .background(c.background)
                .border(1.5.dp, c.outline, RoundedCornerShape(16.dp))
                .padding(start = 8.dp, top = 8.dp, bottom = 8.dp, end = 6.dp)
                .clearAndSetSemantics {},
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(c.surfaceRaised).padding(7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Pairing Code", style = MaterialTheme.typography.labelSmall, color = c.danger, maxLines = 1)
                Box(Modifier.heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
                    Text(
                        code,
                        style = (if (code.length > 6) MaterialTheme.typography.labelMedium else CxNumbers.Small)
                            .copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold),
                        color = c.text,
                        textAlign = TextAlign.Center,
                    )
                }
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(5.dp)).background(c.surfaceInput).padding(vertical = 2.dp),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Close, null, tint = c.textSecondary, modifier = Modifier.size(13.dp)) }
            }
            Spacer(Modifier.width(6.dp))
            Box(Modifier.size(9.dp).border(1.5.dp, c.outline, CircleShape))
        }
    }
}

/** A row of a list of things that are allowed or not. */
@Composable
internal fun AllowedMark(allowed: Boolean) {
    if (allowed) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(Cx.colors.okSoft), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Check, "Allowed", tint = Cx.colors.glucoseInRange, modifier = Modifier.size(18.dp))
        }
    } else {
        Text("Not yet", style = MaterialTheme.typography.labelMedium, color = Cx.colors.glucoseHigh)
    }
}

/** Centred content with a large sign on top, for the end of the pairing. */
@Composable
internal fun BigSign(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 44.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(128.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(128.dp).alpha(0.5f).clip(CircleShape).background(Cx.colors.okSoft))
            Box(Modifier.size(92.dp).clip(CircleShape).background(Cx.colors.okSoft), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Check, null, tint = Cx.colors.glucoseInRange, modifier = Modifier.size(52.dp))
            }
        }
        Spacer(Modifier.height(18.dp))
        content()
    }
}
