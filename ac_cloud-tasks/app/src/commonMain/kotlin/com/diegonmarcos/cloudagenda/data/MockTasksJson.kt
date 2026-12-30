package com.diegonmarcos.cloudagenda.data

/** The fixture's reader, shared by the APK and the web build. */
fun MockTasks.parse(json: String): List<MockTask> = dataObject(json).optArray("items").objects().map { o ->
    MockTask(
        id = o.getString("id"), kind = o.optString("kind"), title = o.optString("title"), subject = o.optString("subject"),
        status = MockStatus.of(o.optString("status")), startDay = if ("startDay" in o) o.optInt("startDay") else null,
        days = o.optInt("days", 1), progress = o.optInt("progress", 0), parent = o.optString("parent").ifBlank { null },
        detail = o.optString("detail"), project = o.optString("project"), category = o.optString("category"),
    )
}
