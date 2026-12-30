package com.diegonmarcos.superapp.modelcatalogue

import kotlinx.coroutines.CoroutineDispatcher

/* #2490 what each platform answers for this lib: the number and date texts, and the dispatcher blocking work runs on. */
internal expect fun platformFixed2(x: Double): String

/** [x] to three significant figures, trailing zeros dropped (only asked for 0 < x < 1). */
internal expect fun platformThreeFigures(x: Double): String

internal expect fun platformUtcDay(atMs: Long): String

internal expect val catalogueIo: CoroutineDispatcher
