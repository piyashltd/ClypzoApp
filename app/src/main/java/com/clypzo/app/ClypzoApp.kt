package com.clypzo.app

import android.app.Application
import com.clypzo.app.di.AppContainer

/** Application entry point; owns the manual dependency graph (no login/session). */
class ClypzoApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
