package com.jwoglom.controlx2.test

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.snapshots.ObserverHandle
import androidx.compose.runtime.snapshots.Snapshot
import org.junit.rules.ExternalResource
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Compose has one listener for the whole process that passes on changes of state made outside of a page. Robolectric
 * throws its messages away between two test classes, and from then on a test that changes state from outside waits for
 * ever. Which class comes first is chance. This rule passes the changes on itself.
 */
class StateChangesArrive : ExternalResource() {
    private var handle: ObserverHandle? = null
    private val posted = AtomicBoolean(false)

    override fun before() {
        handle = Snapshot.registerGlobalWriteObserver {
            if (posted.compareAndSet(false, true)) Handler(Looper.getMainLooper()).post {
                posted.set(false)
                Snapshot.sendApplyNotifications()
            }
        }
    }

    override fun after() {
        handle?.dispose()
    }
}
