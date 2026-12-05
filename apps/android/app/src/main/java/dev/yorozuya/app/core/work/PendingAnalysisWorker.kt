package dev.yorozuya.app.core.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.yorozuya.app.YorozuyaApplication

/**
 * 断网恢复自动补跑 Worker：
 * 当网络恢复时扫描本地 PENDING / PARTIAL_ERROR / ERROR 记录，
 * 利用已缓存的 chunkTranscript 只重试失败或未处理的切片与解读。
 */
class PendingAnalysisWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? YorozuyaApplication ?: return Result.failure()
        val container = app.container
        val defaultProvider = container.repository.getDefaultProvider() ?: return Result.success()
        if (!container.repository.hasProviderApiKey(defaultProvider)) return Result.success()

        val presets = container.repository.getBuiltinPresets()
        val retryables = container.repository.getRetryableRecords()
        var hasTransientFailure = false

        retryables.forEach { record ->
            val preset = presets.firstOrNull { it.id == record.promptPresetId } ?: presets.firstOrNull() ?: return@forEach
            val res = container.analysisOrchestrator.analyzeRecord(
                recordId = record.id,
                preset = preset,
                providerOverride = defaultProvider,
            )
            if (res.isFailure) {
                hasTransientFailure = true
            }
        }

        return if (hasTransientFailure) Result.retry() else Result.success()
    }
}

object PendingAnalysisScheduler {
    private const val UNIQUE_WORK_NAME = "yorozuya_pending_analysis_sync"

    fun enqueueWhenConnected(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<PendingAnalysisWorker>()
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            UNIQUE_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request,
        )
    }
}
