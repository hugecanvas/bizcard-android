package com.jplee.bizcard

import android.app.Application
import com.jplee.bizcard.di.AppContainer

class BizCardApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.cardScanner.schedulePeriodicScan()
    }
}
