package com.sakanaclient.cloud.ui.screens.downloads

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sakanaclient.cloud.data.local.DownloadFailureLog
import org.koin.compose.koinInject
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadFailuresScreen(
    onBackClick: () -> Unit,
    failureLog: DownloadFailureLog = koinInject()
) {
    val result by failureLog.failures.collectAsStateWithLifecycle(initialValue = null)
    val context = LocalContext.current
    BackHandler(onBack = onBackClick)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Download Failures & Warnings") },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        val failures = result?.getOrNull()
        val status = when {
            result == null -> "Loading download log…"
            failures == null -> "Could not load the download log."
            failures.isEmpty() -> "No download failures or warnings recorded."
            else -> null
        }
        if (status != null) {
            Text(status, modifier = Modifier.padding(padding).padding(16.dp))
        } else {
            val dateFormat = DateFormat.getDateFormat(context)
            val timeFormat = DateFormat.getTimeFormat(context)
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(failures.orEmpty(), key = { it.id }) { failure ->
                    val timestamp = Date(failure.timestampMs)
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                "${dateFormat.format(timestamp)} · ${timeFormat.format(timestamp)}",
                                style = MaterialTheme.typography.labelMedium
                            )
                            SelectionContainer {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    failure.url?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                                    Text(failure.reason, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
