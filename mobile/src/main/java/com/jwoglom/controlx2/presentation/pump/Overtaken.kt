package com.jwoglom.controlx2.presentation.pump

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxTone

/**
 * Whether what a question names has changed since the question opened.
 *
 * A question about a segment, a profile, a limit or a step says what it is about, and what it sends was worked out when
 * it opened. If the pump has changed meanwhile (another segment now has that index, another profile is active, the limit
 * is another one) the question can no longer be sent. Every question that names something on the pump asks this the same
 * way: its confirm button is locked and [OvertakenNotice] says why. One that is on its way to the pump is left as it is.
 *
 * @param named what the question is about, as the page reads it from the pump right now
 * @param key changes when a new question opens, so that what it names is taken afresh
 */
@Composable
fun <T> rememberOvertaken(named: T, change: PumpChange, key: Any? = Unit): Boolean {
    val opened = remember(key) { named }
    return !change.busy && named != opened
}

/** The words for a question that was locked. [what] says what changed: "The segment", "The limit". */
@Composable
fun OvertakenNotice(what: String) {
    CxBanner(
        "Out of date",
        text = "$what changed on the pump after this question opened, so it can no longer be sent. Close it and look again.",
        tone = CxTone.WARNING,
    )
}

/** The content of a question that has nothing else to show: the notice when it was locked, otherwise nothing. */
fun overtakenContent(overtaken: Boolean, what: String): (@Composable ColumnScope.() -> Unit)? =
    if (overtaken) ({ OvertakenNotice(what) }) else null
