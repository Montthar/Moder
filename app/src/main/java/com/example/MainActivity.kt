package com.example

import android.app.Activity
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.auth.attemptAutoSignIn
import com.example.auth.findActivity
import com.example.auth.signOut
import com.example.data.AiStudioService
import com.example.data.StudioRepository
import com.example.data.VideoProject
import com.example.data.YouTubeConnector
import com.example.data.configureAppCheck
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.ChannelManagerScreen
import com.example.ui.screens.CreateVideoScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.PipelineScreen
import com.example.ui.screens.VideoDetailSheet
import com.example.ui.theme.QanatiStudioTheme
import com.example.viewmodel.StudioViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

private enum class StudioTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
) {
    HOME("الرئيسية", Icons.Rounded.Home, Icons.Outlined.Home, "tab_home"),
    CREATE("إنشاء", Icons.Rounded.AutoAwesome, Icons.Outlined.AutoAwesome, "tab_create"),
    PIPELINE("الجدول", Icons.Rounded.CalendarMonth, Icons.Outlined.CalendarMonth, "tab_pipeline"),
    CHANNEL("القناة", Icons.Rounded.Tune, Icons.Outlined.Tune, "tab_channel")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Step 1: Configure Firebase App Check with launch intent BEFORE UI, ViewModels, or Firebase calls.
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            QanatiStudioTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    QanatiStudioRoot()
                }
            }
        }
    }
}

@Composable
private fun QanatiStudioRoot() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    LaunchedEffect(Unit) {
        if (currentUser == null) {
            attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = { currentUser = Firebase.auth.currentUser },
                onUnauthenticated = {},
                scope = scope
            )
        }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
    } else {
        key(user.uid) {
            val db = remember(context) {
                FirebaseFirestore.getInstance(
                    context.applicationContext.getString(R.string.firestore_database_id)
                )
            }
            val repository = remember(db) { StudioRepository(db) }
            val aiService = remember { AiStudioService() }
            val ytConnector = remember { YouTubeConnector() }
            val viewModel: StudioViewModel = viewModel(
                key = user.uid,
                factory = StudioViewModel.provideFactory(user.uid, repository, aiService, ytConnector)
            )
            AuthenticatedStudioShell(
                viewModel = viewModel,
                onSignOut = {
                    signOut(credentialManager, scope) {
                        currentUser = null
                    }
                }
            )
        }
    }
}

@Composable
private fun AuthenticatedStudioShell(
    viewModel: StudioViewModel,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var currentTab by remember { mutableStateOf(StudioTab.HOME) }
    var selectedProject by remember { mutableStateOf<VideoProject?>(null) }

    val profileState by viewModel.profileState.collectAsStateWithLifecycle()
    val projectsState by viewModel.projectsState.collectAsStateWithLifecycle()
    val logsState by viewModel.logsState.collectAsStateWithLifecycle()
    val generatedVideoState by viewModel.generatedVideoState.collectAsStateWithLifecycle()
    val thumbnailState by viewModel.thumbnailState.collectAsStateWithLifecycle()
    val weeklyPlanBusy by viewModel.weeklyPlanBusy.collectAsStateWithLifecycle()
    val commentReplyState by viewModel.commentReplyState.collectAsStateWithLifecycle()
    val youtubeSessionActive by viewModel.youtubeSessionActive.collectAsStateWithLifecycle()
    val youtubeBusy by viewModel.youtubeBusy.collectAsStateWithLifecycle()
    val youtubeError by viewModel.youtubeError.collectAsStateWithLifecycle()
    val recentVideos by viewModel.recentYouTubeVideos.collectAsStateWithLifecycle()
    val uploadBusy by viewModel.youtubeUploadBusy.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel) {
        viewModel.snackbarEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(profileState) {
        val profile = (profileState as? com.example.data.StudioStreamState.Success)?.data
        if (profile != null) {
            if (profile.autopilotEnabled) {
                com.example.work.AutopilotScheduler.schedulePeriodic(context)
            } else {
                com.example.work.AutopilotScheduler.cancelPeriodic(context)
            }
        }
    }

    val ytResolutionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val activity = context.findActivity() ?: return@rememberLauncherForActivityResult
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.onYouTubeResolutionResult(activity, result.data)
        }
    }

    val triggerYouTubeLink: () -> Unit = {
        val activity = context.findActivity()
        if (activity != null) {
            viewModel.startYouTubeLink(activity) { sender ->
                ytResolutionLauncher.launch(IntentSenderRequest.Builder(sender).build())
            }
        }
    }

    val triggerYouTubeRefresh: () -> Unit = {
        val activity = context.findActivity()
        if (activity != null) {
            viewModel.refreshYouTubeChannel(activity) { sender ->
                ytResolutionLauncher.launch(IntentSenderRequest.Builder(sender).build())
            }
        }
    }

    if (currentTab != StudioTab.HOME && selectedProject == null) {
        BackHandler { currentTab = StudioTab.HOME }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        StudioTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label, maxLines = 1) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                ),
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        StudioTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label, maxLines = 1) },
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier.weight(1f).fillMaxSize()
                ) {
                    androidx.compose.foundation.layout.Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        val contentModifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 760.dp)
                        when (currentTab) {
                            StudioTab.HOME -> DashboardScreen(
                                profileState = profileState,
                                projectsState = projectsState,
                                logsState = logsState,
                                youtubeSessionActive = youtubeSessionActive,
                                youtubeBusy = youtubeBusy,
                                weeklyPlanBusy = weeklyPlanBusy,
                                onToggleAutopilot = { enabled -> viewModel.toggleAutopilot(enabled, context) },
                                onLinkYouTubeClick = triggerYouTubeLink,
                                onNavigateToCreate = { currentTab = StudioTab.CREATE },
                                onNavigateToPipeline = { currentTab = StudioTab.PIPELINE },
                                onGenerateWeeklyPlan = viewModel::generateWeeklyPlanAndSave,
                                onProjectClick = { selectedProject = it },
                                modifier = contentModifier
                            )
                            StudioTab.CREATE -> CreateVideoScreen(
                                profileState = profileState,
                                generatedVideoState = generatedVideoState,
                                thumbnailState = thumbnailState,
                                onGenerateVideo = viewModel::generateVideo,
                                onAutoGenerateFromNiche = viewModel::autoGenerateFromNiche,
                                onGenerateThumbnail = viewModel::generateThumbnail,
                                onSaveProject = { pkg, status, scheduleMs ->
                                    viewModel.saveGeneratedProject(pkg, status, scheduleMs) {
                                        currentTab = StudioTab.PIPELINE
                                    }
                                },
                                onReset = viewModel::resetGeneratedVideo,
                                modifier = contentModifier
                            )
                            StudioTab.PIPELINE -> PipelineScreen(
                                projectsState = projectsState,
                                weeklyPlanBusy = weeklyPlanBusy,
                                onGenerateWeeklyPlan = viewModel::generateWeeklyPlanAndSave,
                                onNavigateToCreate = { currentTab = StudioTab.CREATE },
                                onProjectClick = { selectedProject = it },
                                modifier = contentModifier
                            )
                            StudioTab.CHANNEL -> ChannelManagerScreen(
                                profileState = profileState,
                                youtubeSessionActive = youtubeSessionActive,
                                youtubeBusy = youtubeBusy,
                                youtubeError = youtubeError,
                                recentVideos = recentVideos,
                                commentReplyState = commentReplyState,
                                onLinkYouTubeClick = triggerYouTubeLink,
                                onRefreshYouTubeClick = triggerYouTubeRefresh,
                                onSaveSettings = { name, niche, style, audience, tone, auto, perWeek, hour, days ->
                                    viewModel.saveChannelSettings(
                                        name, niche, style, audience, tone, auto, perWeek, hour, days, context
                                    )
                                },
                                onGenerateCommentReply = viewModel::generateCommentReply,
                                onRunAutopilotNow = { viewModel.runAutopilotNow(context) },
                                onSignOutClick = onSignOut,
                                modifier = contentModifier
                            )
                        }
                    }
                }
            }
        }
    }

    selectedProject?.let { project ->
        VideoDetailSheet(
            project = project,
            uploadBusy = uploadBusy,
            onDismiss = { selectedProject = null },
            onStatusChange = { newStatus ->
                viewModel.updateProjectStatus(project, newStatus)
                selectedProject = project.copy(status = newStatus.name)
            },
            onUploadVideoUri = { uri ->
                val activity = context.findActivity()
                if (activity != null) {
                    viewModel.uploadVideoToYouTube(context, activity, uri, project) { sender ->
                        ytResolutionLauncher.launch(IntentSenderRequest.Builder(sender).build())
                    }
                }
            },
            onAttachForBackground = { uri ->
                viewModel.attachVideoForBackgroundPublish(context, project, uri)
            },
            onDelete = { viewModel.deleteProject(project.id) }
        )
    }
}
