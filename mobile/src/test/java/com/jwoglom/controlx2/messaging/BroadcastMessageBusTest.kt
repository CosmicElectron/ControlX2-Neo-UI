package com.jwoglom.controlx2.messaging

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.shared.messaging.MessageBusSender
import com.jwoglom.controlx2.shared.messaging.MessageListener
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The bus carries commands for the pump and the pump's answers, so nobody outside this app may write to it. */
@RunWith(AndroidJUnit4::class)
class BroadcastMessageBusTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val ownPermission = "${app.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"

    /** The manifest declares it, for this app's signature only. A phone grants it when the app is installed. */
    @Before
    fun asOnAPhone() = shadowOf(app).grantPermissions(ownPermission)

    private fun receiver() = shadowOf(app).registeredReceivers.single { it.intentFilter.hasAction("com.jwoglom.controlx2.MESSAGE") }

    @Test
    @Config(sdk = [35])
    fun otherAppsCannotWriteToTheBus() {
        val bus = BroadcastMessageBus(app)
        assertEquals("not exported", Context.RECEIVER_NOT_EXPORTED, receiver().flags and (Context.RECEIVER_EXPORTED or Context.RECEIVER_NOT_EXPORTED))
        bus.close()
    }

    @Test
    @Config(sdk = [31])
    fun olderAndroidAsksTheSenderForThisAppsOwnPermission() {
        val bus = BroadcastMessageBus(app)
        assertEquals(ownPermission, receiver().broadcastPermission)
        bus.close()
    }

    @Test
    @Config(sdk = [31, 35])
    fun theAppsOwnMessagesStillArrive() {
        val bus = BroadcastMessageBus(app)
        val heard = mutableListOf<String>()
        bus.addMessageListener(object : MessageListener {
            override fun onMessageReceived(path: String, data: ByteArray, sourceNodeId: String) {
                heard += "$path ${String(data)}"
            }
        })
        bus.sendMessage("/to-server/request-service-status", "hello".toByteArray(), MessageBusSender.MOBILE_UI)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("/to-server/request-service-status hello"), heard)
        bus.close()
    }
}
