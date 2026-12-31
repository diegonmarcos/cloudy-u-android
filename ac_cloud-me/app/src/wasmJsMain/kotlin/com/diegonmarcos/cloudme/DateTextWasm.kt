package com.diegonmarcos.cloudme

import com.diegonmarcos.fleet.platform.FleetClock

private val WEEKDAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
private val MONTHS = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")

internal actual fun localDateText(atMs: Long, text: DateText): String {
    val d = TasksModel.date(atMs)
    return when (text) {
        DateText.DAY -> "${WEEKDAYS[d.dayOfWeek.value - 1]} ${d.dayOfMonth} ${MONTHS[d.monthValue - 1].take(3)}"
        DateText.MONTH -> "${MONTHS[d.monthValue - 1]} ${d.year}"
        DateText.TIME -> FleetClock.hm(atMs)
    }
}
