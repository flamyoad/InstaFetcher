package com.sakanaclient.cloud.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.sakanaclient.cloud.MainActivity
import com.sakanaclient.cloud.data.local.DownloadFailureLog
import com.sakanaclient.cloud.data.model.MediaPost
import com.sakanaclient.cloud.data.model.MediaResult
import com.sakanaclient.cloud.data.model.MediaType
import com.sakanaclient.cloud.domain.usecase.DownloadMediaUseCase
import com.sakanaclient.cloud.domain.usecase.DownloadQueue
import com.sakanaclient.cloud.domain.usecase.DownloadResult
import com.sakanaclient.cloud.domain.usecase.ExtractMediaUrlUseCase
import com.sakanaclient.cloud.util.MediaLinkParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import java.util.concurrent.atomic.AtomicInteger

/**
 * Foreground service for downloading media with progress notifications.
 * Queues downloads in submission order.
 */
class DownloadService : Service() {

    companion object {
        private const val TAG = "DownloadService"
        
        const val ACTION_START_DOWNLOAD = "com.sakanaclient.cloud.START_DOWNLOAD"
        const val ACTION_CANCEL_ALL = "com.sakanaclient.cloud.CANCEL_ALL"
        
        const val EXTRA_URLS = "extra_urls"
        const val EXTRA_SHARED_TEXT = "extra_shared_text"
        
        private const val NOTIFICATION_CHANNEL_ID = "download_progress_channel"
        private const val SUMMARY_NOTIFICATION_ID = 1000
        private const val NOTIFICATION_ID_OFFSET = 2000
        
        /**
         * Starts the download service with the given URLs.
         */
        fun startDownload(context: Context, urls: List<String>) {
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_START_DOWNLOAD
                putStringArrayListExtra(EXTRA_URLS, ArrayList(urls))
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
        
        /**
         * Starts the download service with shared text that may contain multiple URLs.
         */
        fun startDownloadFromSharedText(context: Context, sharedText: String) {
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_START_DOWNLOAD
                putExtra(EXTRA_SHARED_TEXT, sharedText)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
    
    private val extractMediaUrlUseCase: ExtractMediaUrlUseCase by inject()
    private val downloadMediaUseCase: DownloadMediaUseCase by inject()
    private val failureLog: DownloadFailureLog by inject()
    private val urlParser: MediaLinkParser by inject()
    private val downloadPreferences: com.sakanaclient.cloud.data.local.DownloadPreferences by inject()
    
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val activeDownloads = mutableMapOf<Int, DownloadTask>()
    private val notificationIdCounter = AtomicInteger(NOTIFICATION_ID_OFFSET)
    
    private var latestStartId = 0
    private var totalDownloads = 0
    private var completedDownloads = 0
    private var failedDownloads = 0
    private var skippedDownloads = 0
    private var partialDownloads = 0
    
    private lateinit var notificationManager: NotificationManager
    
    data class DownloadTask(
        val id: Int,
        val url: String,
        val displayId: String,
        var job: Job? = null,
        var status: DownloadStatus = DownloadStatus.QUEUED,
        var progress: Int = 0,
        var message: String = ""
    )
    
    enum class DownloadStatus {
        QUEUED,
        FETCHING,
        DOWNLOADING,
        COMPLETED,
        SKIPPED,
        FAILED
    }
    
    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(NotificationManager::class.java)
        createNotificationChannel()
    }
    
    override fun onBind(intent: Intent?): IBinder? = null
    
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        when (intent?.action) {
            ACTION_START_DOWNLOAD -> {
                // Start as foreground service immediately
                startForeground(SUMMARY_NOTIFICATION_ID, createSummaryNotification())
                
                val urls = intent.getStringArrayListExtra(EXTRA_URLS)
                val sharedText = intent.getStringExtra(EXTRA_SHARED_TEXT)
                
                
                when {
                    urls != null && urls.isNotEmpty() -> {
                        Log.d(TAG, "Processing ${urls.size} URLs from list")
                        processUrls(urls)
                    }
                    sharedText != null -> {
                        val extractedUrls = urlParser.extractAll(sharedText)
                        Log.d(TAG, "Extracted ${extractedUrls.size} URLs from shared text")
                        if (extractedUrls.isNotEmpty()) {
                            processUrls(extractedUrls)
                        } else {
                            showErrorNotification("No Instagram or Xiaohongshu post links found")
                            stopSelfIfDone()
                        }
                    }
                    else -> {
                        showErrorNotification("No URLs provided")
                        stopSelfIfDone()
                    }
                }
            }
            ACTION_CANCEL_ALL -> {
                cancelAllDownloads()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf(startId)
            }
        }
        
        return START_NOT_STICKY
    }
    
    private fun processUrls(urls: List<String>) {
        totalDownloads += urls.size
        updateSummaryNotification()

        val tasks = urls.map { url ->
            DownloadTask(
                id = notificationIdCounter.getAndIncrement(),
                url = url,
                displayId = urlParser.displayId(url)
            )
        }
        tasks.forEach { task ->
            activeDownloads[task.id] = task
            showDownloadNotification(task)
        }
        tasks.forEach { task ->
            task.job = serviceScope.launch {
                DownloadQueue.run { processDownload(task) }
            }
        }
    }

    private suspend fun processDownload(task: DownloadTask) {
        try {
            // Update status to fetching
            updateTaskStatus(task, DownloadStatus.FETCHING, "Fetching media info...")
            showDownloadNotification(task)
            
            Log.d(TAG, "Fetching media for ${task.displayId}")
            
            when (val result = extractMediaUrlUseCase(task.url)) {
                is MediaResult.Success -> {
                    val media = result.media
                    downloadMedia(task, media)
                }
                is MediaResult.Error -> {
                    updateTaskStatus(task, DownloadStatus.FAILED, result.message)
                    onDownloadFailed(task)
                }
                MediaResult.PreviewOnly -> {
                    updateTaskStatus(task, DownloadStatus.SKIPPED, MediaResult.PreviewOnly.message)
                    failureLog.record(task.url, task.message)
                    showToast(task.message)
                    activeDownloads.remove(task.id)
                    skippedDownloads++
                    showResultNotification(task)
                    updateSummaryNotification()
                    stopSelfIfDone()
                }
                is MediaResult.Loading -> {
                    updateTaskStatus(task, DownloadStatus.FAILED, "Media info unavailable")
                    onDownloadFailed(task)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Error processing download", e)
            updateTaskStatus(task, DownloadStatus.FAILED, e.message ?: "Unknown error")
            onDownloadFailed(task)
        }
    }
    
    private suspend fun downloadMedia(task: DownloadTask, media: MediaPost) {
        updateTaskStatus(task, DownloadStatus.DOWNLOADING, "Downloading...")
        showDownloadNotification(task)
        
        when (media.mediaType) {
            MediaType.CAROUSEL -> {
                // Download all carousel items
                var successCount = 0
                var failCount = 0
                val total = media.carouselMedia.size
                val delayMs = downloadPreferences.getDownloadDelayMs()
                
                media.carouselMedia.forEachIndexed { index, item ->
                    // Add delay between downloads (except for the first one)
                    if (index > 0 && delayMs > 0) {
                        kotlinx.coroutines.delay(delayMs)
                    }
                    
                    val filename = "${media.filenameStem}_${index + 1}_${System.currentTimeMillis()}"
                    task.progress = ((index.toFloat() / total) * 100).toInt()
                    task.message = "Downloading ${index + 1}/$total..."
                    showDownloadNotification(task)
                    
                    val downloadResult = when (item.mediaType) {
                        MediaType.VIDEO -> {
                            item.videoUrl?.let { downloadMediaUseCase.downloadVideo(it, filename) }
                                ?: DownloadResult.Error("No video URL")
                        }
                        else -> downloadMediaUseCase.downloadImage(item.displayUrl, filename)
                    }
                    
                    when (downloadResult) {
                        is DownloadResult.Success -> successCount++
                        is DownloadResult.Error -> {
                            failCount++
                            failureLog.record(task.url, "Item ${index + 1}: ${downloadResult.message}")
                        }
                    }
                }
                
                if (successCount > 0) {
                    val message = if (failCount == 0) {
                        "All $successCount items saved!"
                    } else {
                        "$successCount saved, $failCount failed"
                    }
                    updateTaskStatus(task, DownloadStatus.COMPLETED, message)
                    onDownloadCompleted(task, partial = failCount > 0)
                } else {
                    updateTaskStatus(task, DownloadStatus.FAILED, "Failed to download carousel")
                    onDownloadFailed(task, record = total == 0)
                }
            }
            MediaType.VIDEO -> {
                val filename = "${media.filenameStem}_${System.currentTimeMillis()}"
                val videoUrl = media.videoUrl
                
                if (videoUrl != null) {
                    when (val downloadResult = downloadMediaUseCase.downloadVideo(videoUrl, filename)) {
                        is DownloadResult.Success -> {
                            updateTaskStatus(task, DownloadStatus.COMPLETED, "Video saved!")
                            onDownloadCompleted(task)
                        }
                        is DownloadResult.Error -> {
                            updateTaskStatus(task, DownloadStatus.FAILED, downloadResult.message)
                            onDownloadFailed(task)
                        }
                    }
                } else {
                    updateTaskStatus(task, DownloadStatus.FAILED, "No video URL available")
                    onDownloadFailed(task)
                }
            }
            MediaType.IMAGE -> {
                val filename = "${media.filenameStem}_${System.currentTimeMillis()}"
                
                when (val downloadResult = downloadMediaUseCase.downloadImage(media.displayUrl, filename)) {
                    is DownloadResult.Success -> {
                        updateTaskStatus(task, DownloadStatus.COMPLETED, "Image saved!")
                        onDownloadCompleted(task)
                    }
                    is DownloadResult.Error -> {
                        updateTaskStatus(task, DownloadStatus.FAILED, downloadResult.message)
                        onDownloadFailed(task)
                    }
                }
            }
        }
    }
    
    private fun updateTaskStatus(task: DownloadTask, status: DownloadStatus, message: String) {
        task.status = status
        task.message = message
    }
    
    private fun onDownloadCompleted(
        task: DownloadTask,
        partial: Boolean = false
    ) {
        Log.d(TAG, "Download completed: ${task.displayId}")
        activeDownloads.remove(task.id)
        if (partial) {
            partialDownloads++
        } else {
            completedDownloads++
        }
        showResultNotification(task)
        
        showToast(if (partial) task.message else "Download completed!")
        updateSummaryNotification()
        stopSelfIfDone()
    }
    
    private suspend fun onDownloadFailed(task: DownloadTask, record: Boolean = true) {
        if (record) failureLog.record(task.url, task.message)
        Log.e(TAG, "Download failed: ${task.displayId} - ${task.message}")
        activeDownloads.remove(task.id)
        failedDownloads++
        showFailedNotification(task)
        updateSummaryNotification()
        stopSelfIfDone()
    }
    
    private fun showToast(message: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
        }
    }
    
    private fun stopSelfIfDone() {
        if (activeDownloads.isEmpty() && stopSelfResult(latestStartId)) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            if (totalDownloads > 0) showFinalSummaryNotification()
            totalDownloads = 0
            completedDownloads = 0
            failedDownloads = 0
            partialDownloads = 0
            skippedDownloads = 0
        }
    }

    private fun cancelAllDownloads() {
        activeDownloads.values.forEach { task ->
            task.job?.cancel()
            notificationManager.cancel(task.id)
        }
        activeDownloads.clear()
        totalDownloads = 0
        completedDownloads = 0
        failedDownloads = 0
        partialDownloads = 0
        skippedDownloads = 0
    }

    override fun onDestroy() {
        cancelAllDownloads()
        serviceScope.cancel()
        super.onDestroy()
    }

    // ========== Notification Methods ==========
    
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "Download Progress",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows download progress for Instagram media"
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }
    
    private fun createSummaryNotification(): Notification {
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        
        val cancelIntent = Intent(this, DownloadService::class.java).apply {
            action = ACTION_CANCEL_ALL
        }
        val cancelPendingIntent = PendingIntent.getService(
            this,
            1,
            cancelIntent,
            PendingIntent.FLAG_IMMUTABLE
        )
        
        val finishedCount = completedDownloads + failedDownloads + partialDownloads + skippedDownloads
        val progressText = when {
            totalDownloads == 0 -> "Preparing downloads..."
            else -> "Downloading: $finishedCount/$totalDownloads"
        }
        
        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("SakanaClient")
            .setContentText(progressText)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .addAction(android.R.drawable.ic_delete, "Cancel All", cancelPendingIntent)
            .setProgress(totalDownloads, finishedCount, totalDownloads == 0)
            .setGroup("downloads")
            .setGroupSummary(true)
            .build()
    }
    
    private fun updateSummaryNotification() {
        notificationManager.notify(SUMMARY_NOTIFICATION_ID, createSummaryNotification())
    }
    
    private fun showDownloadNotification(task: DownloadTask) {
        val statusText = when (task.status) {
            DownloadStatus.QUEUED -> "Queued"
            DownloadStatus.FETCHING -> "Fetching info..."
            DownloadStatus.DOWNLOADING -> task.message
            else -> task.message
        }
        
        val notification = NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("@${task.displayId}")
            .setContentText(statusText)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setProgress(100, task.progress, task.status != DownloadStatus.DOWNLOADING)
            .setGroup("downloads")
            .build()
        
        notificationManager.notify(task.id, notification)
    }
    
    private fun showResultNotification(task: DownloadTask) {
        val icon = if (task.status == DownloadStatus.SKIPPED) {
            android.R.drawable.stat_sys_warning
        } else {
            android.R.drawable.stat_sys_download_done
        }
        val notification = NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("@${task.displayId}")
            .setContentText(task.message)
            .setSmallIcon(icon)
            .setOngoing(false)
            .setAutoCancel(true)
            .setGroup("downloads")
            .build()
        
        notificationManager.notify(task.id, notification)
    }
    
    private fun showFailedNotification(task: DownloadTask) {
        val notification = NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("@${task.displayId} - Failed")
            .setContentText(task.message)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setOngoing(false)
            .setAutoCancel(true)
            .setGroup("downloads")
            .build()
        
        notificationManager.notify(task.id, notification)
    }
    
    private fun showErrorNotification(message: String) {
        val notification = NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("SakanaClient")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setOngoing(false)
            .setAutoCancel(true)
            .build()
        
        notificationManager.notify(NOTIFICATION_ID_OFFSET - 1, notification)
    }
    
    private fun showFinalSummaryNotification() {
        val message = when {
            skippedDownloads == totalDownloads -> MediaResult.PreviewOnly.message
            skippedDownloads > 0 -> "$completedDownloads completed, $partialDownloads partial, $skippedDownloads skipped, $failedDownloads failed"
            partialDownloads > 0 -> "$completedDownloads completed, $partialDownloads partial, $failedDownloads failed"
            failedDownloads == 0 && completedDownloads > 0 -> 
                "All $completedDownloads downloads completed!"
            completedDownloads == 0 && failedDownloads > 0 -> 
                "All $failedDownloads downloads failed"
            else -> 
                "$completedDownloads completed, $failedDownloads failed"
        }
        
        val notification = NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("SakanaClient")
            .setContentText(message)
            .setSmallIcon(
                when {
                    failedDownloads > 0 || partialDownloads > 0 -> android.R.drawable.stat_notify_error
                    skippedDownloads > 0 -> android.R.drawable.stat_sys_warning
                    else -> android.R.drawable.stat_sys_download_done
                }
            )
            .setOngoing(false)
            .setAutoCancel(true)
            .build()
        
        notificationManager.notify(SUMMARY_NOTIFICATION_ID, notification)
    }
}
