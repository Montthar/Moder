package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class VideoFormat(val labelAr: String, val durationHintAr: String) {
    SHORTS("شورتس سريع", "45 - 60 ثانية"),
    LONG_FORM("فيديو طويل", "8 - 12 دقيقة"),
    TUTORIAL("شرح تعليمي", "6 - 10 دقائق"),
    STORY("قصة وسرد", "5 - 8 دقائق"),
    REVIEW("مراجعة ومقارنة", "7 - 10 دقائق");

    companion object {
        fun safeValueOf(raw: String?): VideoFormat =
            entries.firstOrNull { it.name == raw } ?: SHORTS
    }
}

enum class VideoStatus(val labelAr: String) {
    DRAFT("مسودة"),
    READY("جاهز للنشر"),
    SCHEDULED("مجدول"),
    PUBLISHED("منشور");

    companion object {
        fun safeValueOf(raw: String?): VideoStatus =
            entries.firstOrNull { it.name == raw } ?: DRAFT
    }
}

enum class LogCategory(val labelAr: String) {
    AI_CREATE("إنتاج ذكي"),
    SCHEDULE("جدولة"),
    PUBLISH("نشر"),
    CHANNEL("قناة");

    companion object {
        fun safeValueOf(raw: String?): LogCategory =
            entries.firstOrNull { it.name == raw } ?: CHANNEL
    }
}

@Keep
@IgnoreExtraProperties
data class ChannelProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val channelName: String = "قناتي الذكية",
    val niche: String = "التقنية والذكاء الاصطناعي",
    val defaultStyle: String = VideoFormat.SHORTS.name,
    val targetAudience: String = "الجمهور العربي المهتم بالمحتوى السريع والمفيد",
    val publishingTone: String = "حماسي، بسيط وواضح",
    val autopilotEnabled: Boolean = true,
    val videosPerWeek: Long = 4L,
    val preferredPublishHour: Long = 19L,
    val preferredDays: List<String> = listOf("السبت", "الاثنين", "الأربعاء", "الجمعة"),
    val youtubeLinked: Boolean = false,
    val youtubeChannelId: String? = null,
    val youtubeHandle: String? = null,
    val subscriberCount: Long? = null,
    val videoCount: Long? = null,
    val viewCount: Long? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class VideoProject(
    @DocumentId val id: String = "",
    val userId: String = "",
    val topic: String = "",
    val title: String = "",
    val altTitles: List<String> = emptyList(),
    val hook: String = "",
    val script: String = "",
    val description: String = "",
    val tags: List<String> = emptyList(),
    val scenes: List<String> = emptyList(),
    val thumbnailText: String = "",
    val thumbnailPrompt: String = "",
    val videoFormat: String = VideoFormat.SHORTS.name,
    val durationLabel: String = "60 ثانية",
    val status: String = VideoStatus.DRAFT.name,
    val scheduledAtMillis: Long? = null,
    val youtubeVideoId: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedFormat: VideoFormat get() = VideoFormat.safeValueOf(videoFormat)
    val parsedStatus: VideoStatus get() = VideoStatus.safeValueOf(status)
}

@Keep
@IgnoreExtraProperties
data class ActivityLog(
    @DocumentId val id: String = "",
    val userId: String = "",
    val action: String = "",
    val detail: String = "",
    val category: String = LogCategory.CHANNEL.name,
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    val parsedCategory: LogCategory get() = LogCategory.safeValueOf(category)
}

sealed interface StudioStreamState<out T> {
    data object Loading : StudioStreamState<Nothing>
    data class Success<T>(val data: T) : StudioStreamState<T>
    data class Error(val message: String) : StudioStreamState<Nothing>
}

sealed interface AiTaskState<out T> {
    data object Idle : AiTaskState<Nothing>
    data class Loading(val statusText: String = "جارٍ التوليد بالذكاء الاصطناعي...") : AiTaskState<Nothing>
    data class Success<T>(val data: T) : AiTaskState<T>
    data class Error(val message: String) : AiTaskState<Nothing>
}

data class GeneratedVideoPackage(
    val topic: String,
    val title: String,
    val altTitles: List<String>,
    val hook: String,
    val script: String,
    val description: String,
    val tags: List<String>,
    val scenes: List<String>,
    val thumbnailText: String,
    val thumbnailPrompt: String,
    val videoFormat: VideoFormat,
    val durationLabel: String
)

data class PlannedIdea(
    val topic: String,
    val title: String,
    val hook: String,
    val description: String,
    val tags: List<String>,
    val scenes: List<String>,
    val thumbnailText: String,
    val thumbnailPrompt: String,
    val durationLabel: String
)

data class YouTubeChannelInfo(
    val channelId: String,
    val title: String,
    val handle: String?,
    val avatarUrl: String?,
    val subscriberCount: Long,
    val videoCount: Long,
    val viewCount: Long
)

data class YouTubeVideoSummary(
    val videoId: String,
    val title: String,
    val publishedAt: String,
    val thumbnailUrl: String?
)
