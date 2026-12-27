package com.example.viewmodel

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.ActivityLog
import com.example.data.AiStudioService
import com.example.data.AiTaskState
import com.example.data.ChannelProfile
import com.example.data.GeneratedVideoPackage
import com.example.data.StudioRepository
import com.example.data.StudioStreamState
import com.example.data.VideoFormat
import com.example.data.VideoProject
import com.example.data.VideoStatus
import com.example.data.YouTubeAuthOutcome
import com.example.data.YouTubeConnector
import com.example.data.YouTubeVideoSummary
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class StudioViewModel(
    private val userId: String,
    private val repository: StudioRepository,
    private val aiService: AiStudioService,
    val youTubeConnector: YouTubeConnector
) : ViewModel() {

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    val profileState: StateFlow<StudioStreamState<ChannelProfile>> =
        repository.observeProfile(userId)
            .map<ChannelProfile?, StudioStreamState<ChannelProfile>> { profile ->
                StudioStreamState.Success(profile ?: ChannelProfile(userId = userId))
            }
            .catch { error ->
                val fsError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsError == null && error is CancellationException) throw error
                emit(StudioStreamState.Error((fsError ?: error).localizedMessage ?: "تعذر تحميل بيانات القناة"))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), StudioStreamState.Loading)

    val projectsState: StateFlow<StudioStreamState<List<VideoProject>>> =
        repository.observeProjects(userId)
            .map<List<VideoProject>, StudioStreamState<List<VideoProject>>> { StudioStreamState.Success(it) }
            .catch { error ->
                val fsError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsError == null && error is CancellationException) throw error
                emit(StudioStreamState.Error((fsError ?: error).localizedMessage ?: "تعذر تحميل قائمة الفيديوهات"))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), StudioStreamState.Loading)

    val logsState: StateFlow<StudioStreamState<List<ActivityLog>>> =
        repository.observeLogs(userId)
            .map<List<ActivityLog>, StudioStreamState<List<ActivityLog>>> { StudioStreamState.Success(it) }
            .catch { error ->
                val fsError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsError == null && error is CancellationException) throw error
                emit(StudioStreamState.Error((fsError ?: error).localizedMessage ?: "تعذر تحميل السجل"))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), StudioStreamState.Loading)

    private val _generatedVideoState = MutableStateFlow<AiTaskState<GeneratedVideoPackage>>(AiTaskState.Idle)
    val generatedVideoState: StateFlow<AiTaskState<GeneratedVideoPackage>> = _generatedVideoState.asStateFlow()

    private val _thumbnailState = MutableStateFlow<AiTaskState<Bitmap>>(AiTaskState.Idle)
    val thumbnailState: StateFlow<AiTaskState<Bitmap>> = _thumbnailState.asStateFlow()

    private val _weeklyPlanBusy = MutableStateFlow(false)
    val weeklyPlanBusy: StateFlow<Boolean> = _weeklyPlanBusy.asStateFlow()

    private val _commentReplyState = MutableStateFlow<AiTaskState<String>>(AiTaskState.Idle)
    val commentReplyState: StateFlow<AiTaskState<String>> = _commentReplyState.asStateFlow()

    // In-memory short-lived YouTube OAuth token (never persisted to disk or entered manually!)
    private var youTubeAccessToken: String? = null

    private val _youtubeLinkedNow = MutableStateFlow(false)
    val youtubeSessionActive: StateFlow<Boolean> = _youtubeLinkedNow.asStateFlow()

    private val _youtubeBusy = MutableStateFlow(false)
    val youtubeBusy: StateFlow<Boolean> = _youtubeBusy.asStateFlow()

    private val _youtubeError = MutableStateFlow<String?>(null)
    val youtubeError: StateFlow<String?> = _youtubeError.asStateFlow()

    private val _recentYouTubeVideos = MutableStateFlow<List<YouTubeVideoSummary>>(emptyList())
    val recentYouTubeVideos: StateFlow<List<YouTubeVideoSummary>> = _recentYouTubeVideos.asStateFlow()

    private val _youtubeUploadBusy = MutableStateFlow(false)
    val youtubeUploadBusy: StateFlow<Boolean> = _youtubeUploadBusy.asStateFlow()

    init {
        viewModelScope.launch {
            val name = Firebase.auth.currentUser?.displayName
            repository.ensureDefaultProfile(name)
        }
    }

    fun generateVideo(
        topic: String,
        format: VideoFormat,
        tone: String,
        audience: String,
        niche: String
    ) {
        if (topic.isBlank()) {
            _generatedVideoState.value = AiTaskState.Error("اكتب موضوع الفيديو أو اضغط ابتكار الفكرة تلقائياً.")
            return
        }
        viewModelScope.launch {
            _generatedVideoState.value = AiTaskState.Loading("جارٍ كتابة العنوان والسيناريو والمشاهد...")
            _thumbnailState.value = AiTaskState.Idle
            try {
                val pkg = aiService.generateVideoPackage(
                    topic = topic.trim(),
                    format = format,
                    tone = tone.ifBlank { "حماسي، بسيط وواضح" },
                    audience = audience.ifBlank { "الجمهور العربي" },
                    niche = niche.ifBlank { "عام" }
                )
                _generatedVideoState.value = AiTaskState.Success(pkg)
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Video generation timed out", e)
                _generatedVideoState.value = AiTaskState.Error("استغرق التوليد وقتاً أطول من المعتاد، حاول مرة أخرى.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Video generation failed", e)
                _generatedVideoState.value = AiTaskState.Error(
                    e.localizedMessage ?: "تعذر توليد محتوى الفيديو."
                )
            }
        }
    }

    fun autoGenerateFromNiche(
        niche: String,
        format: VideoFormat,
        tone: String,
        audience: String
    ) {
        val chosenNiche = niche.trim().ifBlank { "التقنية والذكاء الاصطناعي" }
        viewModelScope.launch {
            _generatedVideoState.value = AiTaskState.Loading("جارٍ ابتكار فكرة ترند وكتابة الفيديو كاملاً...")
            _thumbnailState.value = AiTaskState.Idle
            try {
                val pkg = aiService.generateVideoFromNiche(
                    niche = chosenNiche,
                    format = format,
                    tone = tone.ifBlank { "حماسي، بسيط وواضح" },
                    audience = audience.ifBlank { "الجمهور العربي" }
                )
                _generatedVideoState.value = AiTaskState.Success(pkg)
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Auto idea generation timed out", e)
                _generatedVideoState.value = AiTaskState.Error("استغرق الابتكار وقتاً أطول من المعتاد، حاول مجدداً.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Auto idea generation failed", e)
                _generatedVideoState.value = AiTaskState.Error(
                    e.localizedMessage ?: "تعذر ابتكار فكرة جديدة."
                )
            }
        }
    }

    fun resetGeneratedVideo() {
        _generatedVideoState.value = AiTaskState.Idle
        _thumbnailState.value = AiTaskState.Idle
    }

    fun generateThumbnail(prompt: String) {
        if (prompt.isBlank()) {
            _thumbnailState.value = AiTaskState.Error("لا يوجد وصف للصورة المصغرة.")
            return
        }
        viewModelScope.launch {
            _thumbnailState.value = AiTaskState.Loading("جارٍ تصميم صورة مصغرة 16:9...")
            try {
                val bitmap = aiService.generateThumbnailBitmap(prompt)
                _thumbnailState.value = AiTaskState.Success(bitmap)
            } catch (e: TimeoutCancellationException) {
                _thumbnailState.value = AiTaskState.Error("انتهت مهلة توليد الصورة، حاول مجدداً.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Thumbnail generation failed", e)
                _thumbnailState.value = AiTaskState.Error(
                    e.localizedMessage ?: "تعذر توليد الصورة المصغرة."
                )
            }
        }
    }

    fun saveGeneratedProject(
        pkg: GeneratedVideoPackage,
        status: VideoStatus,
        scheduledAtMillis: Long? = null,
        onSaved: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            val result = repository.createProject(pkg, status, scheduledAtMillis)
            result.onSuccess { id ->
                _snackbarEvents.tryEmit(
                    if (status == VideoStatus.SCHEDULED) "تم حفظ وجدولة الفيديو بنجاح!"
                    else "تم حفظ الفيديو في الجدول!"
                )
                onSaved(id)
            }.onFailure { err ->
                _snackbarEvents.tryEmit(err.localizedMessage ?: "فشل حفظ الفيديو.")
            }
        }
    }

    fun generateWeeklyPlanAndSave() {
        if (_weeklyPlanBusy.value) return
        val profile = (profileState.value as? StudioStreamState.Success)?.data ?: ChannelProfile(userId = userId)
        val format = VideoFormat.safeValueOf(profile.defaultStyle)
        viewModelScope.launch {
            _weeklyPlanBusy.value = true
            try {
                val ideas = aiService.generateWeeklyPlan(
                    niche = profile.niche.ifBlank { "التقنية والذكاء الاصطناعي" },
                    audience = profile.targetAudience.ifBlank { "الجمهور العربي" },
                    format = format
                )
                val baseTime = System.currentTimeMillis() + 86_400_000L
                ideas.forEachIndexed { idx, idea ->
                    val pkg = GeneratedVideoPackage(
                        topic = idea.topic,
                        title = idea.title,
                        altTitles = emptyList(),
                        hook = idea.hook,
                        script = "${idea.hook}\n\n[خطة تلقائية — افتح الفيديو واضغط إعادة التوليد لكتابة السيناريو التفصيلي]",
                        description = idea.description,
                        tags = idea.tags,
                        scenes = idea.scenes,
                        thumbnailText = idea.thumbnailText,
                        thumbnailPrompt = idea.thumbnailPrompt,
                        videoFormat = format,
                        durationLabel = idea.durationLabel
                    )
                    repository.createProject(
                        pkg = pkg,
                        status = VideoStatus.SCHEDULED,
                        scheduledAtMillis = baseTime + (idx * 86_400_000L)
                    )
                }
                _snackbarEvents.tryEmit("تم إنشاء وجدولة ${ideas.size} أفكار للأسبوع القادم!")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Weekly plan failed", e)
                _snackbarEvents.tryEmit(e.localizedMessage ?: "تعذر إنشاء الخطة الأسبوعية.")
            } finally {
                _weeklyPlanBusy.value = false
            }
        }
    }

    fun updateProjectStatus(
        project: VideoProject,
        newStatus: VideoStatus,
        scheduledAtMillis: Long? = project.scheduledAtMillis
    ) {
        viewModelScope.launch {
            repository.updateProjectStatus(project.id, project.title, newStatus, scheduledAtMillis)
                .onSuccess {
                    _snackbarEvents.tryEmit("تم تحديث الحالة إلى: ${newStatus.labelAr}")
                }
                .onFailure {
                    _snackbarEvents.tryEmit(it.localizedMessage ?: "تعذر تحديث الحالة.")
                }
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            repository.deleteProject(projectId)
                .onSuccess { _snackbarEvents.tryEmit("تم حذف الفيديو.") }
                .onFailure { _snackbarEvents.tryEmit(it.localizedMessage ?: "تعذر حذف الفيديو.") }
        }
    }

    fun toggleAutopilot(enabled: Boolean, context: Context? = null) {
        viewModelScope.launch {
            repository.setAutopilotEnabled(enabled)
                .onSuccess {
                    if (context != null) {
                        if (enabled) com.example.work.AutopilotScheduler.schedulePeriodic(context)
                        else com.example.work.AutopilotScheduler.cancelPeriodic(context)
                    }
                    _snackbarEvents.tryEmit(
                        if (enabled) "تم تفعيل المدير التلقائي بالخلفية (يعمل حتى لو التطبيق مغلق)."
                        else "تم إيقاف الوضع التلقائي مؤقتاً."
                    )
                }
                .onFailure { _snackbarEvents.tryEmit(it.localizedMessage ?: "تعذر تحديث الوضع التلقائي.") }
        }
    }

    fun attachVideoForBackgroundPublish(context: Context, project: VideoProject, uri: Uri) {
        try {
            val takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(uri, takeFlags)
        } catch (e: SecurityException) {
            Log.w(TAG, "Persistable URI permission not granted: ${e.message}")
        }
        com.example.data.PendingVideoStore.saveVideoUri(context, project.id, uri)
        _snackbarEvents.tryEmit("تم إرفاق الفيديو للنشر التلقائي في موعده حتى لو التطبيق مغلق.")
    }

    fun runAutopilotNow(context: Context) {
        com.example.work.AutopilotScheduler.schedulePeriodic(context)
        com.example.work.AutopilotScheduler.runNow(context)
        _snackbarEvents.tryEmit("بدأ فحص النشر والجدولة التلقائي في الخلفية الآن.")
    }

    fun saveChannelSettings(
        channelName: String,
        niche: String,
        defaultStyle: VideoFormat,
        targetAudience: String,
        publishingTone: String,
        autopilotEnabled: Boolean,
        videosPerWeek: Int,
        preferredPublishHour: Int,
        preferredDays: List<String>,
        context: Context? = null
    ) {
        viewModelScope.launch {
            repository.saveProfileSettings(
                channelName,
                niche,
                defaultStyle,
                targetAudience,
                publishingTone,
                autopilotEnabled,
                videosPerWeek,
                preferredPublishHour,
                preferredDays
            ).onSuccess {
                if (context != null) {
                    if (autopilotEnabled) com.example.work.AutopilotScheduler.schedulePeriodic(context)
                    else com.example.work.AutopilotScheduler.cancelPeriodic(context)
                }
                _snackbarEvents.tryEmit("تم حفظ إعدادات القناة والأتمتة!")
            }.onFailure {
                _snackbarEvents.tryEmit(it.localizedMessage ?: "تعذر حفظ الإعدادات.")
            }
        }
    }

    fun generateCommentReply(comment: String) {
        if (comment.isBlank()) {
            _commentReplyState.value = AiTaskState.Error("الصق تعليق المتابع أولاً.")
            return
        }
        val profile = (profileState.value as? StudioStreamState.Success)?.data ?: ChannelProfile(userId = userId)
        viewModelScope.launch {
            _commentReplyState.value = AiTaskState.Loading("جارٍ صياغة ردود مناسبة...")
            try {
                val reply = aiService.generateCommentReply(
                    commentText = comment.trim(),
                    channelName = profile.channelName,
                    tone = profile.publishingTone.ifBlank { "ودود واحترافي" },
                    onStreamChunk = { partial ->
                        _commentReplyState.value = AiTaskState.Success(partial)
                    }
                )
                if (reply.isBlank()) {
                    _commentReplyState.value = AiTaskState.Error("لم يتم توليد رد.")
                } else {
                    _commentReplyState.value = AiTaskState.Success(reply)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Comment reply failed", e)
                _commentReplyState.value = AiTaskState.Error(e.localizedMessage ?: "تعذر توليد الرد.")
            }
        }
    }

    fun startYouTubeLink(
        activity: Activity,
        onNeedResolution: (IntentSender) -> Unit
    ) {
        if (_youtubeBusy.value) return
        viewModelScope.launch {
            _youtubeBusy.value = true
            _youtubeError.value = null
            when (val outcome = youTubeConnector.requestAuthorization(activity)) {
                is YouTubeAuthOutcome.Authorized -> {
                    completeYouTubeLinkWithToken(outcome.accessToken)
                }
                is YouTubeAuthOutcome.NeedsResolution -> {
                    _youtubeBusy.value = false
                    onNeedResolution(outcome.intentSender)
                }
                is YouTubeAuthOutcome.Failed -> {
                    _youtubeBusy.value = false
                    _youtubeError.value = outcome.message
                }
            }
        }
    }

    fun onYouTubeResolutionResult(activity: Activity, data: Intent?) {
        viewModelScope.launch {
            _youtubeBusy.value = true
            _youtubeError.value = null
            when (val outcome = youTubeConnector.handleAuthorizationResultIntent(activity, data)) {
                is YouTubeAuthOutcome.Authorized -> {
                    completeYouTubeLinkWithToken(outcome.accessToken)
                }
                is YouTubeAuthOutcome.NeedsResolution -> {
                    _youtubeBusy.value = false
                    _youtubeError.value = "يرجى إكمال الموافقة على صلاحيات يوتيوب من حساب Google."
                }
                is YouTubeAuthOutcome.Failed -> {
                    _youtubeBusy.value = false
                    _youtubeError.value = outcome.message
                }
            }
        }
    }

    private suspend fun completeYouTubeLinkWithToken(token: String) {
        youTubeAccessToken = token
        _youtubeLinkedNow.value = true
        val channelRes = youTubeConnector.fetchMyChannel(token)
        channelRes.onSuccess { info ->
            repository.saveLinkedYouTubeChannel(info)
            _snackbarEvents.tryEmit("تم ربط قناة ${info.title} بنجاح!")
            youTubeConnector.fetchRecentVideos(token).onSuccess { list ->
                _recentYouTubeVideos.value = list
            }
        }.onFailure { err ->
            _youtubeError.value = err.localizedMessage ?: "تعذر قراءة بيانات قناة يوتيوب."
        }
        _youtubeBusy.value = false
    }

    fun refreshYouTubeChannel(activity: Activity, onNeedResolution: (IntentSender) -> Unit) {
        val token = youTubeAccessToken
        if (token.isNullOrBlank()) {
            startYouTubeLink(activity, onNeedResolution)
            return
        }
        viewModelScope.launch {
            _youtubeBusy.value = true
            _youtubeError.value = null
            completeYouTubeLinkWithToken(token)
        }
    }

    fun uploadVideoToYouTube(
        context: Context,
        activity: Activity,
        videoUri: Uri,
        project: VideoProject,
        onNeedResolution: (IntentSender) -> Unit
    ) {
        val token = youTubeAccessToken
        if (token.isNullOrBlank()) {
            _snackbarEvents.tryEmit("اربط قناتك بحساب Google أولاً لرفع الفيديو مباشرة.")
            startYouTubeLink(activity, onNeedResolution)
            return
        }
        viewModelScope.launch {
            _youtubeUploadBusy.value = true
            val publishAtIso = project.scheduledAtMillis?.takeIf { it > System.currentTimeMillis() + 60_000L }?.let {
                val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
                sdf.timeZone = TimeZone.getTimeZone("UTC")
                sdf.format(Date(it))
            }
            val result = youTubeConnector.uploadVideoToYouTube(
                context = context,
                accessToken = token,
                videoUri = videoUri,
                project = project,
                privacyStatus = if (publishAtIso != null) "private" else "public",
                publishAtIso = publishAtIso
            )
            result.onSuccess { videoId ->
                val newStatus = if (publishAtIso != null) VideoStatus.SCHEDULED else VideoStatus.PUBLISHED
                repository.updateProjectStatus(project.id, project.title, newStatus, project.scheduledAtMillis, videoId)
                _snackbarEvents.tryEmit(
                    if (publishAtIso != null) "تم رفع الفيديو وجدولة نشره تلقائياً على يوتيوب!"
                    else "تم نشر الفيديو على قناتك بنجاح!"
                )
            }.onFailure { err ->
                _snackbarEvents.tryEmit(err.localizedMessage ?: "فشل رفع الفيديو إلى يوتيوب.")
            }
            _youtubeUploadBusy.value = false
        }
    }

    companion object {
        private const val TAG = "StudioViewModel"

        fun provideFactory(
            userId: String,
            repository: StudioRepository,
            aiService: AiStudioService,
            youTubeConnector: YouTubeConnector
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                StudioViewModel(userId, repository, aiService, youTubeConnector)
            }
        }
    }
}
