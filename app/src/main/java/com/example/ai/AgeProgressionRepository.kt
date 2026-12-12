package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

private const val TAG = "AgeProgressionRepo"
private const val IMAGE_GEN_TIMEOUT_MS = 60_000L

class AgeProgressionRepository {

    // Zero-configuration baseline (default 1:1 square at 1K resolution) keeps every age portrait
    // consistently framed for smooth stacked morph transitions across SDK versions.
    private val imageModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-nano-banana-2.1",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
            }
        )
    }

    suspend fun generateAgedPortrait(
        sourceBitmap: Bitmap,
        targetAge: Int
    ): Bitmap {
        val promptText = buildAgePrompt(targetAge)
        return try {
            val generated = withTimeout(IMAGE_GEN_TIMEOUT_MS) {
                val response = imageModel.generateContent(
                    content {
                        image(sourceBitmap)
                        text(promptText)
                    }
                )
                response.candidates
                    .firstOrNull()
                    ?.content
                    ?.parts
                    ?.filterIsInstance<ImagePart>()
                    ?.firstOrNull()
                    ?.image
            }
            generated ?: throw IllegalStateException(
                "Mô hình AI không trả về hình ảnh cho mốc $targetAge tuổi. Vui lòng thử lại."
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Timed out generating age $targetAge portrait", e)
            throw IllegalStateException(
                "Quá thời gian chờ (60 giây) khi tạo mốc $targetAge tuổi. Vui lòng thử lại."
            )
        } catch (e: QuotaExceededException) {
            Log.e(TAG, "Quota exceeded generating age $targetAge portrait", e)
            throw IllegalStateException(
                "Đã vượt giới hạn lượt gọi AI tạm thời. Vui lòng thử lại sau ít phút hoặc kiểm tra gói Firebase Blaze."
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed generating age $targetAge portrait", e)
            throw IllegalStateException(
                e.localizedMessage ?: "Không thể tạo ảnh mốc $targetAge tuổi. Vui lòng thử lại."
            )
        }
    }

    private fun buildAgePrompt(targetAge: Int): String {
        val ageDetails = when {
            targetAge <= 8 ->
                "a young child aged $targetAge years old: softer rounded cheeks, smooth clear youthful skin, bright expressive eyes, natural childhood proportions while remaining unmistakably the exact same person"
            targetAge <= 14 ->
                "a pre-teen child aged $targetAge years old: smooth fresh skin, youthful facial fullness, natural hair, unmistakably the exact same individual"
            targetAge <= 20 ->
                "a late teenager / young adult aged $targetAge years old: clear smooth skin, fresh youthful vitality, defined eyebrows, natural full hair"
            targetAge <= 32 ->
                "a young adult aged $targetAge years old: refined adult facial structure, healthy skin with natural texture, full hair, confident serene expression"
            targetAge <= 45 ->
                "an adult aged $targetAge years old: mature facial definition, subtle fine expression lines around eyes and smile, realistic skin pores and slight maturity in cheekbones"
            targetAge <= 58 ->
                "a middle-aged person aged $targetAge years old: natural laugh lines, deeper nasolabial folds, light silver or salt-and-pepper strands in hair and temples, realistic mature skin texture and neck lines"
            targetAge <= 72 ->
                "a senior aged $targetAge years old: dignified wrinkles around eyes, forehead, and cheeks, predominantly gray or silver hair, slightly softer jawline and eyelids, warm wise expression"
            else ->
                "an elderly person aged $targetAge years old: deep natural age wrinkles across forehead, cheeks, and around eyes, silver-white thinning hair, gentle age spots and authentic elderly skin texture, warm serene eyes"
        }

        return """
            Create a photorealistic studio portrait transforming the exact person in this reference photo to look naturally like $ageDetails.
            STRICT ALIGNMENT AND IDENTITY RULES:
            - Preserve the person's exact identity, ethnicity, eye color, nose shape, mouth shape, ear placement, and gentle front-facing gaze.
            - Keep the EXACT same head size, centered head-and-shoulders framing, eye vertical position, and forward-facing camera angle as the reference image so consecutive age portraits align seamlessly when stacked in a timelapse morph.
            - Use soft, flattering, consistent warm-neutral studio portrait lighting and a clean, softly blurred warm charcoal-neutral studio background.
            - Keep clothing simple and timeless around the collar/shoulders, appropriate for age $targetAge.
            - Ultra-sharp natural DSLR portrait photography, realistic skin texture, no text, no numbers, no borders, no watermarks.
        """.trimIndent()
    }
}
