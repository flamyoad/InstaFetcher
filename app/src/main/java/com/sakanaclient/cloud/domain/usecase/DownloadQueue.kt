package com.sakanaclient.cloud.domain.usecase

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Runs whole download requests in submission order across app entry points. */
internal object DownloadQueue {
    private val mutex = Mutex()

    suspend fun <T> run(download: suspend () -> T): T = mutex.withLock { download() }
}
