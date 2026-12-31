package com.diegonmarcos.cloudagenda.data

import android.content.Intent
import java.time.ZoneId

/** The APK's Intent reader of [MailIntents]. */
fun MailIntents.fromIntent(i: Intent, zone: ZoneId = ZoneId.systemDefault()): MailIntents.IncomingTask? {
    if (i.action != ACTION_NEW_TASK) return null
    val ex = i.extras ?: return null
    @Suppress("DEPRECATION")
    val map = ex.keySet().associateWith { ex.get(it) }
    return taskOf(i.action, map, zone.id)
}
