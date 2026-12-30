package com.diegonmarcos.capitalfinterm

import com.diegonmarcos.capitalfinterm.json.JSONObject

/** #2389 [Catalog.str] for the files of src/main that still read org.json; it goes with the last of them. */
internal fun Catalog.str(o: JSONObject, key: String): String = if (o.isNull(key)) "" else o.optString(key, "")
