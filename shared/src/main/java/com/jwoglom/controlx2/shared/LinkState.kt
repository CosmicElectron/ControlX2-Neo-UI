package com.jwoglom.controlx2.shared

/**
 * What is being done about the link to the pump, so that no page and no notification claims more. The service that holds the link sends it by name in
 * [MessagePaths.FROM_PUMP_LINK_STATE]: whenever it changes, and beside the answer to [MessagePaths.TO_SERVER_IS_PUMP_CONNECTED].
 */
enum class LinkState(val isTrying: Boolean) {
    CONNECTED(true),

    /** Android waits for the pump, or the next try comes by itself within minutes. */
    TRYING(true),

    /** It goes on by itself once Bluetooth is on. */
    BLUETOOTH_OFF(false),

    /** "Nearby devices" is not allowed. It goes on once it is and the app is opened. */
    NOT_ALLOWED(false),

    /** The pairing was not finished: Android's question was missed, or the pump did not answer. Only the user can go on. */
    WAITS_FOR_USER(false),

    /** The pump said no to the code or the keys. They are never sent a second time. */
    CODE_REFUSED(false),
    CODE_MISSING(false),
    STOPPED(false);

    companion object {
        /** Null for a word of a newer version on the other device. */
        fun of(name: String): LinkState? = entries.firstOrNull { it.name == name }
    }
}
