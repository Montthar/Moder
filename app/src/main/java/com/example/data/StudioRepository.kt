package com.example.data

import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class StudioRepository(private val db: FirebaseFirestore) {

    private val auth = Firebase.auth

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("يجب تسجيل الدخول بحساب Google أولاً.")

    fun observeProfile(expectedUid: String): Flow<ChannelProfile?> = flow {
        val uid = expectedUid.takeIf { it.isNotBlank() } ?: requireUserId()
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) null
                    else snapshot.toObject(
                        ChannelProfile::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val fsError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsError ?: error, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeProjects(expectedUid: String): Flow<List<VideoProject>> = flow {
        val uid = expectedUid.takeIf { it.isNotBlank() } ?: requireUserId()
        val path = "users/$uid/videoProjects"
        emitAll(
            db.collection("users").document(uid).collection("videoProjects")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(50)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        VideoProject::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val fsError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsError ?: error, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeLogs(expectedUid: String): Flow<List<ActivityLog>> = flow {
        val uid = expectedUid.takeIf { it.isNotBlank() } ?: requireUserId()
        val path = "users/$uid/activityLogs"
        emitAll(
            db.collection("users").document(uid).collection("activityLogs")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(20)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ActivityLog::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val fsError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsError ?: error, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun ensureDefaultProfile(displayName: String?): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("غير مسجل"))
        val docRef = db.collection("users").document(uid)
        return try {
            val snap = docRef.get().await()
            if (!snap.exists()) {
                val safeName = (displayName?.takeIf { it.isNotBlank() } ?: "قناتي الذكية").take(100)
                val payload = mapOf(
                    "userId" to uid,
                    "channelName" to safeName,
                    "niche" to "التقنية والذكاء الاصطناعي",
                    "defaultStyle" to VideoFormat.SHORTS.name,
                    "targetAudience" to "الجمهور العربي المهتم بالمحتوى السريع والمفيد",
                    "publishingTone" to "حماسي، بسيط وواضح",
                    "autopilotEnabled" to true,
                    "videosPerWeek" to 4L,
                    "preferredPublishHour" to 19L,
                    "preferredDays" to listOf("السبت", "الاثنين", "الأربعاء", "الجمعة"),
                    "youtubeLinked" to false,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun saveProfileSettings(
        channelName: String,
        niche: String,
        defaultStyle: VideoFormat,
        targetAudience: String,
        publishingTone: String,
        autopilotEnabled: Boolean,
        videosPerWeek: Int,
        preferredPublishHour: Int,
        preferredDays: List<String>
    ): Result<Unit> {
        var docPath = "users/unknown"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
            docPath = docRef.path
            val safeName = channelName.trim().ifBlank { "قناتي الذكية" }.take(100)
            val updates = mapOf(
                "channelName" to safeName,
                "niche" to niche.trim().take(120),
                "defaultStyle" to defaultStyle.name,
                "targetAudience" to targetAudience.trim().take(200),
                "publishingTone" to publishingTone.trim().take(80),
                "autopilotEnabled" to autopilotEnabled,
                "videosPerWeek" to videosPerWeek.coerceIn(1, 14).toLong(),
                "preferredPublishHour" to preferredPublishHour.coerceIn(0, 23).toLong(),
                "preferredDays" to preferredDays.take(7),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.update(updates).await()
            addActivityLog("تحديث إعدادات القناة", safeName, LogCategory.CHANNEL)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun setAutopilotEnabled(enabled: Boolean): Result<Unit> {
        var docPath = "users/unknown"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "autopilotEnabled" to enabled,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            addActivityLog(
                if (enabled) "تفعيل الوضع التلقائي" else "إيقاف الوضع التلقائي",
                "تحديث حالة جدولة المحتوى",
                LogCategory.CHANNEL
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveLinkedYouTubeChannel(info: YouTubeChannelInfo): Result<Unit> {
        var docPath = "users/unknown"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
            docPath = docRef.path
            val rawUpdates = mapOf<String, Any?>(
                "channelName" to info.title.trim().ifBlank { "قناتي على يوتيوب" }.take(100),
                "youtubeLinked" to true,
                "youtubeChannelId" to info.channelId.take(100),
                "youtubeHandle" to info.handle?.take(100),
                "subscriberCount" to info.subscriberCount.coerceAtLeast(0L),
                "videoCount" to info.videoCount.coerceAtLeast(0L),
                "viewCount" to info.viewCount.coerceAtLeast(0L),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            docRef.update(rawUpdates).await()
            addActivityLog("ربط قناة يوتيوب", info.title.take(120), LogCategory.CHANNEL)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun createProject(
        pkg: GeneratedVideoPackage,
        status: VideoStatus = VideoStatus.DRAFT,
        scheduledAtMillis: Long? = null
    ): Result<String> {
        var docPath = "users/unknown/videoProjects"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("videoProjects").document()
            docPath = docRef.path
            val payload = mapOf<String, Any?>(
                "userId" to uid,
                "topic" to pkg.topic.trim().ifBlank { pkg.title }.take(300),
                "title" to pkg.title.trim().ifBlank { "فيديو جديد" }.take(160),
                "altTitles" to pkg.altTitles.map { it.take(160) }.take(5),
                "hook" to pkg.hook.take(600),
                "script" to pkg.script.take(15000),
                "description" to pkg.description.take(5000),
                "tags" to pkg.tags.map { it.take(60) }.take(25),
                "scenes" to pkg.scenes.map { it.take(300) }.take(20),
                "thumbnailText" to pkg.thumbnailText.take(120),
                "thumbnailPrompt" to pkg.thumbnailPrompt.take(800),
                "videoFormat" to pkg.videoFormat.name,
                "durationLabel" to pkg.durationLabel.take(40),
                "status" to status.name,
                "scheduledAtMillis" to scheduledAtMillis?.coerceAtLeast(0L),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            docRef.set(payload).await()
            addActivityLog(
                if (status == VideoStatus.SCHEDULED) "جدولة فيديو جديد" else "حفظ حزمة فيديو جديدة",
                pkg.title.take(120),
                if (status == VideoStatus.SCHEDULED) LogCategory.SCHEDULE else LogCategory.AI_CREATE
            )
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateProjectStatus(
        projectId: String,
        title: String,
        status: VideoStatus,
        scheduledAtMillis: Long? = null,
        youtubeVideoId: String? = null
    ): Result<Unit> {
        var docPath = "users/unknown/videoProjects/$projectId"
        return try {
            val uid = requireUserId()
            require(projectId.isNotBlank()) { "معرّف الفيديو غير صالح." }
            val docRef = db.collection("users").document(uid)
                .collection("videoProjects").document(projectId)
            docPath = docRef.path
            val updates = mapOf<String, Any?>(
                "status" to status.name,
                "scheduledAtMillis" to scheduledAtMillis?.coerceAtLeast(0L),
                "youtubeVideoId" to youtubeVideoId?.take(100),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            docRef.update(updates).await()
            val logCat = when (status) {
                VideoStatus.PUBLISHED -> LogCategory.PUBLISH
                VideoStatus.SCHEDULED -> LogCategory.SCHEDULE
                else -> LogCategory.CHANNEL
            }
            addActivityLog("تحديث حالة: ${status.labelAr}", title.take(120), logCat)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteProject(projectId: String): Result<Unit> {
        var docPath = "users/unknown/videoProjects/$projectId"
        return try {
            val uid = requireUserId()
            require(projectId.isNotBlank()) { "معرّف الفيديو غير صالح." }
            val docRef = db.collection("users").document(uid)
                .collection("videoProjects").document(projectId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    private suspend fun addActivityLog(action: String, detail: String, category: LogCategory) {
        try {
            val uid = auth.currentUser?.uid ?: return
            val docRef = db.collection("users").document(uid).collection("activityLogs").document()
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "action" to action.take(120),
                    "detail" to detail.take(500),
                    "category" to category.name,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "activityLogs")
        }
    }
}
