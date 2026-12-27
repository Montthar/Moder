package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.AiTaskState
import com.example.data.ChannelProfile
import com.example.data.StudioStreamState
import com.example.data.VideoFormat
import com.example.data.YouTubeVideoSummary
import com.example.ui.components.StudioSectionHeader
import com.example.ui.components.formatCompactCount
import com.example.ui.theme.EmeraldSuccess

private val ALL_AR_DAYS = listOf("السبت", "الأحد", "الاثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChannelManagerScreen(
    profileState: StudioStreamState<ChannelProfile>,
    youtubeSessionActive: Boolean,
    youtubeBusy: Boolean,
    youtubeError: String?,
    recentVideos: List<YouTubeVideoSummary>,
    commentReplyState: AiTaskState<String>,
    onLinkYouTubeClick: () -> Unit,
    onRefreshYouTubeClick: () -> Unit,
    onSaveSettings: (
        channelName: String,
        niche: String,
        defaultStyle: VideoFormat,
        targetAudience: String,
        publishingTone: String,
        autopilotEnabled: Boolean,
        videosPerWeek: Int,
        preferredPublishHour: Int,
        preferredDays: List<String>
    ) -> Unit,
    onGenerateCommentReply: (String) -> Unit,
    onRunAutopilotNow: () -> Unit,
    onSignOutClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val profile = (profileState as? StudioStreamState.Success)?.data ?: ChannelProfile()
    var notificationsGranted by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            } else true
        )
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationsGranted = granted
    }
    val lastRunSummary = remember { com.example.data.PendingVideoStore.getLastRunSummary(context) }
    val lastRunMs = remember { com.example.data.PendingVideoStore.getLastRunMillis(context) }

    var channelName by remember(profile.channelName) { mutableStateOf(profile.channelName) }
    var niche by remember(profile.niche) { mutableStateOf(profile.niche) }
    var targetAudience by remember(profile.targetAudience) { mutableStateOf(profile.targetAudience) }
    var publishingTone by remember(profile.publishingTone) { mutableStateOf(profile.publishingTone) }
    var defaultStyle by remember(profile.defaultStyle) {
        mutableStateOf(VideoFormat.safeValueOf(profile.defaultStyle))
    }
    var autopilotEnabled by remember(profile.autopilotEnabled) { mutableStateOf(profile.autopilotEnabled) }
    var videosPerWeek by remember(profile.videosPerWeek) { mutableFloatStateOf(profile.videosPerWeek.toFloat()) }
    var publishHour by remember(profile.preferredPublishHour) { mutableFloatStateOf(profile.preferredPublishHour.toFloat()) }
    var preferredDays by remember(profile.preferredDays) { mutableStateOf(profile.preferredDays.toSet()) }

    var viewerComment by remember { mutableStateOf("") }

    val avatarPreview = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_channel_avatar_1798395471688)
    } else null

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            StudioSectionHeader(
                title = "إدارة القناة والربط المباشر",
                subtitle = "اربط قناتك بحساب Google بدون أي توكن أو مفاتيح"
            )
        }

        // Direct YouTube Linking Card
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AsyncImage(
                            model = R.drawable.img_channel_avatar_1798395471688,
                            contentDescription = "شعار قناة يوتيوب",
                            placeholder = avatarPreview,
                            error = avatarPreview,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (profile.youtubeLinked) profile.channelName else "ربط قناة يوتيوب",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = when {
                                    profile.youtubeLinked && youtubeSessionActive -> "متصلة وجاهزة للرفع التلقائي"
                                    profile.youtubeLinked -> "مربوطة — اضغط تحديث لتفعيل جلسة الرفع"
                                    else -> "يتم الربط مباشرة عبر موافقة Google الآمنة"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (profile.youtubeLinked) EmeraldSuccess else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (profile.youtubeLinked) {
                            IconButton(onClick = onRefreshYouTubeClick, enabled = !youtubeBusy) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "تحديث القناة")
                            }
                        }
                    }

                    if (profile.youtubeLinked && profile.subscriberCount != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(formatCompactCount(profile.subscriberCount), style = MaterialTheme.typography.titleLarge)
                                Text("مشترك", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(formatCompactCount(profile.videoCount ?: 0L), style = MaterialTheme.typography.titleLarge)
                                Text("فيديو", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(formatCompactCount(profile.viewCount ?: 0L), style = MaterialTheme.typography.titleLarge)
                                Text("مشاهدة", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }

                    if (!youtubeError.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = youtubeError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    Button(
                        onClick = onLinkYouTubeClick,
                        enabled = !youtubeBusy,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("channel_link_youtube_btn")
                    ) {
                        if (youtubeBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = Color.White,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            if (profile.youtubeLinked) "إعادة الربط / تحديث الصلاحيات"
                            else "ربط القناة الآن بحساب Google"
                        )
                    }

                    if (recentVideos.isNotEmpty()) {
                        Text(
                            text = "آخر الفيديوهات على قناتك:",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        recentVideos.take(4).forEach { vid ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = vid.title,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = vid.publishedAt,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Automation & Channel Preferences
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("إعدادات المدير التلقائي", style = MaterialTheme.typography.titleLarge)
                        Switch(
                            checked = autopilotEnabled,
                            onCheckedChange = { autopilotEnabled = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = EmeraldSuccess
                            )
                        )
                    }

                    OutlinedTextField(
                        value = channelName,
                        onValueChange = { channelName = it },
                        label = { Text("اسم القناة") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = niche,
                        onValueChange = { niche = it },
                        label = { Text("مجال القناة الرئيسي (عن شنو الفيديوهات)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = targetAudience,
                        onValueChange = { targetAudience = it },
                        label = { Text("الجمهور المستهدف") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = publishingTone,
                        onValueChange = { publishingTone = it },
                        label = { Text("أسلوب الإلقاء والشخصية") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("النوع الافتراضي للفيديوهات:", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VideoFormat.entries.forEach { fmt ->
                            FilterChip(
                                selected = defaultStyle == fmt,
                                onClick = { defaultStyle = fmt },
                                label = { Text(fmt.labelAr) }
                            )
                        }
                    }

                    Text("عدد الفيديوهات أسبوعياً: ${videosPerWeek.toInt()} فيديوهات", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = videosPerWeek,
                        onValueChange = { videosPerWeek = it },
                        valueRange = 1f..14f,
                        steps = 12
                    )

                    Text("الساعة المفضلة للنشر: ${publishHour.toInt()}:00", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = publishHour,
                        onValueChange = { publishHour = it },
                        valueRange = 0f..23f,
                        steps = 22
                    )

                    Text("أيام النشر:", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ALL_AR_DAYS.forEach { day ->
                            val active = day in preferredDays
                            FilterChip(
                                selected = active,
                                onClick = {
                                    preferredDays = if (active) preferredDays - day else preferredDays + day
                                },
                                label = { Text(day) }
                            )
                        }
                    }

                    Button(
                        onClick = {
                            onSaveSettings(
                                channelName,
                                niche,
                                defaultStyle,
                                targetAudience,
                                publishingTone,
                                autopilotEnabled,
                                videosPerWeek.toInt(),
                                publishHour.toInt(),
                                preferredDays.toList()
                            )
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("save_channel_settings_btn")
                    ) {
                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("حفظ إعدادات القناة")
                    }

                    OutlinedButton(
                        onClick = onRunAutopilotNow,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("run_autopilot_now_btn")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("تشغيل الفحص والنشر التلقائي الآن")
                    }

                    if (!notificationsGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        OutlinedButton(
                            onClick = {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Text("تفعيل إشعارات النشر التلقائي")
                        }
                    }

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
                                text = "كيف يعمل النشر حتى والتطبيق مغلق؟",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Text(
                                text = "• يشتغل المدير التلقائي في الخلفية كل 12 ساعة تلقائياً لتوليد وجدولة أفكار جديدة ونشر أي فيديو أرفقت ملفه.\n• الفيديوهات المرفوعة كـ «مجدولة» تنشرها خوادم يوتيوب تلقائياً في موعدها حتى لو هاتفك مغلق.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (lastRunMs > 0L && lastRunSummary.isNotBlank()) {
                                Text(
                                    text = "آخر فحص تلقائي: $lastRunSummary",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = EmeraldSuccess
                                )
                            }
                        }
                    }
                }
            }
        }

        // AI Comment Reply Assistant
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Forum,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Text("مساعد الرد الذكي على التعليقات", style = MaterialTheme.typography.titleMedium)
                    }
                    OutlinedTextField(
                        value = viewerComment,
                        onValueChange = { viewerComment = it },
                        label = { Text("الصق تعليق المتابع هنا") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = { onGenerateCommentReply(viewerComment) },
                        enabled = commentReplyState !is AiTaskState.Loading,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("اقتراح ردود ذكية")
                    }
                    when (commentReplyState) {
                        is AiTaskState.Loading -> Text(
                            commentReplyState.statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        is AiTaskState.Error -> Text(
                            commentReplyState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                        is AiTaskState.Success -> Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = commentReplyState.data,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                        AiTaskState.Idle -> Unit
                    }
                }
            }
        }

        // Sign Out
        item {
            OutlinedButton(
                onClick = onSignOutClick,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("sign_out_button")
            ) {
                Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("تسجيل الخروج من الحساب")
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
