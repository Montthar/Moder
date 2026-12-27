package com.example.data

import android.content.Context
import android.net.Uri

/**
 * Stores device-local persisted video document URIs (obtained via OpenDocument
 * with FLAG_GRANT_READ_URI_PERMISSION) so WorkManager can upload scheduled videos
 * automatically in the background without requesting broad storage permissions.
 */
object PendingVideoStore {
    private const val PREFS_NAME = "pending_youtube_uploads"
    private const val KEY_PREFIX = "uri_"
    private const val KEY_LAST_RUN = "last_autopilot_run_ms"
    private const val KEY_LAST_SUMMARY = "last_autopilot_summary"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveVideoUri(context: Context, projectId: String, uri: Uri) {
        prefs(context).edit()
            .putString(KEY_PREFIX + projectId, uri.toString())
            .apply()
    }

    fun getVideoUri(context: Context, projectId: String): Uri? {
        val raw = prefs(context).getString(KEY_PREFIX + projectId, null) ?: return null
        return runCatching { Uri.parse(raw) }.getOrNull()
    }

    fun removeVideoUri(context: Context, projectId: String) {
        prefs(context).edit()
            .remove(KEY_PREFIX + projectId)
            .apply()
    }

    fun getAttachedProjectIds(context: Context): Set<String> {
        return prefs(context).all.keys
            .filter { it.startsWith(KEY_PREFIX) }
            .map { it.removePrefix(KEY_PREFIX) }
            .toSet()
    }

    fun recordAutopilotRun(context: Context, summary: String) {
        prefs(context).edit()
            .putLong(KEY_LAST_RUN, System.currentTimeMillis())
            .putString(KEY_LAST_SUMMARY, summary)
            .apply()
    }

    fun getLastRunMillis(context: Context): Long =
        prefs(context).getLong(KEY_LAST_RUN, 0L)

    fun getLastRunSummary(context: Context): String =
        prefs(context).getString(KEY_LAST_SUMMARY, "").orEmpty()
}
