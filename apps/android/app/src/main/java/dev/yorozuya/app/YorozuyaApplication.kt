package dev.yorozuya.app

import android.app.Application
import dev.yorozuya.app.core.di.AppContainer

class YorozuyaApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
