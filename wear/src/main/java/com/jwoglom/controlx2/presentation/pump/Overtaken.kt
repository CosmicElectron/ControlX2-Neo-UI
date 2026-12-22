package com.jwoglom.controlx2.presentation.pump

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.lifecycle.LifecycleOwner

/**
 * Whether what a question names has changed since the question opened, as on the phone. Then it can no longer be sent:
 * what it sends was worked out from what the pump held when it opened. Give the answer to WxChangeQuestion as `overtaken`,
 * which leaves a question alone that is on its way to the pump.
 *
 * @param named what the question is about, as the page reads it from the pump right now
 * @param key changes when a new question opens, so that what it names is taken afresh
 */
@Composable
internal fun <T> rememberOvertaken(named: T, key: Any? = Unit): Boolean {
    val opened = remember(key) { named }
    return named != opened
}

/**
 * The activity itself. The lifecycle a page sees by default is that of its place in the navigation, and that one also
 * stops when the page is closed.
 */
internal fun Context.lifecycleOfTheApp(): LifecycleOwner? {
    var context: Context? = this
    while (context != null) {
        if (context is LifecycleOwner) return context
        context = (context as? ContextWrapper)?.baseContext
    }
    return null
}
