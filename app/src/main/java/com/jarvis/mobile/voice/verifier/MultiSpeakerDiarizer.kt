package com.jarvis.mobile.voice.verifier

import kotlin.math.sqrt

data class DiarizationMatch(
    val speakerLabel: String,
    val ownerId: Int? = null,
    val isOwner: Boolean = false,
    val similarity: Float = 0f,
    val isNewGuest: Boolean = false
)

/**
 * Lightweight session-scoped multi-speaker diarizer built on top of existing
 * ECAPA/CAM++ speaker embeddings.
 *
 * Matches enrolled owners (ownerId = 1, 2) first; unknown voices are clustered
 * transiently into GUEST_1, GUEST_2, ... with running centroid updates.
 */
class MultiSpeakerDiarizer(
    private val ownerThreshold: Float = 0.62f,
    private val guestThreshold: Float = 0.58f,
    private val maxGuests: Int = 8
) {
    private data class GuestCluster(
        val label: String,
        var centroid: FloatArray,
        var count: Int
    )

    private val ownerEmbeddings = LinkedHashMap<Int, FloatArray>()
    private val guestClusters = mutableListOf<GuestCluster>()

    @Synchronized
    fun registerOwner(ownerId: Int, embedding: FloatArray) {
        if (embedding.isEmpty()) return
        ownerEmbeddings[ownerId] = l2Normalize(embedding)
    }

    @Synchronized
    fun clearOwners() {
        ownerEmbeddings.clear()
    }

    @Synchronized
    fun resetSession() {
        guestClusters.clear()
    }

    @Synchronized
    fun identify(embedding: FloatArray): DiarizationMatch {
        if (embedding.isEmpty()) {
            return DiarizationMatch(speakerLabel = "UNKNOWN", isOwner = false, similarity = 0f)
        }
        val norm = l2Normalize(embedding)

        // 1. Check enrolled owners first
        var bestOwnerId: Int? = null
        var bestOwnerSim = -1f
        for ((ownerId, ownerVec) in ownerEmbeddings) {
            val sim = cosineSimilarity(norm, ownerVec)
            if (sim > bestOwnerSim) {
                bestOwnerSim = sim
                bestOwnerId = ownerId
            }
        }
        if (bestOwnerId != null && bestOwnerSim >= ownerThreshold) {
            return DiarizationMatch(
                speakerLabel = "OWNER_$bestOwnerId",
                ownerId = bestOwnerId,
                isOwner = true,
                similarity = bestOwnerSim,
                isNewGuest = false
            )
        }

        // 2. Check existing guest clusters
        var bestGuest: GuestCluster? = null
        var bestGuestSim = -1f
        for (cluster in guestClusters) {
            val sim = cosineSimilarity(norm, cluster.centroid)
            if (sim > bestGuestSim) {
                bestGuestSim = sim
                bestGuest = cluster
            }
        }
        if (bestGuest != null && bestGuestSim >= guestThreshold) {
            updateCentroid(bestGuest, norm)
            return DiarizationMatch(
                speakerLabel = bestGuest.label,
                ownerId = null,
                isOwner = false,
                similarity = bestGuestSim,
                isNewGuest = false
            )
        }

        // 3. Create new guest cluster if within cap
        if (guestClusters.size < maxGuests) {
            val label = "GUEST_${guestClusters.size + 1}"
            guestClusters.add(GuestCluster(label = label, centroid = norm.copyOf(), count = 1))
            return DiarizationMatch(
                speakerLabel = label,
                ownerId = null,
                isOwner = false,
                similarity = 1f,
                isNewGuest = true
            )
        }

        // 4. Fallback to closest guest cluster when cap reached
        val fallback = bestGuest
        return DiarizationMatch(
            speakerLabel = fallback?.label ?: "GUEST_OVERFLOW",
            ownerId = null,
            isOwner = false,
            similarity = bestGuestSim.coerceAtLeast(0f),
            isNewGuest = false
        )
    }

    @Synchronized
    fun activeGuestCount(): Int = guestClusters.size

    private fun updateCentroid(cluster: GuestCluster, sample: FloatArray) {
        if (cluster.centroid.size != sample.size) return
        val newCount = cluster.count + 1
        val alpha = 1f / newCount
        val updated = FloatArray(cluster.centroid.size) { i ->
            cluster.centroid[i] * (1f - alpha) + sample[i] * alpha
        }
        cluster.centroid = l2Normalize(updated)
        cluster.count = newCount
    }

    companion object {
        fun l2Normalize(vec: FloatArray): FloatArray {
            if (vec.isEmpty()) return vec
            var sumSq = 0f
            for (v in vec) sumSq += v * v
            val norm = sqrt(sumSq)
            if (norm <= 1e-8f) return vec.copyOf()
            return FloatArray(vec.size) { vec[it] / norm }
        }

        fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
            if (a.isEmpty() || b.isEmpty() || a.size != b.size) return 0f
            var dot = 0f
            var normA = 0f
            var normB = 0f
            for (i in a.indices) {
                dot += a[i] * b[i]
                normA += a[i] * a[i]
                normB += b[i] * b[i]
            }
            val denom = sqrt(normA) * sqrt(normB)
            return if (denom <= 1e-8f) 0f else dot / denom
        }
    }
}
