package com.jwoglom.controlx2.presentation.screens.sections.components.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxChoiceRow
import com.jwoglom.controlx2.presentation.design.CxDialog
import com.jwoglom.controlx2.presentation.design.CxSegmented
import com.jwoglom.controlx2.presentation.design.CxTextField
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.design.strong
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HistoryLogStatusResponse

/** Why a message cannot be sent now, or null when it can. */
fun cannotSendWhy(connected: Boolean): String? =
    if (connected) null else "The pump is not connected, so nothing can be sent. Look at the Pump group in Settings."

private fun Risk.tone() = when (this) {
    Risk.READ -> CxTone.ACCENT
    Risk.CHANGE -> CxTone.WARNING
    Risk.DELIVER -> CxTone.DANGER
}

/**
 * The form of one message. A message that only asks is sent when "Send" is tapped. One that changes the pump shows what
 * is about to be sent and asks once more. What was typed is kept when the phone is turned.
 */
@Composable
fun MessageFormDialog(
    spec: FormSpec,
    cannotSend: String?,
    onSend: (Message) -> Unit,
    onClose: () -> Unit,
) {
    var values by rememberSaveable { mutableStateOf(HashMap(spec.initial())) }
    var tried by rememberSaveable { mutableStateOf(false) }
    var confirming by rememberSaveable { mutableStateOf(false) }
    val check = spec.check(values)
    val problems = (check as? FormCheck.Problems)?.byField.orEmpty()
    val tone = spec.risk.tone()

    if (confirming && check is FormCheck.Ready) {
        CxDialog(
            onDismissRequest = { confirming = false },
            title = "Send this to the pump?",
            text = "${spec.title}. ${spec.risk.words}.",
            icon = Icons.Rounded.Warning,
            tone = tone,
            content = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    spec.fields.forEach { f ->
                        val v = values[f.key].orEmpty().trim()
                        if (v.isNotEmpty()) SummaryLine(f.label + (f.unit?.let { " ($it)" } ?: ""), f.choiceLabels[v] ?: v)
                    }
                    spec.warning?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = tone.strong()) }
                }
            },
        ) {
            CxButton(
                "Send to the pump",
                onClick = { onSend(check.message); onClose() },
                style = if (spec.risk == Risk.DELIVER) CxButtonStyle.DANGER else CxButtonStyle.PRIMARY,
                enabled = cannotSend == null,
                modifier = Modifier.fillMaxWidth(),
            )
            CxButton("Back", onClick = { confirming = false }, style = CxButtonStyle.TEXT, modifier = Modifier.fillMaxWidth())
        }
        return
    }

    CxDialog(
        onDismissRequest = onClose,
        title = spec.title,
        text = spec.about,
        icon = if (spec.risk == Risk.READ) Icons.Rounded.Build else Icons.Rounded.Warning,
        tone = tone,
        content = if (spec.fields.isEmpty() && spec.warning == null && cannotSend == null) null else ({
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                (spec.warning ?: specialWarning(spec.id))?.let { CxBanner(spec.risk.words, text = it, tone = tone) }
                cannotSend?.let { CxBanner("Cannot send now", text = it, tone = CxTone.WARNING) }
                spec.fields.forEach { f ->
                    FieldInput(
                        f, values[f.key].orEmpty(),
                        error = if (tried) problems[f.key] else null,
                        onChange = { values = HashMap(values).also { m -> m[f.key] = it } },
                    )
                }
                problems[""]?.let { if (tried) Text(it, style = MaterialTheme.typography.bodyMedium, color = Cx.colors.danger) }
            }
        }),
    ) {
        CxButton(
            if (spec.risk == Risk.READ) "Send" else "Review and send",
            onClick = {
                tried = true
                if (check is FormCheck.Ready) {
                    if (spec.risk == Risk.READ) { onSend(check.message); onClose() } else confirming = true
                }
            },
            enabled = cannotSend == null,
            modifier = Modifier.fillMaxWidth(),
        )
        CxButton("Cancel", onClick = onClose, style = CxButtonStyle.TEXT, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun SummaryLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Cx.colors.textSecondary, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun FieldInput(field: FormField, value: String, error: String?, onChange: (String) -> Unit) {
    val label = field.label + (field.unit?.let { " ($it)" } ?: "")
    when (field.kind) {
        FieldKind.YES_NO -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = Cx.colors.textSecondary)
            CxSegmented(
                options = listOf(FormValues.YES, FormValues.NO),
                selected = if (value == FormValues.YES) FormValues.YES else FormValues.NO,
                onSelect = onChange,
                label = { if (it == FormValues.YES) "Yes" else "No" },
                modifier = Modifier.fillMaxWidth(),
            )
            field.hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Cx.colors.textMuted) }
        }
        FieldKind.CHOICE -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = Cx.colors.textSecondary)
            if (field.choices.size <= 3 && field.choices.all { (field.choiceLabels[it] ?: prettyChoice(it)).length <= 9 }) {
                CxSegmented(
                    options = field.choices,
                    selected = field.choices.firstOrNull { it.equals(value, ignoreCase = true) } ?: "",
                    onSelect = onChange,
                    label = { field.choiceLabels[it] ?: prettyChoice(it) },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                field.choices.forEach { c ->
                    CxChoiceRow(
                        title = field.choiceLabels[c] ?: prettyChoice(c),
                        selected = c.equals(value, ignoreCase = true),
                        onClick = { onChange(c) },
                    )
                }
            }
            field.hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Cx.colors.textMuted) }
            error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Cx.colors.danger) }
        }
        else -> {
            val extra = if (field.unit == "milli-units") milliUnitsWords(value) else null
            CxTextField(
                label = label,
                value = value,
                onValueChange = onChange,
                hint = error ?: extra ?: field.hint,
                isError = error != null,
                keyboardOptions = KeyboardOptions(
                    keyboardType = when (field.kind) {
                        FieldKind.WHOLE -> KeyboardType.Number
                        FieldKind.DECIMAL -> KeyboardType.Decimal
                        else -> KeyboardType.Text
                    },
                ),
            )
        }
    }
}

/** "CHANGE_INSULIN_DURATION" as "Change insulin duration". */
fun prettyChoice(name: String): String = name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }

/**
 * A message with no form of its own: the app asks the pump library which constructors it has. With more than one, the
 * person picks which to fill in.
 */
@Composable
fun GenericMessageFlow(
    messageClass: Class<out Message>,
    risk: Risk,
    cannotSend: String?,
    onSend: (Message) -> Unit,
    onClose: () -> Unit,
) {
    val constructors = remember(messageClass) { usableConstructors(messageClass) }
    var chosen by rememberSaveable { mutableStateOf(if (constructors.size == 1) 0 else -1) }

    when {
        constructors.isEmpty() -> CxDialog(
            onDismissRequest = onClose,
            title = "No form for this message",
            text = "The pump library gives ${messageClass.simpleName} no constructor this app can fill in, so it cannot be sent from here.",
            icon = Icons.Rounded.Info,
        ) {
            CxButton("Close", onClick = onClose, modifier = Modifier.fillMaxWidth())
        }

        chosen < 0 -> CxDialog(
            onDismissRequest = onClose,
            title = humanName(messageClass.simpleName),
            text = "This message can be built in more than one way. Which one?",
            icon = Icons.Rounded.Build,
            content = {
                Column {
                    constructors.forEachIndexed { i, c ->
                        CxChoiceRow(
                            title = if (c.parameterCount == 0) "No arguments" else formatDebugConstructorSignature(messageClass, c),
                            selected = false,
                            onClick = { chosen = i },
                        )
                    }
                }
            },
        ) {
            CxButton("Cancel", onClick = onClose, style = CxButtonStyle.TEXT, modifier = Modifier.fillMaxWidth())
        }

        else -> {
            val ctor = constructors[chosen.coerceIn(constructors.indices)]
            val types = ctor.parameterTypes.toList()
            val spec = remember(ctor) {
                FormSpec(
                    messageClass.simpleName, humanName(messageClass.simpleName), formatDebugConstructorSignature(messageClass, ctor), risk,
                    constructorFields(types),
                ) { v ->
                    val r = checkConstructorArgs(types, v.asMap())
                    if (r is ArgsCheck.Ready) ctor.newInstance(*r.args.toTypedArray())
                    else throw IllegalArgumentException("A value is not valid.")
                }
            }
            // A message with nothing to fill in and nothing to change is sent as soon as it is chosen.
            var sent by rememberSaveable { mutableStateOf(false) }
            if (spec.fields.isEmpty() && risk == Risk.READ && cannotSend == null) {
                LaunchedEffect(Unit) {
                    if (!sent) {
                        sent = true
                        (spec.check(emptyMap()) as? FormCheck.Ready)?.let { onSend(it.message) }
                        onClose()
                    }
                }
            } else {
                MessageFormDialog(spec, cannotSend, onSend, onClose)
            }
        }
    }
}

/**
 * Asks the pump for a range of its history logs by id. The pump's own range is filled in when it has been asked.
 * Several requests are made when the range is long, a few seconds apart.
 */
@Composable
fun HistoryLogDialog(
    status: HistoryLogStatusResponse?,
    cannotSend: String?,
    onRequests: (List<LogRequest>) -> Unit,
    onClose: () -> Unit,
) {
    val defaults = status?.let { historyLogDefaults(it.firstSequenceNum, it.lastSequenceNum) }
    var start by rememberSaveable { mutableStateOf(defaults?.first?.toString() ?: "") }
    var count by rememberSaveable { mutableStateOf(defaults?.second?.toString() ?: "") }
    var tried by rememberSaveable { mutableStateOf(false) }
    var pending by rememberSaveable { mutableStateOf<String?>(null) }

    val startN = start.trim().toLongOrNull()?.takeIf { it >= 0 }
    val countN = count.trim().toLongOrNull()?.takeIf { it >= 1 }
    val startError = if (tried && startN == null) "A whole number, 0 or more." else null
    val countError = if (tried && countN == null) "A whole number, 1 or more." else null

    pending?.let { words ->
        val (a, b) = words.split("-").map { it.toLong() }
        val requests = historyLogRequests(a, b)
        CxDialog(
            onDismissRequest = { pending = null },
            title = "Request ${requests.size} times?",
            text = "The ids from $a to $b are too many for one request. ${historyLogChunkWords(requests.size)}",
            icon = Icons.Rounded.History,
        ) {
            CxButton("Start the requests", onClick = { onRequests(requests); onClose() }, modifier = Modifier.fillMaxWidth())
            CxButton("Back", onClick = { pending = null }, style = CxButtonStyle.TEXT, modifier = Modifier.fillMaxWidth())
        }
        return
    }

    fun go(a: Long, b: Long) {
        val requests = historyLogRequests(a, b)
        if (requests.size > 1) pending = "$a-$b" else { onRequests(requests); onClose() }
    }

    CxDialog(
        onDismissRequest = onClose,
        title = "Fetch history logs",
        text = if (status != null) "The pump holds logs ${status.firstSequenceNum} to ${status.lastSequenceNum}, ${status.numEntries} in all."
        else "The pump did not say which logs it holds, so type the first id and how many you want.",
        icon = Icons.Rounded.History,
        content = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                cannotSend?.let { CxBanner("Cannot send now", text = it, tone = CxTone.WARNING) }
                CxTextField(
                    label = "First log id", value = start, onValueChange = { start = it },
                    hint = startError ?: "The log to start from.", isError = startError != null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                CxTextField(
                    label = "How many", value = count, onValueChange = { count = it },
                    hint = countError ?: "Up to 255 is one request. More is sent in several.", isError = countError != null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
        },
    ) {
        CxButton(
            "Fetch these logs",
            onClick = {
                tried = true
                if (startN != null && countN != null) go(startN, startN + countN)
            },
            enabled = cannotSend == null,
            modifier = Modifier.fillMaxWidth(),
        )
        if (status != null && startN != null) {
            CxButton(
                "Fetch everything from there to the newest",
                onClick = { go(startN, status.lastSequenceNum) },
                style = CxButtonStyle.TONAL,
                enabled = cannotSend == null && startN <= status.lastSequenceNum,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        CxButton("Cancel", onClick = onClose, style = CxButtonStyle.TEXT, modifier = Modifier.fillMaxWidth())
    }
}
