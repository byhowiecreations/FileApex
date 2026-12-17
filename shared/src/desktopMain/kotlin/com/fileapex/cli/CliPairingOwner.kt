package com.fileapex.cli

import com.fileapex.domain.pairing.PairingConfirmationBoard
import com.fileapex.domain.pairing.PairingHint
import java.security.MessageDigest

/**
 * A pairing with no window: `pending` shows who is asking or which code to compare, `accept <check code>` and `decline` answer
 * it on the same board the window uses, for the host and for the joining device. Accepting needs the code the joining device shows, so it is a real comparison and
 * never a blind yes; a request nobody answers is declined by the board's own timeout.
 */
object CliPairingOwner {
    fun run(args: List<String>, board: PairingConfirmationBoard, out: (String) -> Unit): Int {
        val pending = board.pendingJoin.value
        val joining = board.joinerCheck.value
        return when (args.firstOrNull()?.lowercase()) {
            "pending" -> {
                if (pending == null && joining == null) out("No pairing request is waiting.")
                pending?.let { describe(it).forEach(out) }
                joining?.let { out("Pairing with ${it.hostName}. Check code: ${it.checkCode}. If the same code shows on that device, run: fileapex accept <code>") }
                0
            }
            "accept" -> {
                val typed = args.drop(1).joinToString("")
                when {
                    pending == null && joining == null -> { out("No pairing request is waiting."); 1 }
                    pending != null && codeMatches(typed, pending.checkCode) -> { board.decideHost(accepted = true); out("Pairing accepted."); 0 }
                    joining != null && codeMatches(typed, joining.checkCode) -> { board.decideJoiner(confirmed = true); out("Code confirmed."); 0 }
                    else -> { out("The code does not match. Type the code shown on the other device: fileapex accept <code>"); 1 }
                }
            }
            "decline" -> {
                if (pending == null && joining == null) { out("No pairing request is waiting."); 1 } else {
                    if (pending != null) board.decideHost(accepted = false)
                    if (joining != null) board.decideJoiner(confirmed = false)
                    out("Pairing declined.")
                    0
                }
            }
            else -> { out("Usage: fileapex pending | accept <check code> | decline"); 2 }
        }
    }

    fun describe(join: com.fileapex.domain.pairing.PendingJoin): List<String> = buildList {
        add("Pairing request from ${join.deviceName} (${join.deviceId}). Check code: ${join.checkCode}")
        add("If the same code shows on that device, run: fileapex accept <code>. To refuse: fileapex decline")
        when (val hint = join.hint) {
            PairingHint.None -> Unit
            is PairingHint.SameHardware -> add("Warning: the same hardware is already paired as ${hint.names.joinToString()}; accepting replaces that entry.")
            PairingHint.RemovedBefore -> add("Warning: this hardware was removed from the cluster earlier.")
            is PairingHint.SameNameDifferentHardware -> add("Warning: it uses the same name as your paired device ${hint.name} but is different hardware.")
        }
    }

    private fun codeMatches(typed: String, expected: String): Boolean {
        val a = typed.filter { it.isDigit() }.toByteArray()
        val b = expected.filter { it.isDigit() }.toByteArray()
        return a.isNotEmpty() && MessageDigest.isEqual(a, b)
    }
}
