package com.dpsmpx.dpcall

import android.app.Application
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.call.CallNotifications
import com.dpsmpx.dpcall.call.ListenService
import com.dpsmpx.dpcall.call.RelaySignaling
import com.dpsmpx.dpcall.util.Diagnostics

class DpCallApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // The isolated inference and QA workers must never start DP Call's diagnostics,
        // databases, signaling, notifications or listening service.
        if (android.os.Build.VERSION.SDK_INT >= 28 &&
            getProcessName() in setOf(packageName + ":llm_worker", packageName + ":local_inference")) return
        Diagnostics.install(this)
        CallNotifications.ensureChannels(this)
        CallManager.init(this)
        // Связь с релеями нужна всегда, пока жив процесс; сервис удерживает его в фоне.
        RelaySignaling.start(this)
        ListenService.sync(this)
    }
}
