package com.example

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.MovieFilter
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.MovieFilter
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ai.configureAppCheck
import com.example.media.PortraitImageUtils
import com.example.model.ExportState
import com.example.model.StudioTab
import com.example.ui.AgeTimelineUiState
import com.example.ui.AgeTimelineViewModel
import com.example.ui.MilestonesGalleryScreen
import com.example.ui.MorphStudioScreen
import com.example.ui.PortraitSetupScreen
import com.example.ui.theme.NetThoiGianTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before any UI or Firebase calls.
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            NetThoiGianTheme(darkTheme = true) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    NetThoiGianApp()
                }
            }
        }
    }
}

@Composable
fun NetThoiGianApp(
    viewModel: AgeTimelineViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    // Zero-permission Android Photo Picker (Play Policy compliant)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.loadSourcePortrait(context, uri)
        }
    }

    // Native Camera capture via FileProvider URI
    val cameraCaptureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { captured ->
        val uri = pendingCameraUri
        if (captured && uri != null) {
            viewModel.loadSourcePortrait(context, uri)
        }
    }

    val launchCameraCapture: () -> Unit = {
        val tempUri = PortraitImageUtils.createTempCameraUri(context)
        pendingCameraUri = tempUri
        cameraCaptureLauncher.launch(tempUri)
    }

    // Runtime CAMERA permission flow
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchCameraCapture()
        } else {
            viewModel.showNotice(
                "Cần quyền Máy ảnh để chụp ảnh trực tiếp. Bạn vẫn có thể chọn ảnh từ thư viện."
            )
        }
    }

    val onTakePhotoRequest: () -> Unit = {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            launchCameraCapture()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val onPickPhotoRequest: () -> Unit = {
        photoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    // Surface transient notifications via Snackbar
    LaunchedEffect(uiState.noticeMessage) {
        val message = uiState.noticeMessage
        if (!message.isNullOrBlank()) {
            snackbarHostState.showSnackbar(message)
            viewModel.clearNotice()
        }
    }

    // Handle system Back cleanly when on secondary tabs
    BackHandler(enabled = uiState.activeTab != StudioTab.PORTRAIT) {
        viewModel.selectTab(StudioTab.PORTRAIT)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 640.dp

        if (useNavigationRail) {
            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                contentWindowInsets = WindowInsets.safeDrawing
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    AppNavigationRail(
                        uiState = uiState,
                        onSelectTab = viewModel::selectTab
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        ActiveTabContent(
                            uiState = uiState,
                            context = context,
                            viewModel = viewModel,
                            onTakePhotoRequest = onTakePhotoRequest,
                            onPickPhotoRequest = onPickPhotoRequest
                        )
                    }
                }
            }
        } else {
            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    AppBottomNavigationBar(
                        uiState = uiState,
                        onSelectTab = viewModel::selectTab
                    )
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    ActiveTabContent(
                        uiState = uiState,
                        context = context,
                        viewModel = viewModel,
                        onTakePhotoRequest = onTakePhotoRequest,
                        onPickPhotoRequest = onPickPhotoRequest
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveTabContent(
    uiState: AgeTimelineUiState,
    context: Context,
    viewModel: AgeTimelineViewModel,
    onTakePhotoRequest: () -> Unit,
    onPickPhotoRequest: () -> Unit
) {
    when (uiState.activeTab) {
        StudioTab.PORTRAIT -> PortraitSetupScreen(
            uiState = uiState,
            onTakePhotoClick = onTakePhotoRequest,
            onPickPhotoClick = onPickPhotoRequest,
            onSelectPreset = viewModel::selectPreset,
            onToggleAgeChip = viewModel::toggleAgeChip,
            onStartGeneration = viewModel::startGeneratingAllMilestones
        )

        StudioTab.MILESTONES -> MilestonesGalleryScreen(
            uiState = uiState,
            onStopGeneration = viewModel::stopGeneration,
            onRegenerateMilestone = viewModel::regenerateSingleMilestone,
            onOpenMorphStudio = { viewModel.selectTab(StudioTab.MORPH_VIDEO) },
            onGoToPortraitSetup = { viewModel.selectTab(StudioTab.PORTRAIT) }
        )

        StudioTab.MORPH_VIDEO -> MorphStudioScreen(
            uiState = uiState,
            onTogglePlayback = viewModel::toggleMorphPlayback,
            onScrubProgress = { p -> viewModel.setMorphProgress(p, pausePlayback = true) },
            onAdvancePlayback = { p -> viewModel.setMorphProgress(p, pausePlayback = false) },
            onSelectTransitionStyle = viewModel::setTransitionStyle,
            onSelectSpeed = viewModel::setSpeedOption,
            onToggleAgeBadge = viewModel::setShowAgeBadge,
            onToggleTimelineBar = viewModel::setShowTimelineBar,
            onExportVideo = { viewModel.exportAndDownloadVideo(context) },
            onOpenVideo = { success -> openExportedVideo(context, success, viewModel::showNotice) },
            onShareVideo = { success -> shareExportedVideo(context, success, viewModel::showNotice) },
            onGoToMilestones = {
                val target = if (uiState.milestones.isEmpty()) StudioTab.PORTRAIT else StudioTab.MILESTONES
                viewModel.selectTab(target)
            }
        )
    }
}

@Composable
private fun AppBottomNavigationBar(
    uiState: AgeTimelineUiState,
    onSelectTab: (StudioTab) -> Unit
) {
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp
    ) {
        StudioTab.entries.forEach { tab ->
            val selected = uiState.activeTab == tab
            NavigationBarItem(
                selected = selected,
                onClick = { onSelectTab(tab) },
                icon = { TabIconWithBadge(tab = tab, selected = selected, uiState = uiState) },
                label = { Text(tab.title, maxLines = 1) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    indicatorColor = MaterialTheme.colorScheme.primary,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
            )
        }
    }
}

@Composable
private fun AppNavigationRail(
    uiState: AgeTimelineUiState,
    onSelectTab: (StudioTab) -> Unit
) {
    NavigationRail(
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        StudioTab.entries.forEach { tab ->
            val selected = uiState.activeTab == tab
            NavigationRailItem(
                selected = selected,
                onClick = { onSelectTab(tab) },
                icon = { TabIconWithBadge(tab = tab, selected = selected, uiState = uiState) },
                label = { Text(tab.title) },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    indicatorColor = MaterialTheme.colorScheme.primary,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                modifier = Modifier.testTag("rail_tab_${tab.name.lowercase()}")
            )
        }
    }
}

@Composable
private fun TabIconWithBadge(
    tab: StudioTab,
    selected: Boolean,
    uiState: AgeTimelineUiState
) {
    val icon = when (tab) {
        StudioTab.PORTRAIT -> if (selected) Icons.Filled.Face else Icons.Outlined.Face
        StudioTab.MILESTONES -> if (selected) Icons.Filled.Collections else Icons.Outlined.Collections
        StudioTab.MORPH_VIDEO -> if (selected) Icons.Filled.MovieFilter else Icons.Outlined.MovieFilter
    }
    val showCountBadge = tab == StudioTab.MILESTONES && uiState.completedCount > 0
    val showReadyDot = tab == StudioTab.MORPH_VIDEO && uiState.canOpenMorphStudio

    if (showCountBadge || showReadyDot) {
        BadgedBox(
            badge = {
                if (showCountBadge) {
                    Badge(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary
                    ) {
                        Text("${uiState.completedCount}")
                    }
                } else {
                    Badge(containerColor = MaterialTheme.colorScheme.tertiary)
                }
            }
        ) {
            Icon(imageVector = icon, contentDescription = tab.title)
        }
    } else {
        Icon(imageVector = icon, contentDescription = tab.title)
    }
}

private fun openExportedVideo(
    context: Context,
    exported: ExportState.Success,
    onError: (String) -> Unit
) {
    try {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(exported.videoUri, "video/mp4")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Mở video bằng"))
    } catch (_: Exception) {
        onError("Video đã được lưu tại ${exported.savedLocationLabel}, nhưng thiết bị không tìm thấy trình phát video.")
    }
}

private fun shareExportedVideo(
    context: Context,
    exported: ExportState.Success,
    onError: (String) -> Unit
) {
    try {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, exported.videoUri)
            putExtra(Intent.EXTRA_SUBJECT, "Video biến đổi Nét Thời Gian")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Chia sẻ video MP4"))
    } catch (_: Exception) {
        onError("Không thể mở hộp thoại chia sẻ video.")
    }
}
