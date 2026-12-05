package dev.yorozuya.app.core.util

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import dev.yorozuya.app.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 轻量本地崩溃与异常退出诊断器：
 * - 捕获未捕获的 Java/Kotlin 异常并落盘到 filesDir/last_crash.txt
 * - 记录关键步骤面包屑（last_breadcrumbs.txt），精准定位原生 JNI/音频管线卡点
 * - Android 11+ 读取系统 ApplicationExitInfo（可捕获原生 SIGABRT/SIGSEGV/OOM 退出原因与堆栈）
 */
object CrashDiagnostics {
    @Volatile
    private var crashFile: File? = null

    @Volatile
    private var breadcrumbFile: File? = null

    fun install(context: Context) {
        val dir = context.applicationContext.filesDir
        crashFile = File(dir, "last_crash.txt")
        breadcrumbFile = File(dir, "last_breadcrumbs.txt")

        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
                val report = buildString {
                    appendLine("=== Java/Kotlin Uncaught Exception ===")
                    appendLine("Time: $ts")
                    appendLine("Version: v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · ${BuildConfig.GIT_SHA}")
                    appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (SDK ${Build.VERSION.SDK_INT})")
                    appendLine("Thread: ${thread.name}")
                    appendLine(sw.toString())
                }
                crashFile?.writeText(report)
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    fun breadcrumb(step: String) {
        runCatching {
            val f = breadcrumbFile ?: return
            val ts = SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()).format(Date())
            val existing = if (f.exists()) f.readLines().takeLast(30) else emptyList()
            val updated = (existing + "[$ts] $step").joinToString("\n")
            f.writeText(updated)
        }
    }

    fun buildReport(context: Context): String {
        val sb = StringBuilder()
        sb.appendLine("App: v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · ${BuildConfig.GIT_SHA}")
        sb.appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        sb.appendLine()

        val cf = File(context.filesDir, "last_crash.txt")
        if (cf.exists() && cf.length() > 0L) {
            sb.appendLine(cf.readText().trim())
            sb.appendLine()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                val exits = am.getHistoricalProcessExitReasons(context.packageName, 0, 5)
                val abnormal = exits.filter {
                    it.reason in setOf(
                        ApplicationExitInfo.REASON_CRASH,
                        ApplicationExitInfo.REASON_CRASH_NATIVE,
                        ApplicationExitInfo.REASON_ANR,
                        ApplicationExitInfo.REASON_LOW_MEMORY,
                        ApplicationExitInfo.REASON_SIGNALED,
                    )
                }
                if (abnormal.isNotEmpty()) {
                    sb.appendLine("=== System Process Exit Reasons (Android 11+) ===")
                    val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
                    abnormal.take(3).forEach { info ->
                        sb.appendLine(
                            "- [${fmt.format(Date(info.timestamp))}] reason=${reasonName(info.reason)} status=${info.status} pss=${info.pss}KB desc=${info.description ?: "-"}",
                        )
                        runCatching {
                            info.traceInputStream?.bufferedReader()?.use { reader ->
                                val lines = reader.readLines().take(28)
                                if (lines.isNotEmpty()) {
                                    sb.appendLine("  Trace:")
                                    lines.forEach { line -> sb.appendLine("    $line") }
                                }
                            }
                        }
                    }
                    sb.appendLine()
                }
            }
        }

        val bf = File(context.filesDir, "last_breadcrumbs.txt")
        if (bf.exists() && bf.length() > 0L) {
            sb.appendLine("=== Recent Audio/ASR Breadcrumbs ===")
            sb.appendLine(bf.readText().trim())
        }

        return sb.toString().trim().ifEmpty { "暂无异常崩溃记录" }
    }

    fun clear(context: Context) {
        runCatching { File(context.filesDir, "last_crash.txt").delete() }
        runCatching { File(context.filesDir, "last_breadcrumbs.txt").delete() }
    }

    private fun reasonName(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_CRASH -> "CRASH_JAVA"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE"
        ApplicationExitInfo.REASON_ANR -> "ANR"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
        ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
        else -> "REASON_$reason"
    }
}
