package com.diegonmarcos.cloudagenda.agent

import com.diegonmarcos.cloudagenda.data.AgentConfig
import com.diegonmarcos.cloudagenda.data.ProposalDraft

/** What the runner reads and writes: the declaration, the run record, the proposals. Every TasksStore is one. */
interface AgentStore {
    fun agentConfig(): AgentConfig
    fun recordAgentRun(at: Long, status: String, detail: String)
    fun addProposals(drafts: List<ProposalDraft>): Int
}
