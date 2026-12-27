package com.example.data

import android.graphics.Bitmap
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.ai.type.ImageConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.ImageSize
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "AiStudioService"
private const val PRIMARY_MODEL_NAME = "gemini-4-hydrogen"
private const val FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
private const val IMAGE_MODEL_NAME = "gemini-nano-banana-2.1"

private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val IMAGE_TIMEOUT_MS = 60_000L

private val TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

class AiStudioService {

    private val videoPackageSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Viral Arabic YouTube video title under 90 characters"),
            "altTitles" to Schema.array(
                items = Schema.string(),
                description = "2 alternative click-worthy Arabic titles"
            ),
            "hook" to Schema.string(description = "Opening 5-second Arabic retention hook"),
            "script" to Schema.string(description = "Full timed Arabic voiceover script ready to record"),
            "description" to Schema.string(description = "SEO-friendly Arabic YouTube description with chapters and call to action"),
            "tags" to Schema.array(
                items = Schema.string(),
                description = "8 to 12 Arabic and English SEO keywords without #"
            ),
            "scenes" to Schema.array(
                items = Schema.string(),
                description = "5 to 8 concise storyboard scene directions in Arabic"
            ),
            "thumbnailText" to Schema.string(description = "Short punchy 2-4 word Arabic text for thumbnail"),
            "thumbnailPrompt" to Schema.string(description = "Vivid English visual prompt for generating a 16:9 YouTube thumbnail with no text"),
            "durationLabel" to Schema.string(description = "Target Arabic duration string like 60 ثانية or 8 دقائق")
        )
    )

    private val weeklyPlanSchema = Schema.obj(
        properties = mapOf(
            "ideas" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "topic" to Schema.string(description = "Short topic idea in Arabic"),
                        "title" to Schema.string(description = "Click-worthy Arabic YouTube title"),
                        "hook" to Schema.string(description = "Strong opening hook in Arabic"),
                        "description" to Schema.string(description = "Brief SEO description in Arabic"),
                        "tags" to Schema.array(items = Schema.string(), description = "5 SEO tags"),
                        "scenes" to Schema.array(items = Schema.string(), description = "3 quick scene cues in Arabic"),
                        "thumbnailText" to Schema.string(description = "Short 2-4 word Arabic thumbnail text"),
                        "thumbnailPrompt" to Schema.string(description = "English visual prompt for 16:9 thumbnail with no text"),
                        "durationLabel" to Schema.string(description = "Target duration label in Arabic")
                    )
                ),
                description = "Exactly 5 diverse video ideas"
            )
        )
    )

    private fun buildSystemPrompt() = content {
        text(
            "أنت مخرج ومدير قناة يوتيوب عربي محترف وخبير في نمو القنوات وخوارزميات يوتيوب والـ SEO. " +
                "اكتب محتوى طبيعياً وجذاباً باللغة العربية الواضحة بدون حشو أو مبالغات رخيصة."
        )
    }

    private fun videoConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = videoPackageSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private fun planConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = weeklyPlanSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private fun textConfig(level: ThinkingLevel) = generationConfig {
        maxOutputTokens = 2048
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private val primaryVideoModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = videoConfig(ThinkingLevel.LOW),
            systemInstruction = buildSystemPrompt()
        )
    }

    private val fallbackVideoModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = videoConfig(ThinkingLevel.MINIMAL),
            systemInstruction = buildSystemPrompt()
        )
    }

    private val primaryPlanModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = planConfig(ThinkingLevel.LOW),
            systemInstruction = buildSystemPrompt()
        )
    }

    private val fallbackPlanModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = planConfig(ThinkingLevel.MINIMAL),
            systemInstruction = buildSystemPrompt()
        )
    }

    private val primaryTextModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = textConfig(ThinkingLevel.LOW),
            systemInstruction = buildSystemPrompt()
        )
    }

    private val fallbackTextModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = textConfig(ThinkingLevel.MINIMAL),
            systemInstruction = buildSystemPrompt()
        )
    }

    private val thumbnailModel by lazy {
        Firebase.ai.generativeModel(
            modelName = IMAGE_MODEL_NAME,
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
                imageConfig = ImageConfig.builder()
                    .setAspectRatio(AspectRatio.LANDSCAPE_16x9)
                    .setImageSize(ImageSize.SIZE_1K)
                    .build()
            }
        )
    }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_REGEX.containsMatchIn(msg)) return false
            return TRANSIENT_HTTP_REGEX.containsMatchIn(msg) ||
                TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out; failing over to $FALLBACK_MODEL_NAME", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) throw e
            Log.w(TAG, "Primary model transient failure; failing over to $FALLBACK_MODEL_NAME", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun generateVideoPackage(
        topic: String,
        format: VideoFormat,
        tone: String,
        audience: String,
        niche: String
    ): GeneratedVideoPackage {
        val prompt = """
            أنشئ حزمة إنتاج كاملة لفيديو يوتيوب جاهز للنشر حول الموضوع التالي:
            الموضوع: $topic
            نوع الفيديو: ${format.labelAr} (${format.durationHintAr})
            مجال القناة: $niche
            الجمهور المستهدف: $audience
            أسلوب الإلقاء: $tone

            اجعل المقدمة (hook) خاطفة للانتباه في أول 5 ثوانٍ، واكتب السيناريو كاملاً ومقسماً بوضوح زمني، مع وصف SEO ومشاهد بصرية مقترحة وكلمات مفتاحية دقيقة، بالإضافة إلى thumbnailPrompt بالإنجليزية بدون أي نصوص مكتوبة داخل الصورة.
        """.trimIndent()

        val rawJson = runWithFallback(primaryVideoModel, fallbackVideoModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        if (rawJson.isBlank()) {
            throw IllegalStateException("أعاد النموذج استجابة فارغة، يرجى المحاولة مرة أخرى.")
        }

        val json = JSONObject(rawJson)
        return GeneratedVideoPackage(
            topic = topic.trim(),
            title = json.optString("title", topic).trim().take(160),
            altTitles = json.optJSONArray("altTitles")?.let { arr ->
                (0 until arr.length()).map { arr.optString(it).trim() }.filter { it.isNotBlank() }.take(5)
            } ?: emptyList(),
            hook = json.optString("hook").trim().take(600),
            script = json.optString("script").trim().take(15000),
            description = json.optString("description").trim().take(5000),
            tags = json.optJSONArray("tags")?.let { arr ->
                (0 until arr.length()).map { arr.optString(it).trim() }.filter { it.isNotBlank() }.take(25)
            } ?: emptyList(),
            scenes = json.optJSONArray("scenes")?.let { arr ->
                (0 until arr.length()).map { arr.optString(it).trim() }.filter { it.isNotBlank() }.take(20)
            } ?: emptyList(),
            thumbnailText = json.optString("thumbnailText").trim().take(120),
            thumbnailPrompt = json.optString("thumbnailPrompt").trim().take(800),
            videoFormat = format,
            durationLabel = json.optString("durationLabel", format.durationHintAr).trim().take(40)
        )
    }

    suspend fun generateVideoFromNiche(
        niche: String,
        format: VideoFormat,
        tone: String,
        audience: String
    ): GeneratedVideoPackage {
        val prompt = """
            اختر أنت بنفسك فكرة فيديو يوتيوب ترند وعالية الجذب والمشاهدات لقناة عربية متخصصة في المحتوى التالي فقط (بدون أن يحدد المستخدم عنواناً):
            مجال المحتوى: $niche
            نوع الفيديو: ${format.labelAr} (${format.durationHintAr})
            الجمهور المستهدف: $audience
            أسلوب الإلقاء: $tone

            اختر فكرة مبتكرة غير مستهلكة، وأنشئ حزمة الإنتاج الكاملة لها: عنوان جذاب وعنوانان بديلان، هوك افتتاحي خاطف، سيناريو كامل مقسم زمنياً، تقسيم مشاهد بصرية، وصف SEO، كلمات مفتاحية، ونص ووصف الصورة المصغرة بالإنجليزية بدون أي نصوص.
        """.trimIndent()

        val rawJson = runWithFallback(primaryVideoModel, fallbackVideoModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        if (rawJson.isBlank()) {
            throw IllegalStateException("أعاد النموذج استجابة فارغة، يرجى المحاولة مرة أخرى.")
        }

        val json = JSONObject(rawJson)
        val generatedTitle = json.optString("title", niche).trim().take(160)
        return GeneratedVideoPackage(
            topic = "فكرة تلقائية في: $niche".take(300),
            title = generatedTitle,
            altTitles = json.optJSONArray("altTitles")?.let { arr ->
                (0 until arr.length()).map { arr.optString(it).trim() }.filter { it.isNotBlank() }.take(5)
            } ?: emptyList(),
            hook = json.optString("hook").trim().take(600),
            script = json.optString("script").trim().take(15000),
            description = json.optString("description").trim().take(5000),
            tags = json.optJSONArray("tags")?.let { arr ->
                (0 until arr.length()).map { arr.optString(it).trim() }.filter { it.isNotBlank() }.take(25)
            } ?: emptyList(),
            scenes = json.optJSONArray("scenes")?.let { arr ->
                (0 until arr.length()).map { arr.optString(it).trim() }.filter { it.isNotBlank() }.take(20)
            } ?: emptyList(),
            thumbnailText = json.optString("thumbnailText").trim().take(120),
            thumbnailPrompt = json.optString("thumbnailPrompt").trim().take(800),
            videoFormat = format,
            durationLabel = json.optString("durationLabel", format.durationHintAr).trim().take(40)
        )
    }

    suspend fun generateWeeklyPlan(
        niche: String,
        audience: String,
        format: VideoFormat
    ): List<PlannedIdea> {
        val prompt = """
            اقترح خطة أسبوعية من 5 أفكار فيديوهات يوتيوب عالية الانتشار لقناة عربية في مجال:
            المجال: $niche
            الجمهور: $audience
            النوع المفضل: ${format.labelAr} (${format.durationHintAr})

            نوّع الزوايا بين (تعليمي، أسرار وأخطاء شائعة، مقارنة، قصة ملهمة، ترند حديث).
            اكتب كل الحقول بالعربية عدا thumbnailPrompt بالإنجليزية بدون نصوص.
        """.trimIndent()

        val rawJson = runWithFallback(primaryPlanModel, fallbackPlanModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        if (rawJson.isBlank()) {
            throw IllegalStateException("تعذر توليد الخطة الأسبوعية، حاول مرة أخرى.")
        }

        val json = JSONObject(rawJson)
        val ideasArr = json.optJSONArray("ideas")
            ?: throw IllegalStateException("استجابة غير مكتملة للخطة الأسبوعية.")

        return (0 until ideasArr.length()).mapNotNull { idx ->
            val item = ideasArr.optJSONObject(idx) ?: return@mapNotNull null
            val title = item.optString("title").trim()
            if (title.isBlank()) return@mapNotNull null
            PlannedIdea(
                topic = item.optString("topic", title).trim().take(300),
                title = title.take(160),
                hook = item.optString("hook").trim().take(600),
                description = item.optString("description").trim().take(5000),
                tags = item.optJSONArray("tags")?.let { arr ->
                    (0 until arr.length()).map { arr.optString(it).trim() }.filter { it.isNotBlank() }.take(10)
                } ?: emptyList(),
                scenes = item.optJSONArray("scenes")?.let { arr ->
                    (0 until arr.length()).map { arr.optString(it).trim() }.filter { it.isNotBlank() }.take(6)
                } ?: emptyList(),
                thumbnailText = item.optString("thumbnailText").trim().take(120),
                thumbnailPrompt = item.optString("thumbnailPrompt").trim().take(800),
                durationLabel = item.optString("durationLabel", format.durationHintAr).trim().take(40)
            )
        }
    }

    suspend fun generateCommentReply(
        commentText: String,
        channelName: String,
        tone: String,
        onStreamChunk: (String) -> Unit
    ): String {
        val prompt = """
            اكتب ردين قصيرين واحترافيين باللغة العربية (واحد ودود ومرحّب، وواحد يشجع على التفاعل والاشتراك) على هذا التعليق في قناة يوتيوب "$channelName":
            التعليق: "$commentText"
            أسلوب القناة: $tone
        """.trimIndent()

        return runWithFallback(primaryTextModel, fallbackTextModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onStreamChunk(buffer.toString())
                }
            }
            buffer.toString()
        }
    }

    suspend fun generateThumbnailBitmap(promptText: String): Bitmap {
        val fullPrompt = "Ultra high contrast YouTube video thumbnail, cinematic studio lighting, bold focal subject, vibrant crimson red and warm gold accents, dark dramatic background, clean composition, strictly NO text, NO letters, NO words, NO watermark: $promptText"
        val response = withTimeout(IMAGE_TIMEOUT_MS) {
            thumbnailModel.generateContent(fullPrompt)
        }
        val bitmap = response.candidates.firstOrNull()
            ?.content?.parts
            ?.filterIsInstance<ImagePart>()
            ?.firstOrNull()
            ?.image
        return bitmap ?: throw IllegalStateException("لم يُعد النموذج صورة، يرجى المحاولة بصياغة أخرى.")
    }
}
