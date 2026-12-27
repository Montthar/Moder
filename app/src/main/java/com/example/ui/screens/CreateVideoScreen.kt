package com.example.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ScheduleSend
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.AiTaskState
import com.example.data.ChannelProfile
import com.example.data.GeneratedVideoPackage
import com.example.data.StudioStreamState
import com.example.data.VideoFormat
import com.example.data.VideoStatus
import com.example.ui.components.StudioSectionHeader
import java.util.Calendar

private val CONTENT_NICHES = listOf(
    "التقنية والذكاء الاصطناعي",
    "قصص وغرائب",
    "أخبار وترندات",
    "ربح ومال وأعمال",
    "تطوير ذات وإنتاجية",
    "ألعاب وقيمنق",
    "صحة ولياقة",
    "طبخ ووصفات"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CreateVideoScreen(
    profileState: StudioStreamState<ChannelProfile>,
    generatedVideoState: AiTaskState<GeneratedVideoPackage>,
    thumbnailState: AiTaskState<Bitmap>,
    onGenerateVideo: (topic: String, format: VideoFormat, tone: String, audience: String, niche: String) -> Unit,
    onAutoGenerateFromNiche: (niche: String, format: VideoFormat, tone: String, audience: String) -> Unit,
    onGenerateThumbnail: (prompt: String) -> Unit,
    onSaveProject: (GeneratedVideoPackage, VideoStatus, Long?) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier
) {
    val profile = (profileState as? StudioStreamState.Success)?.data ?: ChannelProfile()
    var selectedNiche by remember(profile.niche) {
        mutableStateOf(profile.niche.ifBlank { CONTENT_NICHES.first() })
    }
    var topic by remember { mutableStateOf("") }
    var selectedFormat by remember(profile.defaultStyle) {
        mutableStateOf(VideoFormat.safeValueOf(profile.defaultStyle))
    }
    var tone by remember(profile.publishingTone) {
        mutableStateOf(profile.publishingTone.ifBlank { "حماسي، بسيط وواضح" })
    }
    var scheduleOffsetDays by remember { mutableIntStateOf(1) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            StudioSectionHeader(
                title = "اختر نوع المحتوى فقط",
                subtitle = "والذكاء الاصطناعي يبتكر الفكرة ويكتب الفيديو كاملاً"
            )
        }

        // Niche-first Auto Idea Card
        item {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "1. اختر مجال المحتوى:",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CONTENT_NICHES.forEach { nicheItem ->
                            FilterChip(
                                selected = selectedNiche == nicheItem,
                                onClick = { selectedNiche = nicheItem },
                                label = { Text(nicheItem, style = MaterialTheme.typography.labelSmall) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            )
                        }
                    }

                    Text(
                        text = "2. شكل الفيديو:",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VideoFormat.entries.forEach { format ->
                            FilterChip(
                                selected = selectedFormat == format,
                                onClick = { selectedFormat = format },
                                label = { Text(format.labelAr) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            )
                        }
                    }

                    Button(
                        onClick = {
                            onAutoGenerateFromNiche(
                                selectedNiche,
                                selectedFormat,
                                tone,
                                profile.targetAudience
                            )
                        },
                        enabled = generatedVideoState !is AiTaskState.Loading,
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .testTag("auto_idea_button")
                    ) {
                        if (generatedVideoState is AiTaskState.Loading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = Color.White,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(generatedVideoState.statusText, maxLines = 1)
                        } else {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                "ابتكر الفكرة وأنشئ الفيديو تلقائياً",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        // Optional Manual Topic Card
        item {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "أو اكتب فكرة محددة (اختياري):",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = topic,
                        onValueChange = { topic = it },
                        label = { Text("موضوع الفيديو") },
                        placeholder = { Text("مثال: أفضل 3 أدوات ذكاء اصطناعي مجانية") },
                        minLines = 2,
                        maxLines = 3,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("video_topic_input")
                    )
                    OutlinedTextField(
                        value = tone,
                        onValueChange = { tone = it },
                        label = { Text("أسلوب ونبرة الإلقاء") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = {
                            onGenerateVideo(
                                topic,
                                selectedFormat,
                                tone,
                                profile.targetAudience,
                                selectedNiche
                            )
                        },
                        enabled = generatedVideoState !is AiTaskState.Loading && topic.isNotBlank(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("generate_video_button")
                    ) {
                        Text("إنشاء فيديو من الفكرة المكتوبة")
                    }
                }
            }
        }

        // Result / Error States
        when (generatedVideoState) {
            is AiTaskState.Idle -> Unit
            is AiTaskState.Loading -> {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.secondary)
                            Text(
                                text = "جارٍ تصميم العنوان، الهوك، السيناريو، المشاهد، والوصف...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            is AiTaskState.Error -> {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = generatedVideoState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }
            is AiTaskState.Success -> {
                val pkg = generatedVideoState.data
                item {
                    GeneratedPackageCard(
                        pkg = pkg,
                        thumbnailState = thumbnailState,
                        scheduleOffsetDays = scheduleOffsetDays,
                        preferredHour = profile.preferredPublishHour.toInt(),
                        onScheduleOffsetChange = { scheduleOffsetDays = it },
                        onGenerateThumbnail = { onGenerateThumbnail(pkg.thumbnailPrompt) },
                        onSaveDraft = { onSaveProject(pkg, VideoStatus.READY, null) },
                        onSchedule = {
                            val cal = Calendar.getInstance().apply {
                                add(Calendar.DAY_OF_YEAR, scheduleOffsetDays)
                                set(Calendar.HOUR_OF_DAY, profile.preferredPublishHour.toInt())
                                set(Calendar.MINUTE, 0)
                                set(Calendar.SECOND, 0)
                                set(Calendar.MILLISECOND, 0)
                            }
                            onSaveProject(pkg, VideoStatus.SCHEDULED, cal.timeInMillis)
                        },
                        onReset = onReset
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GeneratedPackageCard(
    pkg: GeneratedVideoPackage,
    thumbnailState: AiTaskState<Bitmap>,
    scheduleOffsetDays: Int,
    preferredHour: Int,
    onScheduleOffsetChange: (Int) -> Unit,
    onGenerateThumbnail: () -> Unit,
    onSaveDraft: () -> Unit,
    onSchedule: () -> Unit,
    onReset: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "حزمة الفيديو جاهزة",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.secondary
                )
                OutlinedButton(
                    onClick = onReset,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "فيديو جديد", modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("جديد")
                }
            }

            ResultBlock("العنوان المقترح", pkg.title)

            if (pkg.altTitles.isNotEmpty()) {
                ResultBlock("عناوين بديلة للاختبار", pkg.altTitles.joinToString("\n• ", prefix = "• "))
            }

            ResultBlock("الهوك الافتتاحي (أول 5 ثوانٍ)", pkg.hook)
            ResultBlock("السيناريو الكامل", pkg.script)

            if (pkg.scenes.isNotEmpty()) {
                ResultBlock(
                    "تقسيم المشاهد البصرية",
                    pkg.scenes.mapIndexed { i, s -> "${i + 1}. $s" }.joinToString("\n")
                )
            }

            ResultBlock("الوصف المهيأ لمحركات البحث (SEO)", pkg.description)

            if (pkg.tags.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "الكلمات المفتاحية",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        pkg.tags.forEach { tag ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                shape = RoundedCornerShape(50)
                            ) {
                                Text(
                                    text = "#$tag",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Thumbnail preview + AI Generator (Nano Banana 2.1)
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "الصورة المصغرة • نص مقترح: «${pkg.thumbnailText}»",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    when (thumbnailState) {
                        is AiTaskState.Success -> {
                            Image(
                                bitmap = thumbnailState.data.asImageBitmap(),
                                contentDescription = "الصورة المصغرة المولدة بالذكاء الاصطناعي",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                                    .clip(MaterialTheme.shapes.small)
                            )
                        }
                        is AiTaskState.Loading -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                                    .clip(MaterialTheme.shapes.small),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator(color = MaterialTheme.colorScheme.secondary)
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        "جارٍ تصميم الصورة (30-60 ثانية)...",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        is AiTaskState.Error -> {
                            Text(
                                text = thumbnailState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        AiTaskState.Idle -> Unit
                    }

                    OutlinedButton(
                        onClick = onGenerateThumbnail,
                        enabled = thumbnailState !is AiTaskState.Loading,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("generate_thumbnail_button")
                    ) {
                        Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("تصميم صورة مصغرة 16:9 بالذكاء الاصطناعي")
                    }
                }
            }

            // Schedule Day Selector
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "موعد النشر المقترح (الساعة $preferredHour:00):",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(1 to "غداً", 2 to "بعد يومين", 3 to "بعد 3 أيام", 7 to "الأسبوع القادم").forEach { (days, label) ->
                        FilterChip(
                            selected = scheduleOffsetDays == days,
                            onClick = { onScheduleOffsetChange(days) },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }

            // Save / Schedule CTAs
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onSaveDraft,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("save_ready_button")
                ) {
                    Icon(Icons.Rounded.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("حفظ كجاهز")
                }
                Button(
                    onClick = onSchedule,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier
                        .weight(1.2f)
                        .height(50.dp)
                        .testTag("schedule_video_button")
                ) {
                    Icon(Icons.Rounded.ScheduleSend, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("جدولة النشر")
                }
            }
        }
    }
}

@Composable
private fun ResultBlock(label: String, body: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.secondary
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
