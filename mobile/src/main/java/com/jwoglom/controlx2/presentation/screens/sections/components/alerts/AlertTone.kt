package com.jwoglom.controlx2.presentation.screens.sections.components.alerts

import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.shared.alerts.AlertEntry
import com.jwoglom.controlx2.shared.alerts.AlertSeverity

/** Red for what stops insulin or needs the pump now, amber for the rest, blue for a reminder. */
val AlertEntry.tone: CxTone
    get() = when (severity) {
        AlertSeverity.DANGER -> CxTone.DANGER
        AlertSeverity.WARNING -> CxTone.WARNING
        AlertSeverity.REMINDER -> CxTone.ACCENT
    }
