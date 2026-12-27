package com.sahalikhon.shirabe

import android.app.Application
import com.sahalikhon.shirabe.data.CrashLog

/**
 * Installs the crash recorder before any activity/service starts, so
 * even a cold-start crash lands in crash.log (Settings > About shows
 * it with copy/share) instead of vanishing.
 */
class ShirabeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
    }
}
