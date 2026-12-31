package com.diegonmarcos.cloudme.health

import android.content.Context
import com.diegonmarcos.cloudme.CloudMeApiData

/** Reads the four data files (cloud-me-api first, the baked assets otherwise). A file missing from the build is a bug and throws, never a blank page. */
fun HealthContent.Companion.load(ctx: Context): HealthContent =
    parse(CloudMeApiData.text(ctx, HOME), CloudMeApiData.text(ctx, FORMULAS), CloudMeApiData.text(ctx, PLAN), CloudMeApiData.text(ctx, WORKOUT))
