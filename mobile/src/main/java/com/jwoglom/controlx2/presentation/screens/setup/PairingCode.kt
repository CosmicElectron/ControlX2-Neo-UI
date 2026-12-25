package com.jwoglom.controlx2.presentation.screens.setup

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.design.CxSpace
import com.jwoglom.controlx2.presentation.design.wholeInView
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.presentation.theme.CxNumbers
import com.jwoglom.pumpx2.pump.messages.models.PairingCodeType
import timber.log.Timber

internal val PairingCodeType.length: Int get() = if (this == PairingCodeType.LONG_16CHAR) 16 else 6

/** What the user knows the code as. */
internal val PairingCodeType.words: String
    get() = if (this == PairingCodeType.LONG_16CHAR) "16 letters and numbers" else "6 digits"

/** The kind saved with [PairingCodeType.getLabel]. Null when none was chosen yet. */
internal fun savedCodeKind(label: String?): PairingCodeType? = label?.takeIf { it.isNotEmpty() }?.let(PairingCodeType::fromLabel)

/** Keeps only what the pump's code can hold: the same characters pumpX2 keeps before it sends the code. */
internal fun cleanCode(text: String, kind: PairingCodeType): String = kind.filterCharacters(text).take(kind.length)

internal fun isWholeCode(text: String, kind: PairingCodeType): Boolean = cleanCode(text, kind).length == kind.length

/** What is still missing, in words. Null when the code is whole. */
internal fun codeProblem(text: String, kind: PairingCodeType): String? {
    val have = cleanCode(text, kind).length
    val missing = kind.length - have
    val unit = if (kind == PairingCodeType.LONG_16CHAR) "character" else "digit"
    return when {
        missing <= 0 -> null
        have == 0 -> "Type the code the pump shows: ${kind.words}."
        missing == 1 -> "One $unit is missing. The code has ${kind.words}."
        else -> "$missing ${unit}s are missing. The code has ${kind.words}."
    }
}

/** A code from the clipboard, or null when what was copied is not one. Nothing is cut off to make it fit. */
internal fun codeFromClipboard(text: String?, kind: PairingCodeType): String? =
    text?.let(kind::filterCharacters)?.takeIf { it.length == kind.length }

/**
 * The pairing code in boxes: one for each digit, or four boxes of four for the long code. One hidden field takes the
 * typing, so the next box follows by itself and deleting works as everywhere.
 */
@Composable
internal fun PairingCodeBoxes(
    kind: PairingCodeType,
    value: String,
    onValueChange: (String) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
) {
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }

    LaunchedEffect(kind) {
        try {
            focusRequester.requestFocus()
        } catch (e: IllegalStateException) {
            Timber.w(e)
        }
    }

    BasicTextField(
        value = TextFieldValue(value, TextRange(value.length)),
        onValueChange = { typed ->
            val clean = cleanCode(typed.text, kind)
            if (clean != value) {
                if (clean.length == kind.length && value.length < kind.length) focusManager.clearFocus()
                onValueChange(clean)
            }
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            autoCorrectEnabled = false,
            capitalization = KeyboardCapitalization.None,
            keyboardType = if (kind == PairingCodeType.SHORT_6CHAR) KeyboardType.Number else KeyboardType.Ascii,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = modifier
            .fillMaxWidth()
            .wholeInView()
            .focusRequester(focusRequester)
            .onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = "Pairing code, ${kind.words}" },
        decorationBox = {
            if (kind == PairingCodeType.SHORT_6CHAR) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(6) { i ->
                        CodeBox(value.getOrNull(i)?.toString().orEmpty(), active = focused && i == value.length, isError = isError)
                    }
                }
            } else {
                val groups = List(4) { value.drop(it * 4).take(4) }
                val at = (value.length / 4).coerceAtMost(3)
                // Four boxes in one line leave no room for large letters.
                val perRow = if (LocalDensity.current.fontScale > 1.15f) 2 else 4
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    groups.chunked(perRow).forEachIndexed { row, line ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            line.forEachIndexed { i, chars ->
                                val index = row * perRow + i
                                CodeBox(chars, active = focused && index == at && value.length < 16, isError = isError)
                            }
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun RowScope.CodeBox(chars: String, active: Boolean, isError: Boolean) {
    val c = Cx.colors
    Box(
        Modifier
            .weight(1f)
            .clip(CxSpace.InnerShape)
            .background(c.surfaceInput)
            .border(
                if (active || isError) 2.dp else 1.dp,
                if (isError) c.danger else if (active) c.accent else c.outline,
                CxSpace.InnerShape,
            )
            .heightIn(min = 64.dp)
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            chars.ifEmpty { if (active) "" else " " },
            // Every character has the same width, and 0 and O or 1 and l cannot be mixed up.
            style = CxNumbers.Medium.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium, letterSpacing = TextUnit.Unspecified),
            color = if (chars.isEmpty()) Color.Transparent else c.text,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
        )
    }
}
