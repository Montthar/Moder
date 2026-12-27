package com.example.data

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import android.util.Log
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import okio.source
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

sealed interface YouTubeAuthOutcome {
    data class Authorized(val accessToken: String) : YouTubeAuthOutcome
    data class NeedsResolution(val intentSender: IntentSender) : YouTubeAuthOutcome
    data class Failed(val message: String) : YouTubeAuthOutcome
}

class YouTubeConnector {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    private val scopes = listOf(
        Scope("https://www.googleapis.com/auth/youtube.readonly"),
        Scope("https://www.googleapis.com/auth/youtube.upload")
    )

    suspend fun requestAuthorization(activity: Activity): YouTubeAuthOutcome {
        return try {
            val request = AuthorizationRequest.builder()
                .setRequestedScopes(scopes)
                .build()
            val result = Identity.getAuthorizationClient(activity).authorize(request).await()
            parseAuthorizationResult(result)
        } catch (e: Exception) {
            Log.e(TAG, "YouTube authorization request failed", e)
            YouTubeAuthOutcome.Failed(
                e.localizedMessage ?: "تعذر طلب إذن الربط مع قناة يوتيوب من حساب Google."
            )
        }
    }

    /**
     * Attempts to fetch an in-memory access token silently in the background (e.g. from WorkManager)
     * without launching UI. Returns null if user consent or resolution is still required.
     */
    suspend fun tryAuthorizeSilently(context: Context): String? {
        return try {
            val request = AuthorizationRequest.builder()
                .setRequestedScopes(scopes)
                .build()
            val result = Identity.getAuthorizationClient(context.applicationContext)
                .authorize(request)
                .await()
            if (result.hasResolution()) null else result.accessToken?.takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            Log.w(TAG, "Silent YouTube authorization unavailable in background: ${e.message}")
            null
        }
    }

    fun handleAuthorizationResultIntent(activity: Activity, data: Intent?): YouTubeAuthOutcome {
        return try {
            val result = Identity.getAuthorizationClient(activity)
                .getAuthorizationResultFromIntent(data)
            parseAuthorizationResult(result)
        } catch (e: Exception) {
            Log.e(TAG, "YouTube authorization intent parse failed", e)
            YouTubeAuthOutcome.Failed(
                e.localizedMessage ?: "تم إلغاء الربط أو فشل التحقق من صلاحيات يوتيوب."
            )
        }
    }

    private fun parseAuthorizationResult(result: AuthorizationResult): YouTubeAuthOutcome {
        return if (result.hasResolution()) {
            val pendingIntent = result.pendingIntent
                ?: return YouTubeAuthOutcome.Failed("تعذر فتح شاشة موافقة Google.")
            YouTubeAuthOutcome.NeedsResolution(pendingIntent.intentSender)
        } else {
            val token = result.accessToken
            if (!token.isNullOrBlank()) {
                YouTubeAuthOutcome.Authorized(token)
            } else {
                YouTubeAuthOutcome.Failed("لم يمنح حساب Google صلاحية الوصول لقناة يوتيوب.")
            }
        }
    }

    suspend fun fetchMyChannel(accessToken: String): Result<YouTubeChannelInfo> =
        withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder()
                    .url("https://www.googleapis.com/youtube/v3/channels?part=snippet,statistics&mine=true")
                    .addHeader("Authorization", "Bearer $accessToken")
                    .get()
                    .build()
                client.newCall(request).execute().use { response ->
                    val bodyStr = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        return@withContext Result.failure(
                            IllegalStateException(parseYouTubeApiError(response.code, bodyStr))
                        )
                    }
                    val items = JSONObject(bodyStr).optJSONArray("items")
                    if (items == null || items.length() == 0) {
                        return@withContext Result.failure(
                            IllegalStateException("لا توجد قناة يوتيوب مرتبطة بهذا الحساب بعد.")
                        )
                    }
                    val ch = items.getJSONObject(0)
                    val snippet = ch.optJSONObject("snippet")
                    val stats = ch.optJSONObject("statistics")
                    val thumbs = snippet?.optJSONObject("thumbnails")
                    val avatar = thumbs?.optJSONObject("medium")?.optString("url")
                        ?: thumbs?.optJSONObject("default")?.optString("url")
                    Result.success(
                        YouTubeChannelInfo(
                            channelId = ch.optString("id"),
                            title = snippet?.optString("title").orEmpty().ifBlank { "قناتي" },
                            handle = snippet?.optString("customUrl")?.takeIf { it.isNotBlank() },
                            avatarUrl = avatar?.takeIf { it.isNotBlank() },
                            subscriberCount = stats?.optString("subscriberCount")?.toLongOrNull() ?: 0L,
                            videoCount = stats?.optString("videoCount")?.toLongOrNull() ?: 0L,
                            viewCount = stats?.optString("viewCount")?.toLongOrNull() ?: 0L
                        )
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "fetchMyChannel failed", e)
                Result.failure(e)
            }
        }

    suspend fun fetchRecentVideos(accessToken: String): Result<List<YouTubeVideoSummary>> =
        withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder()
                    .url("https://www.googleapis.com/youtube/v3/search?part=snippet&forMine=true&type=video&order=date&maxResults=8")
                    .addHeader("Authorization", "Bearer $accessToken")
                    .get()
                    .build()
                client.newCall(request).execute().use { response ->
                    val bodyStr = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        return@withContext Result.failure(
                            IllegalStateException(parseYouTubeApiError(response.code, bodyStr))
                        )
                    }
                    val items = JSONObject(bodyStr).optJSONArray("items") ?: JSONArray()
                    val list = (0 until items.length()).mapNotNull { i ->
                        val item = items.optJSONObject(i) ?: return@mapNotNull null
                        val videoId = item.optJSONObject("id")?.optString("videoId").orEmpty()
                        if (videoId.isBlank()) return@mapNotNull null
                        val snippet = item.optJSONObject("snippet")
                        val thumb = snippet?.optJSONObject("thumbnails")
                            ?.optJSONObject("medium")?.optString("url")
                        YouTubeVideoSummary(
                            videoId = videoId,
                            title = snippet?.optString("title").orEmpty(),
                            publishedAt = snippet?.optString("publishedAt").orEmpty().take(10),
                            thumbnailUrl = thumb?.takeIf { it.isNotBlank() }
                        )
                    }
                    Result.success(list)
                }
            } catch (e: Exception) {
                Log.e(TAG, "fetchRecentVideos failed", e)
                Result.failure(e)
            }
        }

    suspend fun uploadVideoToYouTube(
        context: Context,
        accessToken: String,
        videoUri: Uri,
        project: VideoProject,
        privacyStatus: String = "private",
        publishAtIso: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val mimeType = context.contentResolver.getType(videoUri) ?: "video/mp4"
            val metadata = JSONObject().apply {
                put(
                    "snippet",
                    JSONObject().apply {
                        put("title", project.title.take(100))
                        put("description", project.description.take(4900))
                        put("tags", JSONArray(project.tags.take(15)))
                        put("categoryId", "28")
                        put("defaultLanguage", "ar")
                    }
                )
                put(
                    "status",
                    JSONObject().apply {
                        put("privacyStatus", if (!publishAtIso.isNullOrBlank()) "private" else privacyStatus)
                        if (!publishAtIso.isNullOrBlank()) {
                            put("publishAt", publishAtIso)
                        }
                        put("selfDeclaredMadeForKids", false)
                    }
                )
            }

            val initRequest = Request.Builder()
                .url("https://www.googleapis.com/upload/youtube/v3/videos?uploadType=resumable&part=snippet,status")
                .addHeader("Authorization", "Bearer $accessToken")
                .addHeader("X-Upload-Content-Type", mimeType)
                .post(metadata.toString().toRequestBody("application/json; charset=UTF-8".toMediaType()))
                .build()

            val uploadUrl = client.newCall(initRequest).execute().use { initResp ->
                val respBody = initResp.body?.string().orEmpty()
                if (!initResp.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException(parseYouTubeApiError(initResp.code, respBody))
                    )
                }
                initResp.header("Location")
                    ?: return@withContext Result.failure(
                        IllegalStateException("لم يرجع يوتيوب رابط رفع صالح.")
                    )
            }

            val uploadBody = object : okhttp3.RequestBody() {
                override fun contentType() = mimeType.toMediaType()
                override fun writeTo(sink: BufferedSink) {
                    context.contentResolver.openInputStream(videoUri)?.use { input ->
                        sink.writeAll(input.source())
                    } ?: throw IllegalStateException("تعذر قراءة ملف الفيديو المحدد.")
                }
            }

            val putRequest = Request.Builder()
                .url(uploadUrl)
                .addHeader("Authorization", "Bearer $accessToken")
                .put(uploadBody)
                .build()

            client.newCall(putRequest).execute().use { putResp ->
                val respBody = putResp.body?.string().orEmpty()
                if (!putResp.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException(parseYouTubeApiError(putResp.code, respBody))
                    )
                }
                val videoId = JSONObject(respBody).optString("id")
                if (videoId.isBlank()) {
                    return@withContext Result.failure(
                        IllegalStateException("اكتمل الرفع لكن لم يتم استلام معرّف الفيديو.")
                    )
                }
                Result.success(videoId)
            }
        } catch (e: Exception) {
            Log.e(TAG, "uploadVideoToYouTube failed", e)
            Result.failure(e)
        }
    }

    private fun parseYouTubeApiError(code: Int, body: String): String {
        val rawMsg = try {
            JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
        } catch (_: Exception) {
            ""
        }
        return when {
            code == 403 && rawMsg.contains("has not been used", ignoreCase = true) ->
                "يلزم تفعيل YouTube Data API v3 في مشروع Google Cloud لتمكين الجلب والرفع المباشر."
            code == 403 && rawMsg.contains("quota", ignoreCase = true) ->
                "تم استهلاك الحصة اليومية لـ YouTube API، يرجى المحاولة غداً."
            code == 401 ->
                "انتهت صلاحية جلسة يوتيوب، أعد الضغط على ربط القناة لتجديد الإذن تلقائياً."
            rawMsg.isNotBlank() ->
                "خطأ YouTube API ($code): $rawMsg"
            else ->
                "تعذر الاتصال بيوتيوب حالياً (رمز $code)."
        }
    }

    companion object {
        private const val TAG = "YouTubeConnector"
    }
}
