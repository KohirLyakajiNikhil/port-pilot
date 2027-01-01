package com.portpilot.app.util

import android.app.Activity
import android.app.Application
import android.os.Bundle

/**
 * Tracks whether any activity is visible. Used to fire "command finished"
 * notifications only while Port Pilot is in the background — when the user is
 * looking at the app, the output is already on screen.
 */
object AppForegroundTracker {

    @Volatile
    var isForeground: Boolean = true
        private set

    private var startedCount = 0

    fun register(application: Application) {
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                startedCount++
                isForeground = true
            }

            override fun onActivityStopped(activity: Activity) {
                startedCount = (startedCount - 1).coerceAtLeast(0)
                isForeground = startedCount > 0
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }
}
