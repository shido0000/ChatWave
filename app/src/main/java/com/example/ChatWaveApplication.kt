package com.example

import android.app.Application
import com.example.di.AppContainer
import com.example.notifications.NotificationHelper

class ChatWaveApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        NotificationHelper.ensureChannel(this)
    }
}
