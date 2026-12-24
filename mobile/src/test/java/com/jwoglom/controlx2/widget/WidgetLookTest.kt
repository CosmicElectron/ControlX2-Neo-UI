package com.jwoglom.controlx2.widget

import android.app.Application
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.shared.design.CxDarkColors
import com.jwoglom.controlx2.shared.design.CxLightColors
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What stands behind the widget is the surface of the app, light and dark, and it is not Android's colour of the moment. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "notnight")
class WidgetLookTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun theLightSurfaceIsThatOfTheApp() = assertEquals(CxLightColors.surface.toArgb(), app.getColor(R.color.widget_surface))

    @Test
    @Config(sdk = [35], qualifiers = "night")
    fun theDarkSurfaceIsThatOfTheApp() = assertEquals(CxDarkColors.surface.toArgb(), app.getColor(R.color.widget_surface))
}
