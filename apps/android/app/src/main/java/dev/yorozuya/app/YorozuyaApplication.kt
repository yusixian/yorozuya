package dev.yorozuya.app

import android.app.Activity
import android.app.Application
import android.os.Bundle
import dev.yorozuya.app.core.di.AppContainer
import dev.yorozuya.app.core.util.CrashDiagnostics
import dev.yorozuya.app.tools.audio.RecordingKeepAliveHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 追踪 App 是否处于前台，用于控制长录音后台灵动胶囊的自动显隐。
 */
object AppForegroundTracker {
    private val _isInForeground = MutableStateFlow(true)
    val isInForeground: StateFlow<Boolean> = _isInForeground.asStateFlow()

    private var startedActivityCount = 0

    internal fun onActivityStarted() {
        startedActivityCount += 1
        if (!_isInForeground.value) {
            _isInForeground.value = true
        }
    }

    internal fun onActivityStopped(isChangingConfigurations: Boolean) {
        if (isChangingConfigurations) return
        startedActivityCount = (startedActivityCount - 1).coerceAtLeast(0)
        if (startedActivityCount == 0 && _isInForeground.value) {
            _isInForeground.value = false
        }
    }
}

class YorozuyaApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        CrashDiagnostics.install(this)
        RecordingKeepAliveHelper.init(this)
        container = AppContainer(this)

        registerActivityLifecycleCallbacks(
            object : ActivityLifecycleCallbacks {
                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
                override fun onActivityStarted(activity: Activity) {
                    AppForegroundTracker.onActivityStarted()
                }
                override fun onActivityResumed(activity: Activity) = Unit
                override fun onActivityPaused(activity: Activity) = Unit
                override fun onActivityStopped(activity: Activity) {
                    AppForegroundTracker.onActivityStopped(activity.isChangingConfigurations)
                }
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
                override fun onActivityDestroyed(activity: Activity) = Unit
            },
        )
    }
}
