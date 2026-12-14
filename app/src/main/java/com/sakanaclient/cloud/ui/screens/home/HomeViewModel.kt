package com.sakanaclient.cloud.ui.screens.home

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sakanaclient.cloud.data.local.InstagramCookieManager
import com.sakanaclient.cloud.data.local.DownloadFailureLog
import com.sakanaclient.cloud.data.local.DownloadPreferences
import com.sakanaclient.cloud.data.local.XiaohongshuSession
import com.sakanaclient.cloud.data.model.MediaPost
import com.sakanaclient.cloud.data.model.MediaResult
import com.sakanaclient.cloud.data.model.MediaType
import com.sakanaclient.cloud.domain.usecase.DownloadMediaUseCase
import com.sakanaclient.cloud.domain.usecase.DownloadQueue
import com.sakanaclient.cloud.domain.usecase.DownloadResult
import com.sakanaclient.cloud.domain.usecase.ExtractMediaUrlUseCase
import com.sakanaclient.cloud.util.MediaLinkParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

class HomeViewModel(
    private val extractMediaUrlUseCase: ExtractMediaUrlUseCase,
    private val downloadMediaUseCase: DownloadMediaUseCase,
    private val urlParser: MediaLinkParser,
    private val context: Context,
    private val cookieManager: InstagramCookieManager,
    private val downloadPreferences: DownloadPreferences,
    private val failureLog: DownloadFailureLog,
    private val xiaohongshuSession: XiaohongshuSession
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()
    private var latestDownloadRequest = 0L
    private var pendingPermissionDownload: (() -> Unit)? = null
    
    init {
        // Check login status on init
        refreshLoginStatus()
    }
    
    private fun refreshLoginStatus() {
        val isLoggedIn = cookieManager.isLoggedIn()
        _uiState.update { it.copy(isLoggedIn = isLoggedIn, hasXiaohongshuSession = xiaohongshuSession.hasSession()) }
    }

    /**
     * Handles UI events.
     */
    fun onEvent(event: HomeEvent) {
        when (event) {
            is HomeEvent.UrlChanged -> {
                _uiState.update { it.copy(urlInput = event.url, error = null) }
            }
            is HomeEvent.FetchMedia -> fetchMedia()
            is HomeEvent.DownloadMedia -> downloadCurrentMedia()
            is HomeEvent.DownloadPreviewImage -> downloadCurrentMedia(previewImage = true)
            is HomeEvent.DownloadCarouselItem -> downloadCarouselItem(event.index)
            is HomeEvent.DownloadAllCarouselItems -> downloadAllCarouselItems()
            is HomeEvent.ClearError -> _uiState.update { it.copy(error = null) }
            is HomeEvent.ClearMedia -> _uiState.update { it.copy(media = null, mediaUrl = null, downloadProgress = DownloadProgress.Idle) }
            is HomeEvent.DismissPermissionDialog -> {
                pendingPermissionDownload = null
                _uiState.update { it.copy(showPermissionDialog = false) }
            }
            is HomeEvent.StoragePermissionResult -> {
                val download = pendingPermissionDownload
                pendingPermissionDownload = null
                _uiState.update { it.copy(showPermissionDialog = false) }
                if (event.granted) download?.invoke()
            }
            is HomeEvent.RequestPermission -> _uiState.update { it.copy(showPermissionDialog = true) }
            is HomeEvent.RefreshLoginStatus -> refreshLoginStatus()
            is HomeEvent.ShowLogoutDialog -> _uiState.update { it.copy(showLogoutDialog = true) }
            is HomeEvent.DismissLogoutDialog -> _uiState.update { it.copy(showLogoutDialog = false) }
            is HomeEvent.ConfirmLogout -> {
                cookieManager.clearCookies()
                _uiState.update { it.copy(isLoggedIn = false, showLogoutDialog = false) }
            }
            is HomeEvent.LogoutOfXiaohongshu -> {
                xiaohongshuSession.clear()
                refreshLoginStatus()
            }
        }
    }

    /**
     * Processes a shared URL from an intent.
     */
    fun processSharedUrl(sharedText: String?) {
        if (sharedText.isNullOrBlank()) return
        
        val url = urlParser.extractFromSharedText(sharedText)
        
        if (url != null) {
            _uiState.update { it.copy(urlInput = url) }
            fetchMedia()
        } else {
            _uiState.update { 
                it.copy(
                    urlInput = sharedText,
                    error = "No Instagram or Xiaohongshu post link found in the shared text"
                ) 
            }
        }
    }

    private fun fetchMedia() {
        val input = _uiState.value.urlInput.trim()
        
        if (input.isBlank()) {
            _uiState.update { it.copy(error = "Enter an Instagram or Xiaohongshu link") }
            return
        }
        
        val url = urlParser.extractForPreview(input)
        if (url == null) {
            _uiState.update { it.copy(error = "Enter a valid Instagram or Xiaohongshu link") }
            return
        }
        
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null, media = null, mediaUrl = null, downloadProgress = DownloadProgress.Idle) }
            
            when (val result = extractMediaUrlUseCase(url)) {
                is MediaResult.Success -> {
                    _uiState.update { 
                        it.copy(
                            isLoading = false, 
                            media = result.media,
                            mediaUrl = url,
                            downloadProgress = DownloadProgress.Idle
                        ) 
                    }
                }
                is MediaResult.Error -> {
                    failureLog.record(url, result.message)
                    _uiState.update { 
                        it.copy(
                            isLoading = false, 
                            error = result.message
                        ) 
                    }
                }
                MediaResult.PreviewOnly -> {
                    failureLog.record(url, MediaResult.PreviewOnly.message)
                    _uiState.update { it.copy(isLoading = false, error = MediaResult.PreviewOnly.message) }
                }
                is MediaResult.Loading -> {
                    // Already handled above
                }
            }
        }
    }

    private fun downloadCurrentMedia(previewImage: Boolean = false) {
        val media = _uiState.value.media ?: return
        val imageUrl = if (previewImage) media.storyPreviewImageUrl ?: return else media.displayUrl

        enqueueDownload(media) { url ->
            val suffix = if (previewImage) "_preview" else ""
            val filename = "${media.filenameStem}${suffix}_${System.currentTimeMillis()}"

            val result = if (media.mediaType == MediaType.VIDEO && !previewImage) {
                media.videoUrl?.let { downloadMediaUseCase.downloadVideo(it, filename) }
                    ?: DownloadResult.Error("No video URL available")
            } else {
                downloadMediaUseCase.downloadImage(imageUrl, filename)
            }
            
            when (result) {
                is DownloadResult.Success -> DownloadProgress.Success("Saved to gallery!")
                is DownloadResult.Error -> {
                    failureLog.record(url, result.message)
                    DownloadProgress.Error(result.message)
                }
            }
        }
    }

    private fun downloadCarouselItem(index: Int) {
        val media = _uiState.value.media ?: return
        val item = media.carouselMedia.getOrNull(index) ?: return
        
        enqueueDownload(media) { url ->
            
            val filename = "${media.filenameStem}_${index + 1}_${System.currentTimeMillis()}"
            
            val result = when (item.mediaType) {
                MediaType.VIDEO -> {
                    item.videoUrl?.let { downloadMediaUseCase.downloadVideo(it, filename) }
                        ?: DownloadResult.Error("No video URL available")
                }
                else -> {
                    downloadMediaUseCase.downloadImage(item.displayUrl, filename)
                }
            }
            
            when (result) {
                is DownloadResult.Success -> DownloadProgress.Success("Item ${index + 1} saved!")
                is DownloadResult.Error -> {
                    failureLog.record(url, "Item ${index + 1}: ${result.message}")
                    DownloadProgress.Error(result.message)
                }
            }
        }
    }

    private fun downloadAllCarouselItems() {
        val media = _uiState.value.media ?: return
        
        enqueueDownload(media) { url ->
            
            var successCount = 0
            var failCount = 0
            val delayMs = downloadPreferences.getDownloadDelayMs()
            
            media.carouselMedia.forEachIndexed { index, item ->
                // Add delay between downloads (except for the first one)
                if (index > 0 && delayMs > 0) {
                    delay(delayMs)
                }
                
                val filename = "${media.filenameStem}_${index + 1}_${System.currentTimeMillis()}"
                
                val result = when (item.mediaType) {
                    MediaType.VIDEO -> {
                        item.videoUrl?.let { downloadMediaUseCase.downloadVideo(it, filename) }
                            ?: DownloadResult.Error("No video URL")
                    }
                    else -> {
                        downloadMediaUseCase.downloadImage(item.displayUrl, filename)
                    }
                }
                
                when (result) {
                    is DownloadResult.Success -> successCount++
                    is DownloadResult.Error -> {
                        failCount++
                        failureLog.record(url, "Item ${index + 1}: ${result.message}")
                    }
                }
            }
            
            val message = when {
                failCount == 0 -> "All $successCount items saved!"
                successCount == 0 -> "Failed to download items"
                else -> "$successCount saved, $failCount failed"
            }
            
            if (failCount == media.carouselMedia.size) {
                DownloadProgress.Error(message)
            } else {
                DownloadProgress.Success(message)
            }
        }
    }

    private fun enqueueDownload(media: MediaPost, download: suspend (String?) -> DownloadProgress) {
        if (!hasStoragePermission()) {
            pendingPermissionDownload = {
                if (_uiState.value.media === media) enqueueDownload(media, download)
            }
            _uiState.update { it.copy(showPermissionDialog = true) }
            return
        }

        val url = _uiState.value.mediaUrl
        val request = ++latestDownloadRequest
        updateDownloadProgress(media, request, DownloadProgress.Queued)
        viewModelScope.launch {
            DownloadQueue.run {
                updateDownloadProgress(media, request, DownloadProgress.Downloading)
                updateDownloadProgress(media, request, download(url))
            }
        }
    }

    private fun updateDownloadProgress(
        media: MediaPost,
        request: Long,
        progress: DownloadProgress
    ) {
        _uiState.update { state ->
            if (request == latestDownloadRequest && state.media === media) {
                state.copy(downloadProgress = progress)
            } else {
                state
            }
        }
    }

    private fun hasStoragePermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_IMAGES
            ) == PackageManager.PERMISSION_GRANTED
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Scoped storage - no permission needed for app-created files
            true
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }
}
