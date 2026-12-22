package com.jwoglom.controlx2.presentation.ui.more

// What the More page lists, as plain functions: tested without drawing anything. It lists what this pump and this role
// can really do. Nothing is listed that ends in "not possible".

enum class MoreId {
    CHART, ALERTS, BASAL, SENSOR, PROFILES, TEMP_RATE, HISTORY,
    OPEN_ON_PHONE, FORCE_RELOAD,
    ROLE, NIGHTSCOUT, XDRIP, FEATURE_FLAGS,
}

data class MoreEntry(val id: MoreId, val name: String, val note: String? = null)

/** A group of entries. [title] is null for the first, which needs none. */
data class MoreGroup(val title: String?, val entries: List<MoreEntry>)

/**
 * @param mobi a Tandem Mobi. A t:slim X2 (and a pump not known yet) does not take a temp rate from here.
 * @param host this watch holds the pump link itself: only then it has a history log, and only then the settings of the
 * uploads are the watch's own
 * @param roleSwitch the switch of roles is turned on (feature flag)
 */
fun moreGroups(mobi: Boolean, host: Boolean, roleSwitch: Boolean): List<MoreGroup> = listOf(
    MoreGroup(
        null,
        listOfNotNull(
            MoreEntry(MoreId.CHART, "Glucose chart"),
            MoreEntry(MoreId.ALERTS, "Alerts"),
            MoreEntry(MoreId.BASAL, "Basal"),
            MoreEntry(MoreId.SENSOR, "Sensor"),
            MoreEntry(MoreId.PROFILES, "Profiles"),
            MoreEntry(MoreId.TEMP_RATE, "Temp rate").takeIf { mobi },
            MoreEntry(MoreId.HISTORY, "History").takeIf { host },
        ),
    ),
    MoreGroup(
        "Phone",
        listOf(
            MoreEntry(MoreId.OPEN_ON_PHONE, "Open on phone"),
            MoreEntry(MoreId.FORCE_RELOAD, "Force reload"),
        ),
    ),
    MoreGroup(
        "Setup",
        listOfNotNull(
            MoreEntry(MoreId.ROLE, "Role").takeIf { roleSwitch },
            MoreEntry(MoreId.NIGHTSCOUT, "Nightscout").takeIf { host },
            MoreEntry(MoreId.XDRIP, "xDrip+").takeIf { host },
            MoreEntry(MoreId.FEATURE_FLAGS, "Feature flags"),
        ),
    ),
)

/** The version lines at the very end, for a report of something that went wrong. */
fun versionLines(app: String, pumpX2: String, build: String?, builtOn: String?): String =
    listOfNotNull("ControlX2 $app", "PumpX2 $pumpX2", build?.let { "Build $it" }, builtOn?.take(10)?.takeIf { it.isNotBlank() }).joinToString("\n")
