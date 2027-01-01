package com.jwoglom.controlx2.pump

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.testutil.PretendedTandemApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** Whether Tandem's own app can be in the way is all that is known, and it is asked of Android anew each time. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [29, 35])
class TandemAppTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val tconnect = PretendedTandemApp(app)
    private fun inTheWay(isMobi: Boolean = false) = TandemApp.inTheWay(app, isMobi)

    @Test
    fun itIsNamedOnlyWhileItCanBeInTheWay() {
        assertNull("not on the phone", inTheWay())
        tconnect.isThere()
        assertEquals("as Android calls it", "t:connect", inTheWay()?.name)
        tconnect.isStopped()
        assertNull("stopped, until somebody opens it", inTheWay())
        tconnect.isThere()
        assertEquals("opened again", "t:connect", inTheWay()?.name)
        tconnect.isSwitchedOff()
        assertNull("switched off", inTheWay())
        tconnect.isThere()
        tconnect.isRemoved()
        assertNull("removed", inTheWay())
    }

    /** Tandem has one app for each of the two pumps, and neither talks to the other one. */
    @Test
    fun theAppOfTheOtherPumpIsNotToBlame() {
        PretendedTandemApp(app, TandemApp.MOBI, "Tandem Mobi").isThere()
        assertNull(inTheWay())
        assertEquals("Tandem Mobi", inTheWay(isMobi = true)?.name)
        tconnect.isThere()
        assertEquals("t:connect", inTheWay()?.name)
        assertEquals(2, TandemApp.allInTheWay(app).size)
    }

    /** "Tandem Mobi may be holding the pump" would be a riddle. */
    @Test
    fun itIsPlainThatAnAppIsMeant() {
        fun called(name: String) = TandemApp(TandemApp.MOBI, name, isForMobi = true).called
        assertEquals("t:connect", called("t:connect"))
        assertEquals("The Tandem Mobi app", called("Tandem Mobi"))
        assertEquals("The t:slim app", called("t:slim"))
        assertEquals("The Tandem t:slim mobile app", called("Tandem t:slim mobile app"))
    }

    @Test
    fun itsPageInAndroidsSettingsIsOpened() {
        tconnect.isThere()
        inTheWay()!!.openPage(app)
        val page = shadowOf(app).nextStartedActivity
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, page.action)
        assertEquals(Uri.parse("package:com.tandemdiabetes.tconnect"), page.data)
    }

    @Test
    fun itIsHeardWhenItIsStoppedAndNotWhenAnotherAppIs() {
        var heard = 0
        val receiver = TandemAppReceiver { heard++ }
        tconnect.tells()
        assertEquals("before anybody listens", 0, heard)
        receiver.listen(app)
        receiver.listen(app)
        tconnect.tells()
        assertEquals(1, heard)
        tconnect.tells(of = "com.example.other")
        assertEquals("another app", 1, heard)
        tconnect.tells(Intent.ACTION_PACKAGE_REMOVED)
        tconnect.tells(Intent.ACTION_PACKAGE_CHANGED)
        assertEquals(3, heard)
        receiver.stop()
        receiver.stop()
        tconnect.tells()
        assertEquals("nobody listens any more", 3, heard)
    }

    @Test
    fun itHasLetGoOnlyWhenItIsNotInTheWayAnyMore() {
        val heard = mutableListOf<Boolean>()
        val receiver = TandemAppReceiver { heard += it }
        receiver.listen(app)
        tconnect.isThere()
        tconnect.tells(Intent.ACTION_PACKAGE_CHANGED)
        tconnect.tells(Intent.ACTION_PACKAGE_REMOVED)
        tconnect.isSwitchedOff()
        tconnect.tells(Intent.ACTION_PACKAGE_CHANGED)
        tconnect.isRemoved()
        tconnect.tells(Intent.ACTION_PACKAGE_REMOVED)
        tconnect.isStopped()
        tconnect.tells()
        receiver.stop()
        assertEquals(listOf(false, false, true, true, true), heard)
    }

    /** Without this Android 11 and later say of every other app that it is not there. */
    @Test
    fun theManifestAsksToSeeThem() {
        // The manifest of the tests has queries of its own, and not these.
        val queries = File("src/main/AndroidManifest.xml").readText().substringAfterLast("<queries>").substringBefore("</queries>")
        for (id in listOf(TandemApp.TSLIM, TandemApp.MOBI)) assertTrue(id, "\"$id\"" in queries)
    }
}
