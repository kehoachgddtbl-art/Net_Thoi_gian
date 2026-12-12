package com.example.model

import android.graphics.Bitmap
import android.net.Uri

enum class StudioTab(val title: String) {
    PORTRAIT("Chân dung"),
    MILESTONES("Mốc tuổi"),
    MORPH_VIDEO("Biến đổi & Video")
}

enum class MilestoneStatus {
    PENDING,
    GENERATING,
    READY,
    ERROR
}

data class AgeMilestoneItem(
    val age: Int,
    val status: MilestoneStatus = MilestoneStatus.PENDING,
    val bitmap: Bitmap? = null,
    val errorMessage: String? = null
) {
    val stageLabel: String
        get() = ageStageLabel(age)
}

enum class AgePreset(
    val id: String,
    val title: String,
    val subtitle: String,
    val ages: List<Int>
) {
    QUICK_FOUR(
        id = "quick_4",
        title = "Trẻ đến Già (4 mốc)",
        subtitle = "15 • 30 • 55 • 75 tuổi",
        ages = listOf(15, 30, 55, 75)
    ),
    LIFE_JOURNEY(
        id = "life_6",
        title = "Hành trình cuộc đời (6 mốc)",
        subtitle = "10 • 20 • 35 • 50 • 65 • 80 tuổi",
        ages = listOf(10, 20, 35, 50, 65, 80)
    ),
    GOLDEN_YEARS(
        id = "golden_5",
        title = "Thanh xuân đến Bạc đầu (5 mốc)",
        subtitle = "18 • 32 • 48 • 64 • 82 tuổi",
        ages = listOf(18, 32, 48, 64, 82)
    )
}

enum class MorphTransitionStyle(
    val title: String,
    val subtitle: String
) {
    SMOOTH_DISSOLVE(
        title = "Hòa tan mượt",
        subtitle = "Chồng lớp êm dịu với chuyển động nhẹ"
    ),
    TIME_ZOOM(
        title = "Thu phóng thời gian",
        subtitle = "Hiệu ứng tiến sâu qua từng năm tháng"
    ),
    CINEMA_GHOST(
        title = "Chồng lớp điện ảnh",
        subtitle = "Ánh vàng cổ điển & mờ viền phòng tối"
    )
}

enum class VideoSpeedOption(
    val label: String,
    val secondsPerTransition: Float
) {
    FAST("Nhanh", 1.5f),
    BALANCED("Chuẩn", 2.2f),
    CINEMATIC("Chậm điện ảnh", 3.2f)
}

sealed interface ExportState {
    data object Idle : ExportState
    data class Exporting(
        val progress: Float,
        val currentFrame: Int,
        val totalFrames: Int
    ) : ExportState
    data class Success(
        val videoUri: Uri,
        val displayName: String,
        val fileSizeKb: Long,
        val durationSeconds: Float,
        val savedLocationLabel: String
    ) : ExportState
    data class Error(val message: String) : ExportState
}

data class AgeFrame(
    val age: Int,
    val bitmap: Bitmap
)

fun ageStageLabel(age: Int): String = when {
    age <= 12 -> "Tuổi thơ"
    age <= 19 -> "Thiếu niên"
    age <= 32 -> "Thanh xuân"
    age <= 48 -> "Trưởng thành"
    age <= 64 -> "Trung niên"
    else -> "Tuổi vàng"
}

val AVAILABLE_AGE_CHIPS: List<Int> = listOf(5, 10, 15, 20, 30, 40, 50, 60, 70, 80, 90)
