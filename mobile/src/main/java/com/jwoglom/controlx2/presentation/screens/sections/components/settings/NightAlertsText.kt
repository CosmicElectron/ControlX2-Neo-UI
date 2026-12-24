package com.jwoglom.controlx2.presentation.screens.sections.components.settings

import com.jwoglom.controlx2.pump.AlarmObstacle
import com.jwoglom.controlx2.pump.NightSettings
import com.jwoglom.controlx2.shared.profiles.timeText
import java.time.LocalTime

// The words of the page "Night alerts" and of the row that leads to it.

internal object NightText {
    const val TITLE = "Night alerts"

    const val BEDTIME = "Check before you sleep"
    const val BEDTIME_LINE = "Do battery and insulin last the night?"
    const val BEDTIME_AT = "Checks at"

    const val OFF = "Pump may be off"
    const val OFF_LINE = "Alarm at night: battery low, then no contact."

    const val STOPPED = "Insulin is stopped"
    const val STOPPED_LINE = "After 20 minutes. Alarm at night, notice by day."

    const val TRY = "Try the alarm"
    const val TRY_LINE = "Rings for a few seconds, as loud as at night."

    /** What it needs, said where it is switched on. */
    const val NEEDS = "The phone has to be near the pump. The alarms of the pump itself come first."

    const val LINK_OFF = "The pump link is off, so nothing is watched."
    const val WATCH_HAS_IT = "The watch talks to the pump, so this phone watches nothing."

    const val SAME_TIME = "The night cannot begin and end at the same time."

    const val NOTICE = "Night alerts are on"
    const val NOTICE_LINE = "Your phone wakes you when the pump may be off or insulin is stopped."
}

/** "10 pm", "9:30 pm", "22:00". */
internal fun shortTime(time: LocalTime, is24h: Boolean): String =
    timeText(time.toSecondOfDay() / 60, is24h).let { if (is24h) it else it.replace(":00", "") }

/** What stands under "Night alerts" in the settings. */
internal fun nightSummary(settings: NightSettings, obstacle: AlarmObstacle?, is24h: Boolean): String = when {
    !settings.checksAtBedtime && !settings.warnsWhenOff && !settings.warnsWhenStopped -> "Off"
    obstacle != null && (settings.warnsWhenOff || settings.warnsWhenStopped) -> obstacle.words
    else -> "${shortTime(settings.start, is24h)} to ${shortTime(settings.end, is24h)}"
}

/** Said once on the home page of an app that was updated. Who installs it anew finds everything new. */
internal fun nightNoticeIsDue(isSeen: Boolean, installedAt: Long, updatedAt: Long): Boolean = !isSeen && updatedAt > installedAt
