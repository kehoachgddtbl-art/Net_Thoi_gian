package com.example.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AgeProgressionRepository
import com.example.media.MorphVideoExporter
import com.example.media.PortraitImageUtils
import com.example.model.AgeFrame
import com.example.model.AgeMilestoneItem
import com.example.model.AgePreset
import com.example.model.ExportState
import com.example.model.MilestoneStatus
import com.example.model.MorphTransitionStyle
import com.example.model.StudioTab
import com.example.model.VideoSpeedOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TAG = "AgeTimelineViewModel"

data class AgeTimelineUiState(
    val activeTab: StudioTab = StudioTab.PORTRAIT,
    val sourceBitmap: Bitmap? = null,
    val isLoadingSource: Boolean = false,
    val selectedPreset: AgePreset? = AgePreset.QUICK_FOUR,
    val selectedAges: List<Int> = AgePreset.QUICK_FOUR.ages,
    val milestones: List<AgeMilestoneItem> = emptyList(),
    val isGenerating: Boolean = false,
    val currentGeneratingAge: Int? = null,
    val completedCount: Int = 0,
    val transitionStyle: MorphTransitionStyle = MorphTransitionStyle.SMOOTH_DISSOLVE,
    val speedOption: VideoSpeedOption = VideoSpeedOption.BALANCED,
    val showAgeBadge: Boolean = true,
    val showTimelineBar: Boolean = true,
    val isMorphPlaying: Boolean = true,
    val morphProgress: Float = 0f,
    val exportState: ExportState = ExportState.Idle,
    val noticeMessage: String? = null
) {
    val readyFrames: List<AgeFrame>
        get() = milestones
            .filter { it.status == MilestoneStatus.READY && it.bitmap != null }
            .sortedBy { it.age }
            .map { AgeFrame(age = it.age, bitmap = it.bitmap!!) }

    val canOpenMorphStudio: Boolean
        get() = readyFrames.size >= 2
}

class AgeTimelineViewModel(
    private val aiRepository: AgeProgressionRepository = AgeProgressionRepository(),
    private val videoExporter: MorphVideoExporter = MorphVideoExporter()
) : ViewModel() {

    private val _uiState = MutableStateFlow(AgeTimelineUiState())
    val uiState: StateFlow<AgeTimelineUiState> = _uiState.asStateFlow()

    private var generationJob: Job? = null
    private var exportJob: Job? = null

    fun selectTab(tab: StudioTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun clearNotice() {
        _uiState.update { it.copy(noticeMessage = null) }
    }

    fun showNotice(message: String) {
        _uiState.update { it.copy(noticeMessage = message) }
    }

    fun loadSourcePortrait(context: Context, uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingSource = true, noticeMessage = null) }
            try {
                val prepared = PortraitImageUtils.loadAndPreparePortrait(context, uri, targetSize = 1024)
                generationJob?.cancel()
                exportJob?.cancel()
                _uiState.update { state ->
                    state.copy(
                        sourceBitmap = prepared,
                        isLoadingSource = false,
                        milestones = emptyList(),
                        isGenerating = false,
                        currentGeneratingAge = null,
                        completedCount = 0,
                        exportState = ExportState.Idle,
                        morphProgress = 0f
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load source portrait", e)
                _uiState.update {
                    it.copy(
                        isLoadingSource = false,
                        noticeMessage = e.localizedMessage ?: "Không thể mở ảnh đã chọn."
                    )
                }
            }
        }
    }

    fun selectPreset(preset: AgePreset) {
        _uiState.update {
            it.copy(
                selectedPreset = preset,
                selectedAges = preset.ages.sorted()
            )
        }
    }

    fun toggleAgeChip(age: Int) {
        _uiState.update { state ->
            val current = state.selectedAges.toMutableList()
            if (current.contains(age)) {
                if (current.size <= 2) {
                    return@update state.copy(
                        noticeMessage = "Cần giữ tối thiểu 2 mốc độ tuổi để biến đổi từ trẻ đến già."
                    )
                }
                current.remove(age)
            } else {
                if (current.size >= 8) {
                    return@update state.copy(
                        noticeMessage = "Bạn có thể chọn tối đa 8 mốc độ tuổi cho mỗi video."
                    )
                }
                current.add(age)
            }
            val sorted = current.sorted()
            val matchedPreset = AgePreset.entries.firstOrNull { it.ages == sorted }
            state.copy(
                selectedAges = sorted,
                selectedPreset = matchedPreset
            )
        }
    }

    fun startGeneratingAllMilestones() {
        val source = _uiState.value.sourceBitmap
        if (source == null) {
            showNotice("Vui lòng chụp hoặc chọn ảnh khuôn mặt trước.")
            return
        }
        val targetAges = _uiState.value.selectedAges.sorted()
        if (targetAges.size < 2) {
            showNotice("Vui lòng chọn ít nhất 2 mốc độ tuổi.")
            return
        }

        generationJob?.cancel()
        val initialItems = targetAges.map { AgeMilestoneItem(age = it, status = MilestoneStatus.PENDING) }
        _uiState.update {
            it.copy(
                activeTab = StudioTab.MILESTONES,
                milestones = initialItems,
                isGenerating = true,
                currentGeneratingAge = targetAges.first(),
                completedCount = 0,
                exportState = ExportState.Idle,
                morphProgress = 0f,
                noticeMessage = null
            )
        }

        generationJob = viewModelScope.launch {
            try {
                for (age in targetAges) {
                    updateMilestone(age) {
                        it.copy(status = MilestoneStatus.GENERATING, errorMessage = null)
                    }
                    _uiState.update { it.copy(currentGeneratingAge = age) }

                    try {
                        val agedBitmap = aiRepository.generateAgedPortrait(
                            sourceBitmap = source,
                            targetAge = age
                        )
                        updateMilestone(age) {
                            it.copy(
                                status = MilestoneStatus.READY,
                                bitmap = agedBitmap,
                                errorMessage = null
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "Error generating milestone $age", e)
                        updateMilestone(age) {
                            it.copy(
                                status = MilestoneStatus.ERROR,
                                errorMessage = e.localizedMessage ?: "Tạo ảnh thất bại."
                            )
                        }
                    }

                    val readyCount = _uiState.value.milestones.count { it.status == MilestoneStatus.READY }
                    _uiState.update { it.copy(completedCount = readyCount) }
                }
            } finally {
                _uiState.update { state ->
                    val finished = state.milestones.map { item ->
                        if (item.status == MilestoneStatus.GENERATING) {
                            item.copy(status = MilestoneStatus.PENDING)
                        } else {
                            item
                        }
                    }
                    state.copy(
                        milestones = finished,
                        isGenerating = false,
                        currentGeneratingAge = null,
                        completedCount = finished.count { it.status == MilestoneStatus.READY }
                    )
                }
            }
        }
    }

    fun stopGeneration() {
        generationJob?.cancel()
        _uiState.update {
            it.copy(
                isGenerating = false,
                currentGeneratingAge = null,
                noticeMessage = "Đã dừng tạo ảnh. Bạn vẫn có thể xem các mốc đã hoàn thành."
            )
        }
    }

    fun regenerateSingleMilestone(age: Int) {
        val source = _uiState.value.sourceBitmap ?: return
        if (_uiState.value.isGenerating) {
            showNotice("Vui lòng đợi tiến trình hiện tại hoàn tất hoặc nhấn Dừng.")
            return
        }

        generationJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isGenerating = true,
                    currentGeneratingAge = age,
                    exportState = ExportState.Idle
                )
            }
            updateMilestone(age) {
                it.copy(status = MilestoneStatus.GENERATING, errorMessage = null)
            }

            try {
                val agedBitmap = aiRepository.generateAgedPortrait(source, age)
                updateMilestone(age) {
                    it.copy(
                        status = MilestoneStatus.READY,
                        bitmap = agedBitmap,
                        errorMessage = null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Retry failed for milestone $age", e)
                updateMilestone(age) {
                    it.copy(
                        status = MilestoneStatus.ERROR,
                        errorMessage = e.localizedMessage ?: "Tạo lại thất bại."
                    )
                }
            } finally {
                val readyCount = _uiState.value.milestones.count { it.status == MilestoneStatus.READY }
                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        currentGeneratingAge = null,
                        completedCount = readyCount
                    )
                }
            }
        }
    }

    fun setTransitionStyle(style: MorphTransitionStyle) {
        _uiState.update { it.copy(transitionStyle = style, exportState = ExportState.Idle) }
    }

    fun setSpeedOption(speed: VideoSpeedOption) {
        _uiState.update { it.copy(speedOption = speed, exportState = ExportState.Idle) }
    }

    fun setShowAgeBadge(enabled: Boolean) {
        _uiState.update { it.copy(showAgeBadge = enabled, exportState = ExportState.Idle) }
    }

    fun setShowTimelineBar(enabled: Boolean) {
        _uiState.update { it.copy(showTimelineBar = enabled, exportState = ExportState.Idle) }
    }

    fun toggleMorphPlayback() {
        _uiState.update { it.copy(isMorphPlaying = !it.isMorphPlaying) }
    }

    fun setMorphProgress(progress: Float, pausePlayback: Boolean = false) {
        _uiState.update {
            it.copy(
                morphProgress = progress.coerceIn(0f, 1f),
                isMorphPlaying = if (pausePlayback) false else it.isMorphPlaying
            )
        }
    }

    fun exportAndDownloadVideo(context: Context) {
        val state = _uiState.value
        val frames = state.readyFrames
        if (frames.size < 2) {
            showNotice("Cần ít nhất 2 mốc tuổi hoàn thành để xuất video MP4.")
            return
        }
        if (state.exportState is ExportState.Exporting) return

        exportJob?.cancel()
        val appContext = context.applicationContext
        exportJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    exportState = ExportState.Exporting(progress = 0f, currentFrame = 0, totalFrames = 1)
                )
            }
            try {
                val result = videoExporter.exportVideo(
                    context = appContext,
                    frames = frames,
                    style = state.transitionStyle,
                    speedOption = state.speedOption,
                    showAgeBadge = state.showAgeBadge,
                    showTimelineBar = state.showTimelineBar
                ) { progress, current, total ->
                    _uiState.update { currentState ->
                        currentState.copy(
                            exportState = ExportState.Exporting(
                                progress = progress,
                                currentFrame = current,
                                totalFrames = total
                            )
                        )
                    }
                }
                _uiState.update {
                    it.copy(
                        exportState = ExportState.Success(
                            videoUri = result.uri,
                            displayName = result.displayName,
                            fileSizeKb = result.fileSizeKb,
                            durationSeconds = result.durationSeconds,
                            savedLocationLabel = result.savedLocationLabel
                        ),
                        noticeMessage = "Đã tải video MP4 thành công vào ${result.savedLocationLabel}!"
                    )
                }
            } catch (e: CancellationException) {
                _uiState.update { it.copy(exportState = ExportState.Idle) }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "MP4 export failed", e)
                _uiState.update {
                    it.copy(
                        exportState = ExportState.Error(
                            e.localizedMessage ?: "Không thể xuất video MP4 trên thiết bị này."
                        )
                    )
                }
            }
        }
    }

    private fun updateMilestone(age: Int, transform: (AgeMilestoneItem) -> AgeMilestoneItem) {
        _uiState.update { state ->
            state.copy(
                milestones = state.milestones.map { item ->
                    if (item.age == age) transform(item) else item
                }
            )
        }
    }
}
