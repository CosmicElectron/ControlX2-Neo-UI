package com.jwoglom.controlx2.presentation.pump

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer

/**
 * The value of this field, but only once the pump has given it again since this call entered the composition. Until
 * then it is null, even if the data store still holds a value: that one is from an earlier visit, or from another pump
 * that was paired before, and nothing says it is still true.
 *
 * A page that shows a figure from several fields uses this for each of them, and asks the pump for them when it opens.
 */
@Composable
fun <T> LiveData<T>.observeFresh(): State<T?> {
    val live = this
    val fresh = remember(live) { mutableStateOf<T?>(null) }
    DisposableEffect(live) {
        // A LiveData repeats its current value to a new observer; that one is the old value and does not count.
        var skip = live.isInitialized
        val observer = Observer<T> { value -> if (skip) skip = false else fresh.value = value }
        live.observeForever(observer)
        onDispose { live.removeObserver(observer) }
    }
    return fresh
}
