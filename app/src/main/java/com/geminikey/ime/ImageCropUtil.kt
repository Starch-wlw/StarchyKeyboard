package com.geminikey.ime

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.util.Base64
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class AttachedImage(
    val jpegBase64: String,
    val mimeType: String = "image/jpeg",
    val thumbnail: Bitmap,
    val width: Int,
    val height: Int
)

enum class CropAction {
    AUTO_ANSWER,
    EXTRACT_TEXT,
    ATTACH_ONLY
}

object ImageCropUtil {

    const val AUTO_ANSWER_PROMPT =
        "Read the highlighted image carefully and answer or solve whatever question, problem, or task is shown. " +
            "Reply in the same language as the image. " +
            "Show clear, brief steps and the final answer. " +
            "If the image contains no question or problem, briefly explain or transcribe the text cleanly. " +
            "IMPORTANT: Reply in clean plain text only. NEVER use LaTeX or Markdown symbols " +
            "(no $, $$, \\frac, \\times, **, *, #, or backticks). " +
            "Write math using normal readable symbols like /, ×, ÷, =, ², ³, √, and parentheses."

    const val EXTRACT_TEXT_PROMPT =
        "Extract and transcribe all text inside this cropped image accurately. " +
            "Preserve line breaks and formatting. Output ONLY the extracted plain text " +
            "with no LaTeX or Markdown symbols (no $, \\frac, **, *, #, or code fences)."

    private const val MIN_CROP_PX = 12
    private const val MAX_ENCODED_SIDE = 1600
    private const val THUMB_SIDE = 96

    fun cropAndEncode(source: Bitmap, cropRectInBitmap: Rect): AttachedImage? {
        val left = cropRectInBitmap.left.coerceIn(0, source.width)
        val top = cropRectInBitmap.top.coerceIn(0, source.height)
        val right = cropRectInBitmap.right.coerceIn(left, source.width)
        val bottom = cropRectInBitmap.bottom.coerceIn(top, source.height)

        val cropW = right - left
        val cropH = bottom - top
        if (cropW < MIN_CROP_PX || cropH < MIN_CROP_PX) return null

        val rawCrop = Bitmap.createBitmap(source, left, top, cropW, cropH)
        val maxSide = max(cropW, cropH)
        val scaledCrop = if (maxSide > MAX_ENCODED_SIDE) {
            val scale = MAX_ENCODED_SIDE / maxSide.toFloat()
            val targetW = max(1, (cropW * scale).roundToInt())
            val targetH = max(1, (cropH * scale).roundToInt())
            Bitmap.createScaledBitmap(rawCrop, targetW, targetH, true).also {
                if (it !== rawCrop) rawCrop.recycle()
            }
        } else {
            rawCrop
        }

        val finalW = scaledCrop.width
        val finalH = scaledCrop.height

        val bytes = ByteArrayOutputStream().use { out ->
            scaledCrop.compress(Bitmap.CompressFormat.JPEG, 88, out)
            out.toByteArray()
        }
        val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)

        val thumbScale = min(1f, THUMB_SIDE / max(finalW, finalH).toFloat())
        val thumbW = max(1, (finalW * thumbScale).roundToInt())
        val thumbH = max(1, (finalH * thumbScale).roundToInt())
        val thumb = Bitmap.createScaledBitmap(scaledCrop, thumbW, thumbH, true)
        if (thumb !== scaledCrop) {
            scaledCrop.recycle()
        }

        return AttachedImage(
            jpegBase64 = base64,
            mimeType = "image/jpeg",
            thumbnail = thumb,
            width = finalW,
            height = finalH
        )
    }

    fun decodeUriSafely(context: Context, uri: Uri, maxDim: Int = 2048): Bitmap? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val maxSide = max(info.size.width, info.size.height)
                    if (maxSide > maxDim) {
                        val scale = maxDim / maxSide.toFloat()
                        decoder.setTargetSize(
                            max(1, (info.size.width * scale).roundToInt()),
                            max(1, (info.size.height * scale).roundToInt())
                        )
                    }
                }
            } else {
                val boundsOpts = BitmapFactory.Options().apply {
                    inJustDecodeBounds = true
                }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, boundsOpts)
                }
                val rawMax = max(boundsOpts.outWidth, boundsOpts.outHeight)
                var sampleSize = 1
                while (rawMax / sampleSize > maxDim) {
                    sampleSize *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, decodeOpts)
                }
            }
        } catch (_: Exception) {
            null
        }
    }
}
