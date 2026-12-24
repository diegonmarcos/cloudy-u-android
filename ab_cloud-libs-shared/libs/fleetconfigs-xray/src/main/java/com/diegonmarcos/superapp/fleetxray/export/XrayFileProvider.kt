package com.diegonmarcos.superapp.fleetxray.export

import androidx.core.content.FileProvider

/** Hands the share sheet the export zip. Its own class and authority, so an app's own FileProvider never collides with it. */
public class XrayFileProvider : FileProvider()
