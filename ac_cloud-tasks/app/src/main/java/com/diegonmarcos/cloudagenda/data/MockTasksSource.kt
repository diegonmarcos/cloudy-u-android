package com.diegonmarcos.cloudagenda.data

import android.content.Context
import org.json.JSONObject

/** The APK's half of [MockTasks]: the fixture read from its assets (org.json stays on the phone). */
fun MockTasks.parse(json: String): List<MockTask> {
    val arr = JSONObject(json).optJSONArray("items") ?: return emptyList()
    return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map { o ->
        MockTask(
            id = o.getString("id"), kind = o.optString("kind"), title = o.optString("title"), subject = o.optString("subject"),
            status = MockStatus.of(o.optString("status")), startDay = if (o.has("startDay")) o.optInt("startDay") else null,
            days = o.optInt("days", 1), progress = o.optInt("progress", 0), parent = o.optString("parent").ifBlank { null },
            detail = o.optString("detail"), project = o.optString("project"), category = o.optString("category"),
        )
    }
}

fun MockTasks.load(context: Context): List<MockTask> =
    runCatching { parse(context.assets.open(ASSET).bufferedReader().use { it.readText() }) }.getOrDefault(emptyList())
