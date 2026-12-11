package com.sakanaclient.cloud.ui.screens.home

import com.sakanaclient.cloud.data.model.MediaPost

/**
 * UI state for the Home screen.
 */
data class HomeUiState(
    val urlInput: String = "",
    val isLoading: Boolean = false,
    val media: MediaPost? = null,
    val mediaUrl: String? = null,
    val error: String? = null,
    val downloadProgress: DownloadProgress = DownloadProgress.Idle,
    val showPermissionDialog: Boolean = false,
    val isLoggedIn: Boolean = false,
    val hasXiaohongshuSession: Boolean = false,
    val showLogoutDialog: Boolean = false
)

sealed class DownloadProgress {
    val isPending: Boolean get() = this is Queued || this is Downloading

    data object Idle : DownloadProgress()
    data object Queued : DownloadProgress()
    data object Downloading : DownloadProgress()
    data class Success(val message: String) : DownloadProgress()
    data class Error(val message: String) : DownloadProgress()
}

/**
 * Events that can be triggered from the UI.
 */
sealed class HomeEvent {
    data class UrlChanged(val url: String) : HomeEvent()
    data object FetchMedia : HomeEvent()
    data object DownloadMedia : HomeEvent()
    data object DownloadPreviewImage : HomeEvent()
    data class DownloadCarouselItem(val index: Int) : HomeEvent()
    data object DownloadAllCarouselItems : HomeEvent()
    data object ClearError : HomeEvent()
    data object ClearMedia : HomeEvent()
    data object DismissPermissionDialog : HomeEvent()
    data object RequestPermission : HomeEvent()
    data class StoragePermissionResult(val granted: Boolean) : HomeEvent()
    data object RefreshLoginStatus : HomeEvent()
    data object ShowLogoutDialog : HomeEvent()
    data object DismissLogoutDialog : HomeEvent()
    data object ConfirmLogout : HomeEvent()
    data object LogoutOfXiaohongshu : HomeEvent()
}
