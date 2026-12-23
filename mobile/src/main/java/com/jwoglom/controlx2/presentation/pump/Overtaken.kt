package com.jwoglom.controlx2.presentation.pump

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxTone

/**
 * Whether a question can still be sent: what it names has not changed since it opened, and the page was not put away
 * meanwhile.
 *
 * A question about a segment, a profile, a limit or a step says what it is about, and what it sends was worked out when
 * it opened. If the pump has changed meanwhile (another segment now has that index, another profile is active, the limit
 * is another one) the question can no longer be sent. Every question that names something on the pump asks this the same
 * way: its confirm button is locked and [OvertakenNotice] says why. One that is on its way to the pump is left as it is.
 *
 * A page that was stopped meanwhile (the phone in the pocket, another app in front) counts as overtaken too, whatever it
 * names. What the question holds is what the app had read before, and for some seconds after the page comes back that is
 * all it has: nothing says yet that the pump still holds it. This also covers a request that was on its way when the page
 * stopped and got no answer: its question stays, but cannot be sent again an hour later.
 *
 * @param named what the question is about, as the page reads it from the pump right now
 * @param key changes when a new question opens, so that what it names is taken afresh
 */
@Composable
fun <T> rememberOvertaken(named: T, change: PumpChange, key: Any? = Unit): Boolean {
    val opened = remember(key) { named }
    val stopsWhenOpened = remember(key) { change.stops }
    return !change.busy && (named != opened || change.stops != stopsWhenOpened)
}

/** The words for a question that was locked. [what] says what changed: "The segment", "The limit". */
@Composable
fun OvertakenNotice(what: String) {
    CxBanner(
        "Out of date",
        text = "$what may have changed on the pump while this question was open, so it can no longer be sent. Close it and look again.",
        tone = CxTone.WARNING,
    )
}

/** The notice above what a question shows, with room below it, when it was locked. */
@Composable
fun OvertakenAbove(overtaken: Boolean, what: String) {
    if (!overtaken) return
    OvertakenNotice(what)
    Spacer(Modifier.height(12.dp))
}

/** The content of a question that has nothing else to show: the notice when it was locked, otherwise nothing. */
fun overtakenContent(overtaken: Boolean, what: String): (@Composable ColumnScope.() -> Unit)? =
    if (overtaken) ({ OvertakenNotice(what) }) else null
