package com.example.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.MainActivity
import com.example.R
import com.example.data.AiStudioService
import com.example.data.ChannelProfile
import com.example.data.GeneratedVideoPackage
import com.example.data.PendingVideoStore
import com.example.data.StudioRepository
import com.example.data.VideoFormat
import com.example.data.VideoProject
import com.example.data.VideoStatus
import com.example.data.YouTubeConnector
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import java.util.Calendar
import java.util.concurrent.TimeUnit

private const val TAG = "AutopilotWorker"
private const val UNIQUE_PERIODIC_WORK = "qanati_autopilot_periodic"
private const val UNIQUE_IMMEDIATE_WORK = "qanati_autopilot_now"
private const val CHANNEL_ID = "qanati_autopilot_channel"

object AutopilotScheduler {
    fun schedulePeriodic(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<AutopilotWorker>(12, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC_WORK,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        Log.d(TAG, "Scheduled periodic background autopilot every 12 hours.")
    }

    fun runNow(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<AutopilotWorker>()
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(
                UNIQUE_IMMEDIATE_WORK,
                ExistingWorkPolicy.REPLACE,
                request
            )
        Log.d(TAG, "Enqueued immediate background autopilot check.")
    }

    fun cancelPeriodic(context: Context) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(UNIQUE_PERIODIC_WORK)
        Log.d(TAG, "Cancelled periodic background autopilot.")
    }
}

class AutopilotWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val user = Firebase.auth.currentUser
        if (user == null) {
            PendingVideoStore.recordAutopilotRun(ctx, "لم يُسجّل الدخول بحساب Google.")
            return Result.success()
        }

        val db = FirebaseFirestore.getInstance(ctx.getString(R.string.firestore_database_id))
        val repository = StudioRepository(db)
        val ytConnector = YouTubeConnector()
        val aiService = AiStudioService()

        return try {
            val profileSnap = db.collection("users").document(user.uid).get().await()
            val profile = profileSnap.toObject(
                ChannelProfile::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ) ?: return Result.success()

            if (!profile.autopilotEnabled) {
                PendingVideoStore.recordAutopilotRun(ctx, "الوضع التلقائي متوقف حالياً.")
                return Result.success()
            }

            val projectsSnap = db.collection("users").document(user.uid)
                .collection("videoProjects")
                .get()
                .await()
            val projects = projectsSnap.toObjects(
                VideoProject::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )

            val now = System.currentTimeMillis()
            var publishedCount = 0
            var reminderCount = 0
            var generatedCount = 0
            var lastErrorNote: String? = null

            // 1. Check due scheduled videos and publish attached ones silently if OAuth is authorized.
            val dueProjects = projects.filter {
                it.parsedStatus == VideoStatus.SCHEDULED &&
                    (it.scheduledAtMillis ?: Long.MAX_VALUE) <= now &&
                    it.youtubeVideoId.isNullOrBlank()
            }

            if (dueProjects.isNotEmpty()) {
                val silentToken = ytConnector.tryAuthorizeSilently(ctx)
                for (proj in dueProjects) {
                    val videoUri = PendingVideoStore.getVideoUri(ctx, proj.id)
                    if (videoUri != null && !silentToken.isNullOrBlank()) {
                        val uploadRes = ytConnector.uploadVideoToYouTube(
                            context = ctx,
                            accessToken = silentToken,
                            videoUri = videoUri,
                            project = proj,
                            privacyStatus = "public",
                            publishAtIso = null
                        )
                        uploadRes.onSuccess { videoId ->
                            publishedCount++
                            PendingVideoStore.removeVideoUri(ctx, proj.id)
                            repository.updateProjectStatus(
                                projectId = proj.id,
                                title = proj.title,
                                status = VideoStatus.PUBLISHED,
                                scheduledAtMillis = proj.scheduledAtMillis,
                                youtubeVideoId = videoId
                            )
                        }.onFailure { err ->
                            lastErrorNote = err.localizedMessage
                            reminderCount++
                        }
                    } else {
                        reminderCount++
                    }
                }
            }

            // 2. Keep the upcoming queue populated automatically when running low (< 2 upcoming items).
            val upcomingScheduled = projects.count {
                it.parsedStatus == VideoStatus.SCHEDULED && (it.scheduledAtMillis ?: 0L) > now
            }
            if (upcomingScheduled < 2) {
                try {
                    val fmt = VideoFormat.safeValueOf(profile.defaultStyle)
                    val ideas = aiService.generateWeeklyPlan(
                        niche = profile.niche.ifBlank { "التقنية والذكاء الاصطناعي" },
                        audience = profile.targetAudience.ifBlank { "الجمهور العربي" },
                        format = fmt
                    )
                    val cal = Calendar.getInstance().apply {
                        add(Calendar.DAY_OF_YEAR, 1)
                        set(Calendar.HOUR_OF_DAY, profile.preferredPublishHour.toInt().coerceIn(0, 23))
                        set(Calendar.MINUTE, 0)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }
                    val toCreate = ideas.take(3)
                    toCreate.forEachIndexed { idx, idea ->
                        val pkg = GeneratedVideoPackage(
                            topic = idea.topic,
                            title = idea.title,
                            altTitles = emptyList(),
                            hook = idea.hook,
                            script = "${idea.hook}\n\n[تم تجهيزه تلقائياً في الخلفية بواسطة المدير التلقائي]",
                            description = idea.description,
                            tags = idea.tags,
                            scenes = idea.scenes,
                            thumbnailText = idea.thumbnailText,
                            thumbnailPrompt = idea.thumbnailPrompt,
                            videoFormat = fmt,
                            durationLabel = idea.durationLabel
                        )
                        val targetMs = cal.timeInMillis + (idx * 86_400_000L)
                        repository.createProject(pkg, VideoStatus.SCHEDULED, targetMs)
                    }
                    generatedCount = toCreate.size
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Background AI plan refill failed: ${e.message}")
                    if (lastErrorNote == null) lastErrorNote = e.localizedMessage
                }
            }

            val summaryParts = buildList {
                if (publishedCount > 0) add("نُشر $publishedCount فيديو تلقائياً على يوتيوب")
                if (generatedCount > 0) add("جُدولت $generatedCount أفكار جديدة بالذكاء الاصطناعي")
                if (reminderCount > 0) add("$reminderCount فيديو مستحق ينتظر ملف الفيديو أو موافقة يوتيوب")
                if (isEmpty()) {
                    add(
                        if (!lastErrorNote.isNullOrBlank()) "تعذر جزء من الفحص: $lastErrorNote"
                        else "الجدول ممتلئ وكل الفيديوهات جاهزة"
                    )
                }
            }
            val summary = summaryParts.joinToString(" • ")
            PendingVideoStore.recordAutopilotRun(ctx, summary)

            if (publishedCount > 0 || generatedCount > 0 || reminderCount > 0) {
                sendNotification(
                    ctx = ctx,
                    title = "المدير التلقائي • ${profile.channelName}",
                    body = summary
                )
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AutopilotWorker failed", e)
            PendingVideoStore.recordAutopilotRun(ctx, e.localizedMessage ?: "خطأ أثناء الفحص التلقائي.")
            Result.retry()
        }
    }

    private fun sendNotification(ctx: Context, title: String, body: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                ctx,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val manager = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "إشعارات المدير التلقائي",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "تنبيهات عند جدولة أو نشر الفيديوهات تلقائياً في الخلفية"
            }
            manager.createNotificationChannel(channel)
        }

        val launchIntent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            ctx,
            1001,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(ctx).notify(2026, notification)
    }
}
