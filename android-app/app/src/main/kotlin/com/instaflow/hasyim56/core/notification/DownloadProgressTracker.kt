package com.instaflow.hasyim56.core.notification

import kotlin.math.max
import kotlin.math.roundToLong

/**
 * Pure, thread-safe, bounded telemetry tracker computing real download speed (EMA),
 * rolling sparkline history (up to 18 samples), ETA, and elapsed duration from monotonic timestamps.
 * Never fabricates or simulates speed values.
 */
class DownloadProgressTracker(
    private val maxEntries: Int = 64,
    private val maxHistoryPoints: Int = 18,
    private val emaAlpha: Double = 0.35
) {
    private class JobStats(
        val startedAtMs: Long,
        var lastSampleAtMs: Long,
        var lastBytes: Long,
        var smoothedSpeedBytesPerSec: Double = 0.0,
        var totalBytes: Long = 0L,
        var metadata: NotificationJobMetadata,
        val history: ArrayDeque<Long> = ArrayDeque()
    )

    private val lock = Any()
    private val entries = LinkedHashMap<String, JobStats>(16, 0.75f, true)

    fun registerMetadata(metadata: NotificationJobMetadata, nowMs: Long = monotonicMillis()) {
        val key = metadata.jobId.trim()
        if (key.isEmpty()) return
        synchronized(lock) {
            val existing = entries[key]
            if (existing != null) {
                existing.metadata = existing.metadata.copy(
                    title = metadata.title.ifBlank { existing.metadata.title },
                    fileName = metadata.fileName.ifBlank { existing.metadata.fileName },
                    platformLabel = metadata.platformLabel ?: existing.metadata.platformLabel,
                    formatBadge = metadata.formatBadge ?: existing.metadata.formatBadge,
                    resolutionBadge = metadata.resolutionBadge ?: existing.metadata.resolutionBadge,
                    codecBadge = metadata.codecBadge ?: existing.metadata.codecBadge,
                    durationLabel = metadata.durationLabel ?: existing.metadata.durationLabel,
                    thumbnailUrl = metadata.thumbnailUrl ?: existing.metadata.thumbnailUrl,
                    totalBytes = if (metadata.totalBytes > 0L) metadata.totalBytes else existing.totalBytes
                )
                if (metadata.totalBytes > 0L) {
                    existing.totalBytes = metadata.totalBytes
                }
            } else {
                entries[key] = JobStats(
                    startedAtMs = nowMs,
                    lastSampleAtMs = nowMs,
                    lastBytes = metadata.bytesDownloaded.coerceAtLeast(0L),
                    totalBytes = metadata.totalBytes.coerceAtLeast(0L),
                    metadata = metadata
                )
                trimLocked()
            }
        }
    }

    fun recordSample(
        jobId: String,
        bytesDownloaded: Long,
        totalBytes: Long,
        nowMs: Long = monotonicMillis()
    ): NotificationJobMetadata {
        val key = jobId.trim()
        val safeBytes = bytesDownloaded.coerceAtLeast(0L)
        val safeTotal = totalBytes.coerceAtLeast(0L)
        synchronized(lock) {
            val stats = entries.getOrPut(key) {
                JobStats(
                    startedAtMs = nowMs,
                    lastSampleAtMs = nowMs,
                    lastBytes = safeBytes,
                    totalBytes = safeTotal,
                    metadata = NotificationJobMetadata(jobId = key, totalBytes = safeTotal)
                )
            }
            trimLocked()

            if (safeTotal > 0L) {
                stats.totalBytes = max(stats.totalBytes, safeTotal)
            }

            val dtMs = nowMs - stats.lastSampleAtMs
            val dBytes = safeBytes - stats.lastBytes
            if (dtMs >= 200L && dBytes > 0L) {
                val instantSpeed = (dBytes.toDouble() * 1000.0) / dtMs.toDouble()
                stats.smoothedSpeedBytesPerSec = if (stats.smoothedSpeedBytesPerSec <= 0.0) {
                    instantSpeed
                } else {
                    (emaAlpha * instantSpeed) + ((1.0 - emaAlpha) * stats.smoothedSpeedBytesPerSec)
                }
                stats.history.addLast(instantSpeed.roundToLong().coerceAtLeast(0L))
                while (stats.history.size > maxHistoryPoints) {
                    stats.history.removeFirst()
                }
                stats.lastSampleAtMs = nowMs
                stats.lastBytes = safeBytes
            } else if (safeBytes < stats.lastBytes) {
                // Stage reset (e.g., downloading -> saving to MediaStore)
                stats.lastSampleAtMs = nowMs
                stats.lastBytes = safeBytes
            } else if (dtMs >= 4_000L && dBytes == 0L && stats.smoothedSpeedBytesPerSec > 0.0) {
                // Decay gently when stream stalls so displayed speed remains honest
                stats.smoothedSpeedBytesPerSec *= 0.5
                stats.history.addLast(stats.smoothedSpeedBytesPerSec.roundToLong().coerceAtLeast(0L))
                while (stats.history.size > maxHistoryPoints) {
                    stats.history.removeFirst()
                }
                stats.lastSampleAtMs = nowMs
            }

            val speedLong = stats.smoothedSpeedBytesPerSec.roundToLong().coerceAtLeast(0L)
            val effectiveTotal = max(stats.totalBytes, safeBytes)
            val remaining = (effectiveTotal - safeBytes).coerceAtLeast(0L)
            val etaSec = if (speedLong > 0L && stats.totalBytes > 0L && remaining > 0L) {
                (remaining.toDouble() / stats.smoothedSpeedBytesPerSec).roundToLong().coerceAtLeast(1L)
            } else {
                -1L
            }
            val elapsedSec = ((nowMs - stats.startedAtMs).coerceAtLeast(0L) / 1000L)

            val reportedTotal = if (stats.totalBytes > 0L) max(stats.totalBytes, safeBytes) else 0L
            val updated = stats.metadata.copy(
                bytesDownloaded = safeBytes,
                totalBytes = reportedTotal,
                speedBytesPerSec = speedLong,
                speedHistory = stats.history.toList(),
                etaSeconds = etaSec,
                elapsedSeconds = elapsedSec
            )
            stats.metadata = updated
            return updated
        }
    }

    fun snapshot(jobId: String, nowMs: Long = monotonicMillis()): NotificationJobMetadata? {
        val key = jobId.trim()
        synchronized(lock) {
            val stats = entries[key] ?: return null
            val elapsedSec = ((nowMs - stats.startedAtMs).coerceAtLeast(0L) / 1000L)
            return stats.metadata.copy(elapsedSeconds = elapsedSec)
        }
    }

    fun remove(jobId: String) {
        val key = jobId.trim()
        synchronized(lock) {
            entries.remove(key)
        }
    }

    private fun trimLocked() {
        val iter = entries.iterator()
        while (entries.size > maxEntries && iter.hasNext()) {
            iter.next()
            iter.remove()
        }
    }

    private fun monotonicMillis(): Long = System.nanoTime() / 1_000_000L
}
