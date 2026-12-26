package com.fileapex.cli

/** What became of a send that went through the queue. Only the [targets] missing from [online] are waiting. */
internal fun queuedSendText(names: Map<String, String>, online: Set<String>, targets: List<String>): String {
    val (sending, waiting) = targets.partition { it in online }
    fun list(ids: List<String>) = ids.joinToString(", ") { names[it] ?: it }
    return listOfNotNull(
        "Sending to ${list(sending)} in the background. The queue shows what is left.".takeIf { sending.isNotEmpty() },
        "${list(waiting)} ${if (waiting.size == 1) "is" else "are"} offline. The transfer waits in the queue.".takeIf { waiting.isNotEmpty() }
    ).joinToString(" ")
}
