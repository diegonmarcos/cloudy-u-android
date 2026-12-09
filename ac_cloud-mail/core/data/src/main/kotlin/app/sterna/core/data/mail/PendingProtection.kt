package app.sterna.core.data.mail

/**
 * #2064 step 3 (T6): what the projection may not overwrite. A row is protected while a user action on it waits in
 * `pending_ops` ([pending], durable, survives a restart) OR while the short in-memory guard holds it ([recent], the
 * ack-to-echo gap). Either alone is not enough: the in-memory guard vanishes with the process, the log is empty again
 * between the ack and the server's echo.
 */
object PendingProtection {
    fun rule(pending: Set<String>, recent: (String) -> Boolean): (String) -> Boolean = { id -> id in pending || recent(id) }
}
