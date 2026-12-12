package com.example.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import com.example.model.AgeFrame
import com.example.model.MorphTransitionStyle
import com.example.model.VideoSpeedOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.roundToInt

private const val TAG = "MorphVideoExporter"
private const val VIDEO_WIDTH = 720
private const val VIDEO_HEIGHT = 720
private const val VIDEO_FPS = 24
private const val VIDEO_BITRATE = 4_500_000
private const val I_FRAME_INTERVAL = 1
private const val TIMEOUT_US = 25_000L

data class ExportedVideoResult(
    val uri: Uri,
    val displayName: String,
    val fileSizeKb: Long,
    val durationSeconds: Float,
    val savedLocationLabel: String
)

class MorphVideoExporter {

    suspend fun exportVideo(
        context: Context,
        frames: List<AgeFrame>,
        style: MorphTransitionStyle,
        speedOption: VideoSpeedOption,
        showAgeBadge: Boolean,
        showTimelineBar: Boolean,
        onProgress: (progress: Float, currentFrame: Int, totalFrames: Int) -> Unit
    ): ExportedVideoResult = withContext(Dispatchers.Default) {
        require(frames.size >= 2) { "Cần ít nhất 2 ảnh mốc tuổi để xuất video." }

        val durationSeconds = max(4.0f, (frames.size - 1) * speedOption.secondsPerTransition + 1.4f)
        val totalFrames = (durationSeconds * VIDEO_FPS).roundToInt().coerceAtLeast(VIDEO_FPS * 3)

        val cacheVideoDir = File(context.cacheDir, "videos").apply { mkdirs() }
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val displayName = "NetThoiGian_${frames.first().age}to${frames.last().age}_$timestamp.mp4"
        val tempOutputFile = File(cacheVideoDir, displayName)
        if (tempOutputFile.exists()) tempOutputFile.delete()

        encodeMp4(
            outputFile = tempOutputFile,
            frames = frames,
            totalFrames = totalFrames,
            style = style,
            showAgeBadge = showAgeBadge,
            showTimelineBar = showTimelineBar,
            onProgress = onProgress
        )

        val fileSizeKb = max(1L, tempOutputFile.length() / 1024L)
        val saved = saveToDeviceMovies(context, tempOutputFile, displayName)
        ExportedVideoResult(
            uri = saved.first,
            displayName = displayName,
            fileSizeKb = fileSizeKb,
            durationSeconds = durationSeconds,
            savedLocationLabel = saved.second
        )
    }

    private suspend fun encodeMp4(
        outputFile: File,
        frames: List<AgeFrame>,
        totalFrames: Int,
        style: MorphTransitionStyle,
        showAgeBadge: Boolean,
        showTimelineBar: Boolean,
        onProgress: (Float, Int, Int) -> Unit
    ) {
        val format = MediaFormat.createVideoFormat(
            MediaFormat.MIMETYPE_VIDEO_AVC,
            VIDEO_WIDTH,
            VIDEO_HEIGHT
        ).apply {
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
            )
            setInteger(MediaFormat.KEY_BIT_RATE, VIDEO_BITRATE)
            setInteger(MediaFormat.KEY_FRAME_RATE, VIDEO_FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, I_FRAME_INTERVAL)
        }

        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val renderer = MorphFrameRenderer()
        val frameBitmap = Bitmap.createBitmap(VIDEO_WIDTH, VIDEO_HEIGHT, Bitmap.Config.ARGB_8888)
        val frameCanvas = Canvas(frameBitmap)
        val argbPixels = IntArray(VIDEO_WIDTH * VIDEO_HEIGHT)

        var muxerStarted = false
        var videoTrackIndex = -1
        var encoderStarted = false

        try {
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()
            encoderStarted = true

            val bufferInfo = MediaCodec.BufferInfo()
            var inputFrameIndex = 0
            var inputDone = false
            var outputDone = false

            while (!outputDone) {
                coroutineContext.ensureActive()

                if (!inputDone) {
                    val inputIndex = encoder.dequeueInputBuffer(TIMEOUT_US)
                    if (inputIndex >= 0) {
                        if (inputFrameIndex >= totalFrames) {
                            encoder.queueInputBuffer(
                                inputIndex,
                                0,
                                0,
                                computePtsUs(inputFrameIndex),
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputDone = true
                        } else {
                            val progress = if (totalFrames <= 1) 1f else {
                                inputFrameIndex.toFloat() / (totalFrames - 1).toFloat()
                            }
                            renderer.drawFrame(
                                canvas = frameCanvas,
                                width = VIDEO_WIDTH,
                                height = VIDEO_HEIGHT,
                                frames = frames,
                                progress = progress,
                                style = style,
                                showAgeBadge = showAgeBadge,
                                showTimelineBar = showTimelineBar
                            )
                            frameBitmap.getPixels(
                                argbPixels,
                                0,
                                VIDEO_WIDTH,
                                0,
                                0,
                                VIDEO_WIDTH,
                                VIDEO_HEIGHT
                            )

                            val inputImage = encoder.getInputImage(inputIndex)
                            val bufferSize: Int
                            if (inputImage != null) {
                                fillYuv420Image(inputImage, argbPixels, VIDEO_WIDTH, VIDEO_HEIGHT)
                                bufferSize = VIDEO_WIDTH * VIDEO_HEIGHT * 3 / 2
                            } else {
                                val inputBuffer = encoder.getInputBuffer(inputIndex)
                                    ?: throw IllegalStateException("Không thể lấy bộ đệm mã hóa video.")
                                bufferSize = fillNv12ByteBuffer(
                                    inputBuffer,
                                    argbPixels,
                                    VIDEO_WIDTH,
                                    VIDEO_HEIGHT
                                )
                            }

                            encoder.queueInputBuffer(
                                inputIndex,
                                0,
                                bufferSize,
                                computePtsUs(inputFrameIndex),
                                0
                            )
                            inputFrameIndex++
                            onProgress(
                                (inputFrameIndex.toFloat() / totalFrames.toFloat()).coerceIn(0f, 0.96f),
                                inputFrameIndex,
                                totalFrames
                            )
                        }
                    }
                }

                // Drain available encoded samples
                var draining = true
                while (draining) {
                    val outputIndex = encoder.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
                    when {
                        outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            draining = false
                        }

                        outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (muxerStarted) {
                                throw IllegalStateException("MediaCodec output format changed twice.")
                            }
                            videoTrackIndex = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }

                        outputIndex >= 0 -> {
                            val encodedData = encoder.getOutputBuffer(outputIndex)
                            if (encodedData != null && bufferInfo.size > 0) {
                                val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                                if (!isConfig && muxerStarted) {
                                    encodedData.position(bufferInfo.offset)
                                    encodedData.limit(bufferInfo.offset + bufferInfo.size)
                                    muxer.writeSampleData(videoTrackIndex, encodedData, bufferInfo)
                                }
                            }
                            encoder.releaseOutputBuffer(outputIndex, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                                draining = false
                            }
                        }
                    }
                }
            }
            onProgress(1f, totalFrames, totalFrames)
        } catch (e: Exception) {
            Log.e(TAG, "Video encoding failed", e)
            throw e
        } finally {
            frameBitmap.recycle()
            try {
                if (encoderStarted) encoder.stop()
            } catch (_: Exception) {
            }
            try {
                encoder.release()
            } catch (_: Exception) {
            }
            try {
                if (muxerStarted) muxer.stop()
            } catch (_: Exception) {
            }
            try {
                muxer.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun computePtsUs(frameIndex: Int): Long {
        return frameIndex.toLong() * 1_000_000L / VIDEO_FPS.toLong()
    }

    /**
     * Populates a MediaCodec YUV_420_888 [Image] honoring each plane's exact rowStride and pixelStride,
     * supporting both planar (I420) and semi-planar (NV12/NV21) encoder hardware/software layouts.
     */
    private fun fillYuv420Image(image: Image, argb: IntArray, width: Int, height: Int) {
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer

        val yRowStride = yPlane.rowStride
        val yPixelStride = yPlane.pixelStride
        val uRowStride = uPlane.rowStride
        val uPixelStride = uPlane.pixelStride
        val vRowStride = vPlane.rowStride
        val vPixelStride = vPlane.pixelStride

        for (j in 0 until height) {
            val yRowOffset = j * yRowStride
            val uvRowOffsetU = (j shr 1) * uRowStride
            val uvRowOffsetV = (j shr 1) * vRowStride
            val pixelRowStart = j * width

            for (i in 0 until width) {
                val color = argb[pixelRowStart + i]
                val r = (color shr 16) and 0xFF
                val g = (color shr 8) and 0xFF
                val b = color and 0xFF

                val y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                yBuf.put(yRowOffset + i * yPixelStride, y.coerceIn(0, 255).toByte())

                if ((j and 1) == 0 && (i and 1) == 0) {
                    val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    val uvCol = i shr 1
                    uBuf.put(uvRowOffsetU + uvCol * uPixelStride, u.coerceIn(0, 255).toByte())
                    vBuf.put(uvRowOffsetV + uvCol * vPixelStride, v.coerceIn(0, 255).toByte())
                }
            }
        }
    }

    private fun fillNv12ByteBuffer(
        buffer: java.nio.ByteBuffer,
        argb: IntArray,
        width: Int,
        height: Int
    ): Int {
        buffer.clear()
        val ySize = width * height
        val out = ByteArray(ySize + ySize / 2)
        var yIndex = 0
        var uvIndex = ySize

        for (j in 0 until height) {
            val rowStart = j * width
            for (i in 0 until width) {
                val color = argb[rowStart + i]
                val r = (color shr 16) and 0xFF
                val g = (color shr 8) and 0xFF
                val b = color and 0xFF

                val y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                out[yIndex++] = y.coerceIn(0, 255).toByte()

                if ((j and 1) == 0 && (i and 1) == 0) {
                    val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    out[uvIndex++] = u.coerceIn(0, 255).toByte()
                    out[uvIndex++] = v.coerceIn(0, 255).toByte()
                }
            }
        }
        buffer.put(out)
        return out.size
    }

    /**
     * Saves the encoded MP4 into the device's Movies/NetThoiGian gallery via MediaStore
     * without requiring legacy storage permissions (Play Policy compliant).
     */
    private suspend fun saveToDeviceMovies(
        context: Context,
        tempFile: File,
        displayName: String
    ): Pair<Uri, String> = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val relativePath = "${Environment.DIRECTORY_MOVIES}/NetThoiGian"
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, relativePath)
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val insertedUri = resolver.insert(collection, values)
                ?: throw IllegalStateException("Không thể tạo tệp video trong thư viện Movies.")

            try {
                resolver.openOutputStream(insertedUri)?.use { out ->
                    FileInputStream(tempFile).use { input ->
                        input.copyTo(out)
                    }
                } ?: throw IllegalStateException("Không thể ghi dữ liệu video MP4.")

                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(insertedUri, values, null, null)
            } catch (e: Exception) {
                resolver.delete(insertedUri, null, null)
                throw e
            } finally {
                tempFile.delete()
            }
            insertedUri to "Thư viện / Movies / NetThoiGian"
        } else {
            val moviesDir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
                ?: File(context.cacheDir, "videos").apply { mkdirs() }
            val destFile = File(moviesDir, displayName)
            FileInputStream(tempFile).use { input ->
                FileOutputStream(destFile).use { out ->
                    input.copyTo(out)
                }
            }
            tempFile.delete()
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                destFile
            )
            uri to "Movies / $displayName"
        }
    }
}
