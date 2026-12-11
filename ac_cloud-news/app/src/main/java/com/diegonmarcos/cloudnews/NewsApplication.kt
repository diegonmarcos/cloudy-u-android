package com.diegonmarcos.cloudnews

import android.app.Application
import com.diegonmarcos.superapp.devtools.UnreadReport

/** #2093 Cloud News' Application: only sets the producer of the fleet unread report ([NewsUnreadReport]), computed when the door is asked. */
class NewsApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        UnreadReport.producer = { c -> NewsUnreadReport.read(c) }
    }
}
