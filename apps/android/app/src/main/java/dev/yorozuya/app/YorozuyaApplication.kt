package dev.yorozuya.app

import android.app.Application
import dev.yorozuya.app.core.di.AppContainer
import dev.yorozuya.app.core.util.CrashDiagnostics

class YorozuyaApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        CrashDiagnostics.install(this)
        container = AppContainer(this)
    }
}
