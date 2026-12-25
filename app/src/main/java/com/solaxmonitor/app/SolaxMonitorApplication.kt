package com.solaxmonitor.app

import android.app.Application
import com.solaxmonitor.app.data.live.LiveRepository
import com.solaxmonitor.app.ui.widget.keepWidgetsUpdated
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@HiltAndroidApp
class SolaxMonitorApplication : Application() {
    @Inject lateinit var live: LiveRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        scope.launch { keepWidgetsUpdated(this@SolaxMonitorApplication, live) }
    }
}
