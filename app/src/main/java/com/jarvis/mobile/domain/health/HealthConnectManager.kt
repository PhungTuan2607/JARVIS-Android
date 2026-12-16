package com.jarvis.mobile.domain.health

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Duration
import java.time.Instant

data class HealthSummary(
    val steps: Long? = null,
    val avgHeartRate: Double? = null,
    val sleepDuration: Duration? = null,
    val lastUpdated: Long = System.currentTimeMillis()
) {
    val sleepDurationMinutes: Long?
        get() = sleepDuration?.toMinutes()

    val sleepDurationFormatted: String?
        get() {
            val totalMins = sleepDurationMinutes ?: return null
            val hours = totalMins / 60
            val mins = totalMins % 60
            return if (hours > 0) "${hours}h${mins}m" else "${mins}m"
        }
}

class HealthConnectUnavailableException(message: String = "Health Connect không khả dụng trên thiết bị này.") : Exception(message)
class HealthPermissionMissingException(message: String = "Chưa cấp quyền truy cập Health Connect.") : Exception(message)

class HealthConnectManager(private val context: Context) {

    companion object {
        private const val TAG = "HealthConnectManager"
    }

    fun isAvailable(): Boolean {
        return try {
            HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE
        } catch (e: Exception) {
            Log.e(TAG, "Error checking Health Connect availability", e)
            false
        }
    }

    fun getRequiredPermissions(): Set<String> {
        return setOf(
            HealthPermission.getReadPermission(StepsRecord::class),
            HealthPermission.getReadPermission(HeartRateRecord::class),
            HealthPermission.getReadPermission(SleepSessionRecord::class)
        )
    }

    suspend fun hasPermissions(): Boolean {
        if (!isAvailable()) return false
        return try {
            val client = HealthConnectClient.getOrCreate(context)
            val granted = client.permissionController.getGrantedPermissions()
            granted.containsAll(getRequiredPermissions())
        } catch (e: Exception) {
            Log.e(TAG, "Error checking Health Connect permissions", e)
            false
        }
    }

    suspend fun readStepsLast24h(): Long? {
        if (!isAvailable()) throw HealthConnectUnavailableException()
        if (!hasPermissions()) throw HealthPermissionMissingException()

        return try {
            val client = HealthConnectClient.getOrCreate(context)
            val now = Instant.now()
            val start = now.minus(Duration.ofHours(24))
            val request = ReadRecordsRequest(
                recordType = StepsRecord::class,
                timeRangeFilter = TimeRangeFilter.between(start, now)
            )
            val response = client.readRecords(request)
            response.records.sumOf { it.count }
        } catch (e: HealthConnectUnavailableException) {
            throw e
        } catch (e: HealthPermissionMissingException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Error reading steps from Health Connect", e)
            null
        }
    }

    suspend fun readAvgHeartRateLast24h(): Double? {
        if (!isAvailable()) throw HealthConnectUnavailableException()
        if (!hasPermissions()) throw HealthPermissionMissingException()

        return try {
            val client = HealthConnectClient.getOrCreate(context)
            val now = Instant.now()
            val start = now.minus(Duration.ofHours(24))
            val request = ReadRecordsRequest(
                recordType = HeartRateRecord::class,
                timeRangeFilter = TimeRangeFilter.between(start, now)
            )
            val response = client.readRecords(request)
            val allSamples = response.records.flatMap { it.samples.map { sample -> sample.beatsPerMinute } }
            if (allSamples.isEmpty()) {
                null
            } else {
                allSamples.average()
            }
        } catch (e: HealthConnectUnavailableException) {
            throw e
        } catch (e: HealthPermissionMissingException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Error reading heart rate from Health Connect", e)
            null
        }
    }

    suspend fun readSleepLast24h(): Duration? {
        if (!isAvailable()) throw HealthConnectUnavailableException()
        if (!hasPermissions()) throw HealthPermissionMissingException()

        return try {
            val client = HealthConnectClient.getOrCreate(context)
            val now = Instant.now()
            val start = now.minus(Duration.ofHours(24))
            val request = ReadRecordsRequest(
                recordType = SleepSessionRecord::class,
                timeRangeFilter = TimeRangeFilter.between(start, now)
            )
            val response = client.readRecords(request)
            val totalSeconds = response.records.sumOf { Duration.between(it.startTime, it.endTime).seconds }
            if (totalSeconds <= 0) null else Duration.ofSeconds(totalSeconds)
        } catch (e: HealthConnectUnavailableException) {
            throw e
        } catch (e: HealthPermissionMissingException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Error reading sleep duration from Health Connect", e)
            null
        }
    }

    suspend fun readHealthSummary(): HealthSummary {
        if (!isAvailable()) throw HealthConnectUnavailableException()
        if (!hasPermissions()) throw HealthPermissionMissingException()

        val steps = runCatching { readStepsLast24h() }.getOrNull()
        val avgHeartRate = runCatching { readAvgHeartRateLast24h() }.getOrNull()
        val sleepDuration = runCatching { readSleepLast24h() }.getOrNull()

        return HealthSummary(
            steps = steps,
            avgHeartRate = avgHeartRate,
            sleepDuration = sleepDuration,
            lastUpdated = System.currentTimeMillis()
        )
    }
}
