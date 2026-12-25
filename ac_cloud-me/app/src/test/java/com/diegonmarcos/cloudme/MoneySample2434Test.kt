package com.diegonmarcos.cloudme

import android.app.Application
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #2434 MoneySampleChecks under Gradle: Robolectric only for a real org.json. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MoneySample2434Test : MoneySampleChecks()
