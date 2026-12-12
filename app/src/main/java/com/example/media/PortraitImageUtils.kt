package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.min

object PortraitImageUtils {

    fun createTempCameraUri(context: Context): Uri {
        val cameraDir = File(context.cacheDir, "camera").apply { mkdirs() }
        val photoFile = File(cameraDir, "portrait_${System.currentTimeMillis()}.jpg")
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            photoFile
        )
    }

    /**
     * Loads an image URI with EXIF orientation correction, crops cleanly to a 1:1 square
     * favoring the upper-center portrait region, and scales to [targetSize]x[targetSize]
     * so all generated age frames maintain consistent framing and compact payload size.
     */
    suspend fun loadAndPreparePortrait(
        context: Context,
        uri: Uri,
        targetSize: Int = 1024
    ): Bitmap = withContext(Dispatchers.IO) {
        val orientation = readExifOrientation(context, uri)

        val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOptions)
        }
        require(boundsOptions.outWidth > 0 && boundsOptions.outHeight > 0) {
            "Không thể đọc dữ liệu hình ảnh đã chọn."
        }

        val sampleSize = calculateInSampleSize(
            width = boundsOptions.outWidth,
            height = boundsOptions.outHeight,
            reqSize = targetSize
        )

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val rawBitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOptions)
        } ?: throw IllegalStateException("Không thể giải mã hình ảnh đã chọn.")

        val oriented = applyExifOrientation(rawBitmap, orientation)
        if (oriented !== rawBitmap) {
            rawBitmap.recycle()
        }

        val square = cropPortraitSquare(oriented)
        if (square !== oriented) {
            oriented.recycle()
        }

        val scaled = if (square.width != targetSize || square.height != targetSize) {
            Bitmap.createScaledBitmap(square, targetSize, targetSize, true).also {
                if (it !== square) square.recycle()
            }
        } else {
            square
        }
        scaled
    }

    private fun readExifOrientation(context: Context, uri: Uri): Int {
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun cropPortraitSquare(bitmap: Bitmap): Bitmap {
        val size = min(bitmap.width, bitmap.height)
        val left = (bitmap.width - size) / 2
        // For tall portraits, bias crop slightly upward (30% from top) to preserve head and eyes.
        val top = if (bitmap.height > bitmap.width) {
            ((bitmap.height - size) * 0.30f).toInt().coerceIn(0, bitmap.height - size)
        } else {
            (bitmap.height - size) / 2
        }
        return Bitmap.createBitmap(bitmap, left, top, size, size)
    }

    private fun calculateInSampleSize(width: Int, height: Int, reqSize: Int): Int {
        var inSampleSize = 1
        val minDim = min(width, height)
        while (minDim / (inSampleSize * 2) >= reqSize) {
            inSampleSize *= 2
        }
        return inSampleSize
    }
}
