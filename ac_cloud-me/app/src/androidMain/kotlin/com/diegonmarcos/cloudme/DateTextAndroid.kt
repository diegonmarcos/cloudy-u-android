package com.diegonmarcos.cloudme

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal actual fun localDateText(atMs: Long, text: DateText): String = SimpleDateFormat(
    when (text) { DateText.DAY -> "EEE d MMM"; DateText.MONTH -> "MMMM yyyy"; DateText.TIME -> "HH:mm" }, Locale.getDefault(),
).format(Date(atMs))
