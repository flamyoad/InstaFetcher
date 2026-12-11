package com.sakanaclient.cloud.data.local

import android.content.ContentValues
import android.content.Context
import android.database.SQLException
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

data class DownloadFailure(
    val id: Long,
    val timestampMs: Long,
    val url: String?,
    val reason: String
)

class DownloadFailureLog(context: Context) {
    private val database = object : SQLiteOpenHelper(context, "download_failures.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE download_failures (
                    id INTEGER PRIMARY KEY,
                    timestamp_ms INTEGER NOT NULL,
                    url TEXT,
                    reason TEXT NOT NULL
                )
                """.trimIndent()
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            error("No migration from version $oldVersion to $newVersion")
        }
    }
    private val changes = MutableStateFlow(0L)
    private val embeddedUrl = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)

    val failures = changes.map {
        try {
            Result.success(readFailures())
        } catch (e: SQLException) {
            Result.failure(e)
        }
    }.flowOn(Dispatchers.IO)

    suspend fun record(url: String?, reason: String) {
        val timestamp = System.currentTimeMillis()
        withContext(Dispatchers.IO) {
            val values = ContentValues().apply {
                put("timestamp_ms", timestamp)
                put("url", url?.substringBefore('?')?.substringBefore('#'))
                put("reason", embeddedUrl.replace(reason, "[URL]").take(500))
            }
            try {
                database.writableDatabase.insertOrThrow("download_failures", null, values)
                changes.update { it + 1 }
            } catch (e: SQLException) {
                Log.e("DownloadFailureLog", "Could not save download failure", e)
            }
        }
    }

    private fun readFailures(): List<DownloadFailure> = database.readableDatabase.query(
        "download_failures", arrayOf("id", "timestamp_ms", "url", "reason"),
        null, null, null, null, "timestamp_ms DESC, id DESC"
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                add(DownloadFailure(cursor.getLong(0), cursor.getLong(1), cursor.getString(2), cursor.getString(3)))
            }
        }
    }
}
