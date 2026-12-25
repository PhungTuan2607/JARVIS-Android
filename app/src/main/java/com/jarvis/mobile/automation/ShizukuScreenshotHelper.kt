package com.jarvis.mobile.automation

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log
import java.io.ByteArrayOutputStream

/**
 * Shizuku Screenshot Helper for visual UI observation.
 * Captures screen via `screencap -p`, checks security deny-list & FLAG_SECURE blackouts,
 * and cleans up temporary files safely.
 */
object ShizukuScreenshotHelper {
    private const val TAG = "ShizukuScreenshot"
    private const val TEMP_SCREEN_PATH = "/data/local/tmp/jarvis_screen.png"

    internal fun isVisiblePixel(pixel: Int): Boolean {
        val alpha = (pixel ushr 24) and 0xFF
        if (alpha < 8) return false
        val red = (pixel ushr 16) and 0xFF
        val green = (pixel ushr 8) and 0xFF
        val blue = pixel and 0xFF
        val luminance = (77 * red + 150 * green + 29 * blue) ushr 8
        return luminance > 8
    }

    private fun hasVisiblePixels(imageBytes: ByteArray): Boolean {
        val bitmap = try {
            BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
        } catch (_: Exception) {
            null
        } ?: return false
        return try {
            val width = bitmap.width
            val height = bitmap.height
            if (width <= 0 || height <= 0) return false
            val stepX = maxOf(1, width / 24)
            val stepY = maxOf(1, height / 24)
            var sampled = 0
            var visible = 0
            var y = 0
            while (y < height) {
                var x = 0
                while (x < width) {
                    sampled++
                    if (isVisiblePixel(bitmap.getPixel(x, y))) visible++
                    x += stepX
                }
                y += stepY
            }
            sampled > 0 && visible >= maxOf(3, sampled / 100)
        } finally {
            runCatching { bitmap.recycle() }
        }
    }

    /**
     * Captures screenshot via Shizuku shell, decodes base64, checks FLAG_SECURE blackout,
     * and deletes temporary PNG file immediately.
     * Returns Base64 PNG string or null if app is denied, FLAG_SECURE protected, or empty.
     */
    suspend fun captureScreenshot(currentPackage: String): String? {
        if (AutomationSecurity.isPackageDenied(currentPackage)) {
            Log.w(TAG, "Screenshot skipped: Package '$currentPackage' is in deny-list")
            return null
        }

        if (!ShizukuManager.hasPermission()) {
            Log.w(TAG, "Screenshot skipped: Shizuku permission not available")
            return null
        }

        return try {
            val cmd = "screencap -p $TEMP_SCREEN_PATH && base64 $TEMP_SCREEN_PATH; rm -f $TEMP_SCREEN_PATH"
            val result = ShizukuManager.execShell(cmd)

            if (!result.isSuccess || result.output.isBlank()) {
                Log.w(TAG, "Screencap failed or output empty (exitCode=${result.exitCode}): ${result.error}")
                ShizukuManager.execShell("rm -f $TEMP_SCREEN_PATH")
                return null
            }

            val cleanBase64 = result.output.replace("\\s+".toRegex(), "")
            if (cleanBase64.length < 100) {
                Log.w(TAG, "Screencap output too short (possible FLAG_SECURE or blank)")
                return null
            }

            val imageBytes = try {
                Base64.decode(cleanBase64, Base64.DEFAULT)
            } catch (e: Exception) {
                null
            }

            if (imageBytes == null || imageBytes.size < 500) {
                Log.w(TAG, "Decoded image bytes too small (${imageBytes?.size ?: 0} bytes), FLAG_SECURE / blank image")
                return null
            }

            // Decode the PNG and check actual sampled pixels. Inspecting compressed bytes is
            // meaningless for FLAG_SECURE: even an all-black PNG has non-zero headers/CRC.
            if (!hasVisiblePixels(imageBytes)) {
                Log.w(TAG, "Screenshot appears to be solid black / FLAG_SECURE protected")
                return null
            }

            // Downscale and compress to JPEG quality 65 to reduce RAM & IPC payload
            val compressedBase64 = try {
                val originalBitmap = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
                if (originalBitmap != null) {
                    val scale = if (originalBitmap.width > 1080 || originalBitmap.height > 1080) 0.5f else 1.0f
                    val targetW = (originalBitmap.width * scale).toInt().coerceAtLeast(1)
                    val targetH = (originalBitmap.height * scale).toInt().coerceAtLeast(1)
                    val scaledBitmap = if (scale < 1.0f) {
                        Bitmap.createScaledBitmap(originalBitmap, targetW, targetH, true)
                    } else {
                        originalBitmap
                    }
                    val outputStream = ByteArrayOutputStream()
                    scaledBitmap.compress(Bitmap.CompressFormat.JPEG, 65, outputStream)
                    if (scaledBitmap != originalBitmap) scaledBitmap.recycle()
                    originalBitmap.recycle()
                    val jpegBytes = outputStream.toByteArray()
                    Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
                } else {
                    cleanBase64
                }
            } catch (e: Exception) {
                Log.w(TAG, "Could not compress screenshot, using original base64: ${e.message}")
                cleanBase64
            }

            Log.i(TAG, "Screenshot captured & compressed successfully for $currentPackage (${compressedBase64.length} chars)")
            compressedBase64
        } catch (e: Exception) {
            Log.e(TAG, "Exception during Shizuku screenshot capture: ${e.message}", e)
            ShizukuManager.execShell("rm -f $TEMP_SCREEN_PATH")
            null
        }
    }
}
