package com.bitwarden.ui.platform.base.util

import android.os.Build

/** True under Robolectric; the web twin is always false. */
internal fun isRobolectric(): Boolean = "robolectric" == Build.FINGERPRINT
