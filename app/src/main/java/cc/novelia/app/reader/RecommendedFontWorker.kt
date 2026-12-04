package cc.novelia.app.reader

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.*
import cc.novelia.app.MainActivity
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.R
import cc.novelia.app.data.model.LanguageFonts
import cc.novelia.app.data.storage.appJson
import cc.novelia.app.data.updates.AppNotifications
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.io.IOException
import java.util.concurrent.TimeUnit

internal object RecommendedFontWork {
    const val NAME = "download-recommended-fonts"
    const val ORIGINAL = "originalFonts"
    const val ERROR = "error"
    const val APPLIED = "applied"

    fun observe(context: Context) = WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(NAME).map { jobs ->
        jobs.firstOrNull { !it.state.isFinished } ?: jobs.firstOrNull()
    }

    fun enqueue(context: Context, original: LanguageFonts, needsNetwork: Boolean,
        worker: Class<out RecommendedFontWorker> = RecommendedFontWorker::class.java): Operation {
        val request = OneTimeWorkRequest.Builder(worker)
            .setInputData(workDataOf(ORIGINAL to appJson.encodeToString(original)))
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
        if (needsNetwork) {
            val wifiOnly = (context.applicationContext as NoveliaApplication).store.state.value.wifiOnly
            request.setConstraints(Constraints.Builder()
                .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
        }
        return WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.KEEP, request.build())
    }

    fun progress(data: Data): FontDownloadProgress? = data.getString("font")?.let {
        FontDownloadProgress(it, data.getLong("received", 0), data.getLong("total", 0))
    }
}

internal open class RecommendedFontWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    private val app get() = applicationContext as NoveliaApplication
    protected open val client get() = app.ech.publicClient()
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val notificationId = id.hashCode() or 1

    private val notificationBuilder by lazy {
        val channel = "recommended-font-downloads"
        notifications.createNotificationChannel(NotificationChannel(channel, "推荐字体下载", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(app, notificationId, Intent(app, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        NotificationCompat.Builder(app, channel).setSmallIcon(R.drawable.ic_launcher)
            .setContentIntent(open).setOnlyAlertOnce(true).setOngoing(true)
            .addAction(0, "取消下载", WorkManager.getInstance(app).createCancelPendingIntent(id))
    }

    private fun notification(progress: FontDownloadProgress?) = notificationBuilder
        .setContentTitle(progress?.let { "正在下载${it.label}" } ?: "正在准备推荐字体")
        .setContentText(progress?.detail).setProgress(100, progress?.percent ?: 0, progress == null).build()

    override suspend fun getForegroundInfo() = ForegroundInfo(notificationId, notification(null))

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val original = inputData.getString(RecommendedFontWork.ORIGINAL)?.let { appJson.decodeFromString<LanguageFonts>(it) }
            ?: return@withContext Result.failure()
        try {
            RecommendedFonts.download(app, client).collect { progress ->
                setProgress(workDataOf("font" to progress.label, "received" to progress.received, "total" to progress.total))
                if (notifications.areNotificationsEnabled()) notifications.notify(notificationId, notification(progress))
            }
            ensureActive()
            check(app.store.recoveryIssue.value == null) { "字体已就绪，请先恢复本地资料再应用" }
            val job = coroutineContext
            var applied = false
            app.store.updateAndFlush { state ->
                job.ensureActive()
                applied = state.interfaceFonts == original || state.interfaceFonts == RecommendedFonts.fonts
                if (applied) state.copy(interfaceFonts = RecommendedFonts.fonts) else state
            }
            val message = if (applied) "已应用到界面字体" else "已保留你新选的字体，可在设置中应用推荐字体"
            AppNotifications.show(app, RecommendedFontWork.NAME.hashCode(), "推荐字体已就绪", message)
            Result.success(workDataOf(RecommendedFontWork.APPLIED to applied))
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            if (e is IOException && runAttemptCount < 2) return@withContext Result.retry()
            val reason = if (e is IOException) "字体下载中断，请检查网络后重试" else e.message?.take(180) ?: "字体下载失败，请重试"
            AppNotifications.show(app, RecommendedFontWork.NAME.hashCode(), "推荐字体下载失败", reason)
            Result.failure(workDataOf(RecommendedFontWork.ERROR to reason))
        } finally {
            notifications.cancel(notificationId)
        }
    }
}
