package com.jwoglom.controlx2.testutil

import com.jwoglom.controlx2.presentation.pump.OwnerCheck
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred

/** Says yes, no, or nothing until [answer] does. */
class FakeOwnerCheck(override var state: OwnerCheck.State = OwnerCheck.State.READY, private val says: Boolean? = null) : OwnerCheck {
    /** The words on every sheet there has been. */
    val titles = mutableListOf<String>()

    /** Sheets that were taken away before anybody answered. */
    var takenAway = 0
    var mostAtOnce = 0
    private val open = mutableListOf<CompletableDeferred<Boolean>>()
    val isOpen: Boolean get() = open.isNotEmpty()

    fun answer(yes: Boolean) = open.last().complete(yes)

    override suspend fun isOwner(title: String): Boolean {
        titles += title
        if (says != null) return says
        val sheet = CompletableDeferred<Boolean>()
        open += sheet
        mostAtOnce = maxOf(mostAtOnce, open.size)
        try {
            return sheet.await()
        } catch (e: CancellationException) {
            takenAway++
            throw e
        } finally {
            open -= sheet
        }
    }
}
