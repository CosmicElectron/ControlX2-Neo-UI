package com.jwoglom.controlx2.presentation.design

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.presentation.theme.CxNumbers
import kotlinx.coroutines.delay

/**
 * Keeps what can be part of a number and drops the rest: digits, and one decimal separator (a point or a comma,
 * always kept as a point) when [decimals] allows it, followed by at most [decimals] digits.
 *
 * A whole number ends at the separator. Dropping only the point would turn 12.5 into 125.
 */
fun filterNumber(text: String, decimals: Int): String {
    val out = StringBuilder()
    var point = -1
    for (ch in text) {
        when {
            ch in '0'..'9' -> if (point < 0 || out.length - point <= decimals) out.append(ch)
            ch.isSeparator() -> {
                if (decimals == 0) break
                if (point < 0) {
                    point = out.length
                    out.append('.')
                }
            }
        }
    }
    return out.toString()
}

private fun Char.isSeparator() = this == '.' || this == ','

/** What a field makes of what is typed into it, one key at a time. */
@Stable
internal class NumberTyping(private val decimals: Int) {
    /**
     * A point was typed into a whole number. The digits that follow are its decimals. They are dropped as well, until
     * something else is done with the field.
     */
    var hasEnded by mutableStateOf(false)

    fun take(old: String, new: String): String {
        if (decimals == 0 && new.any { it.isSeparator() }) hasEnded = true
        else if (hasEnded && new.length > old.length && new.startsWith(old)) return old
        else hasEnded = false
        return filterNumber(new, decimals)
    }
}

/**
 * A number the user types: a large figure with its unit, a label above it and a short line under it.
 *
 * What the field shows is always exactly the value it reports. A character that is not kept never stays on screen.
 * Tapping the field selects the old number, so typing replaces it.
 */
@Composable
fun CxNumberField(
    label: String,
    value: String?,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    unit: String? = null,
    decimals: Int = 0,
    hint: String? = null,
    hintColor: Color = Cx.colors.textMuted,
    isError: Boolean = false,
    enabled: Boolean = true,
    placeholder: String = "0",
    /** Stronger than the default for a value that is in use although nobody typed it, such as the sensor's glucose. */
    placeholderColor: Color = Cx.colors.textMuted.copy(alpha = 0.45f),
    textStyle: TextStyle = CxNumbers.Large,
    valueColor: Color = Cx.colors.text,
    imeAction: ImeAction = ImeAction.Done,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    /** A small control in the upper corner, such as a way to clear the field. */
    trailing: @Composable (() -> Unit)? = null,
) {
    val text = value ?: ""
    var field by remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    // The value can also change from outside: calculated units, a sensor reading.
    val shown = if (field.text == text) field else TextFieldValue(text, TextRange(text.length))

    val typing = remember(decimals) { NumberTyping(decimals) }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    LaunchedEffect(focused) {
        typing.hasEnded = false
        if (focused) field = TextFieldValue(text, TextRange(0, text.length))
    }

    val c = Cx.colors
    val unitInLabel = unit != null && LocalDensity.current.fontScale > 1.25f
    val border = fieldBorder(isError, focused)
    Column(modifier.wholeInView()) {
        BasicTextField(
            value = shown,
            onValueChange = { new ->
                val kept = typing.take(text, new.text)
                field = if (kept == new.text) new else TextFieldValue(kept, TextRange(kept.length))
                if (kept != text) onValueChange(kept)
            },
            enabled = enabled,
            singleLine = true,
            textStyle = textStyle.copy(color = if (enabled) valueColor else c.textMuted),
            cursorBrush = SolidColor(c.accent),
            keyboardOptions = KeyboardOptions(
                autoCorrectEnabled = false,
                keyboardType = if (decimals > 0) KeyboardType.Decimal else KeyboardType.Number,
                imeAction = imeAction,
            ),
            keyboardActions = keyboardActions,
            interactionSource = interaction,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = if (unit == null) label else "$label, $unit" },
            decorationBox = { inner ->
                Box(Modifier.clip(CxSpace.InnerShape).background(c.surfaceInput).border(border, CxSpace.InnerShape)) {
                    Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 11.dp, bottom = 9.dp)) {
                        Text(
                            // With large text a unit would push the number out, so it moves up to the label. All of them do: fields stand next to each other.
                            if (unitInLabel) "$label, $unit" else label, style = MaterialTheme.typography.labelMedium, color = labelColor(isError, focused),
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(end = if (trailing != null) 24.dp else 0.dp),
                        )
                        Spacer(Modifier.height(1.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                if (text.isEmpty()) Text(placeholder, style = textStyle, color = placeholderColor, maxLines = 1)
                                inner()
                            }
                            if (unit != null && !unitInLabel) {
                                Spacer(Modifier.width(6.dp))
                                Text(unit, style = MaterialTheme.typography.bodyMedium, color = c.textMuted, maxLines = 1)
                            }
                        }
                    }
                    // In the corner and over the rest, so it has a finger's size without making the field taller.
                    if (trailing != null) Box(Modifier.align(Alignment.TopEnd)) { trailing() }
                }
            },
        )
        val note = if (typing.hasEnded) "Whole numbers only" else hint
        if (!note.isNullOrEmpty()) {
            Text(
                note,
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) c.danger else hintColor,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 5.dp),
            )
        }
    }
}

/** Ordinary text: a web address, a name, a code. Drawn like [CxNumberField], so that the two can stand on one page. */
@Composable
fun CxTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    hint: String? = null,
    isError: Boolean = false,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    trailingIcon: @Composable (() -> Unit)? = null,
    /** For a short code that is copied from a box, the size of a number field is easier to check. */
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
) {
    val c = Cx.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val border = fieldBorder(isError, focused)
    Column(modifier.wholeInView()) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = singleLine,
            visualTransformation = visualTransformation,
            textStyle = textStyle.copy(color = if (enabled) c.text else c.textMuted),
            cursorBrush = SolidColor(c.accent),
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            interactionSource = interaction,
            modifier = Modifier.fillMaxWidth().semantics { if (isError) error(hint ?: label) },
            decorationBox = { inner ->
                Row(
                    Modifier.clip(CxSpace.InnerShape).background(c.surfaceInput).border(border, CxSpace.InnerShape),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(start = 14.dp, end = if (trailingIcon != null) 4.dp else 14.dp, top = 11.dp, bottom = 9.dp)) {
                        Text(label, style = MaterialTheme.typography.labelMedium, color = labelColor(isError, focused), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(1.dp))
                        Box {
                            if (value.isEmpty() && placeholder != null) {
                                Text(placeholder, style = textStyle, color = c.textMuted.copy(alpha = 0.6f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            inner()
                        }
                    }
                    trailingIcon?.invoke()
                }
            },
        )
        if (!hint.isNullOrEmpty()) {
            Text(
                hint,
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) c.danger else c.textMuted,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 5.dp),
            )
        }
    }
}

/** With its label and the line under it, and not only the number, when it is typed in and little of the list can be seen. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.wholeInView(): Modifier {
    val view = remember { BringIntoViewRequester() }
    var focused by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val air = with(LocalDensity.current) { 8.dp.toPx() }
    val isUp = isKeyboardUp()
    val isLow = isLowAndWide()
    LaunchedEffect(focused, isUp, isLow) {
        if (!focused || !isUp || !isLow) return@LaunchedEffect
        delay(320) // the keyboard is on its way, and the list gets lower with it
        view.bringIntoView(size.toSize().toRect().inflate(air))
    }
    val returns = LocalReturns.current
    LaunchedEffect(returns) {
        if (returns == 0 || !focused) return@LaunchedEffect
        withFrameNanos {} // the list is at its top only when it has been laid out once more
        view.bringIntoView(size.toSize().toRect().inflate(air))
    }
    return bringIntoViewRequester(view).onSizeChanged { size = it }.onFocusChanged { focused = it.hasFocus }
}

/** In the light theme a field has an edge of its own. On dark its colour is enough. */
@Composable
private fun fieldBorder(isError: Boolean, focused: Boolean): BorderStroke {
    val c = Cx.colors
    return when {
        isError -> BorderStroke(1.5.dp, c.danger)
        focused -> BorderStroke(1.5.dp, c.accent)
        else -> BorderStroke(1.dp, if (c.isDark) Color.Transparent else c.outline.copy(alpha = 0.16f))
    }
}

@Composable
private fun labelColor(isError: Boolean, focused: Boolean): Color = when {
    isError -> Cx.colors.danger
    focused -> Cx.colors.accent
    else -> Cx.colors.textMuted
}
