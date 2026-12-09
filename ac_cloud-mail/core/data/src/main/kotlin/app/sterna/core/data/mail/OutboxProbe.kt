package app.sterna.core.data.mail

/**
 * #2064 step 9 (T26): the decision on an interrupted send once the server answered: found by its Message-ID = it went
 * out, the row is done and NOTHING is sent again; not found = it is queued again (once: the next interruption is asked
 * again). Pure, so the JVM test executes the rule the repository runs.
 */
object OutboxProbe {
    suspend fun settle(found: Boolean, complete: suspend () -> Unit, requeue: suspend () -> Unit): MailRepository.SendProbe =
        if (found) {
            complete()
            MailRepository.SendProbe.FOUND
        } else {
            requeue()
            MailRepository.SendProbe.NOT_FOUND
        }
}
