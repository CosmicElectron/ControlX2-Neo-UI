package com.jwoglom.controlx2.shared.util

import com.jwoglom.pumpx2.pump.messages.bluetooth.PumpStateSupplier

/**
 * Takes the keys out of a line before it is written to a log or leaves the phone. Whoever has the pairing code and the
 * derived secret can talk to the pump as this phone does, and the Nightscout secret opens that site.
 *
 * It knows the lines of pumpX2 and of this app by their words, so it also works on files from before it existed, and it
 * knows the keys that are in use right now, wherever they turn up. The rest of the line stays.
 */
object LogSecrets {
    const val HIDDEN = "(hidden)"

    private const val NAMES =
        "pairing_?code|derived_?secret|(?:server|client)_?nonce|authentication_?key|api[-_]?secret|bolus_?secret|password"

    /** `pairingCode=123456`, `"jpakeDerivedSecret":"ab12"`, `PUMP_JPAKE_SERVER_NONCE=ab12`. Not `pairingCodeType=SHORT_6CHAR`. */
    private val named = Regex("""((?:$NAMES)\d?(?:[ ]?=[ ]?|\\?"[ ]?:[ ]?)\\?"?)(?!null\b)([^\s",;(){}\[\]\\]+)""", RegexOption.IGNORE_CASE)

    /** The lines that say the code without a name in front of it. */
    private val spoken = Regex(
        """(PUMP-PAIR\(LONG_16CHAR, |saved code: |invalid-pairing-code with code: |/set-pairing-code:? )([^\s)]+)""",
    )

    /** `https://secret@site` and `?token=secret` in an address. */
    private val inAddress = Regex("""(://)[^/\s@]+(?=@)|([?&](?:token|secret)=)[^&\s"]+""", RegexOption.IGNORE_CASE)

    private val secretKey = Regex("""(?:$NAMES|token|secret|nonce)$""", RegexOption.IGNORE_CASE)

    fun hide(line: String): String {
        var out = named.replace(line) { it.groupValues[1] + HIDDEN }
        out = spoken.replace(out) { it.groupValues[1] + HIDDEN }
        out = inAddress.replace(out) { it.groupValues[1] + it.groupValues[2] + HIDDEN }
        for (key in keysInUse()) {
            if (key.length < 6 || key !in out) continue
            // Six digits can be a part of a longer number that means something else.
            out = Regex("(?<![0-9A-Za-z])${Regex.escape(key)}(?![0-9A-Za-z])").replace(out, HIDDEN)
        }
        return out
    }

    /** Whether the value kept under this name in the preferences is one that nobody else may see. */
    fun isSecret(preference: String): Boolean = secretKey.containsMatchIn(preference)

    private fun keysInUse(): List<String> = listOfNotNull(
        PumpStateSupplier.pumpPairingCode, PumpStateSupplier.jpakeDerivedSecretHex, PumpStateSupplier.jpakeServerNonceHex,
    ).mapNotNull { it.get() }
}
