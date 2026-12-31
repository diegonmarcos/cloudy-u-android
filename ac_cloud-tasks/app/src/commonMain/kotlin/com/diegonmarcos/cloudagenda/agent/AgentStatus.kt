package com.diegonmarcos.cloudagenda.agent

/** The last-run status words the Agent page maps to its banner. */
object AgentStatus {
    const val DISABLED = "disabled"
    const val NOT_CONFIGURED = "not_configured"
    const val BACKEND_NOT_DEPLOYED = "backend_not_deployed"
    const val MAIL_UNAVAILABLE = "mail_unavailable"
    const val JMAP_NOT_BUILT = "jmap_reader_not_built"
    const val OK = "ok"
    const val ERROR = "error"
}
