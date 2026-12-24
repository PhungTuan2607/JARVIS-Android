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

            // Check for solid black pixels (FLAG_SECURE protection on Android renders all zero bytes)
            var nonZeroCount = 0
            val checkStep = maxOf(1, imageBytes.size / 1000)
            for (i in 0 until imageBytes.size step checkStep) {
                if (imageBytes[i].toInt() != 0) {
                    nonZeroCount++
                }
            }
            if (nonZeroCount < 10) {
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
