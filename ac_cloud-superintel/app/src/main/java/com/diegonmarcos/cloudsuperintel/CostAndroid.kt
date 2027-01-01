package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.notificationcenter.AiUsageClient
import com.diegonmarcos.superapp.notificationcenter.AiUsageModel

/** One read of the table through the shared client, the declared bases in order; null body = no answer (the reason is the second). */
fun Cost.fetch(cfg: CostConfig, bearer: String): Pair<AiUsageModel.Snapshot?, String> =
    when (val out = AiUsageClient.fetchAny(cfg.bases, bearer, AiUsageClient.fleetTransport, AiUsageClient.plainTransport)) {
        is AiUsageClient.Outcome.Ok -> AiUsageModel.parse(out.body) to out.via
        is AiUsageClient.Outcome.Failed -> null to out.reason
    }
