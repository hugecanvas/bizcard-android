package com.jplee.bizcard

import android.app.Application
import com.jplee.bizcard.data.backup.TransferFiles
import com.jplee.bizcard.di.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BizCardApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        CoroutineScope(Dispatchers.IO).launch { TransferFiles.clearPreviousSessions(cacheDir) }
        container = AppContainer(this)
        container.cardScanner.schedulePeriodicScan()
    }
}
