package com.jarvis.mobile.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceEmbeddingStoreTest {

    @Test
    fun selectsBestMatchingOwnerBetweenId1AndId2() {
        val owner1 = FaceTemplate(
            ownerId = 1,
            label = "Owner A",
            embedding = floatArrayOf(1f, 0f, 0f, 0f),
            backend = FaceEmbeddingStore.BACKEND_ONNX,
            dimension = 4
        )
        val owner2 = FaceTemplate(
            ownerId = 2,
            label = "Owner B",
            embedding = floatArrayOf(0f, 1f, 0f, 0f),
            backend = FaceEmbeddingStore.BACKEND_ONNX,
            dimension = 4
        )

        val match = FaceEmbeddingStore.findBestMatch(
            templates = listOf(owner1, owner2),
            queryEmbedding = floatArrayOf(0.1f, 0.99f, 0f, 0f),
            queryBackend = FaceEmbeddingStore.BACKEND_ONNX
        )

        assertNotNull(match)
        assertEquals(2, match!!.ownerId)
        assertEquals("Owner B", match.label)
        assertTrue(match.score >= match.threshold)
        assertEquals(FaceEmbeddingStore.ONNX_MATCH_THRESHOLD, match.threshold, 0.0001f)
    }

    @Test
    fun ignoresTemplatesFromDifferentBackendOrDimension() {
        val legacy = FaceTemplate(
            ownerId = 1,
            label = "Legacy",
            embedding = FloatArray(12) { 1f },
            backend = FaceEmbeddingStore.BACKEND_LANDMARK_12,
            dimension = 12
        )

        val match = FaceEmbeddingStore.findBestMatch(
            templates = listOf(legacy),
            queryEmbedding = FloatArray(4) { 1f },
            queryBackend = FaceEmbeddingStore.BACKEND_ONNX
        )

        assertNull(match)
    }

    @Test
    fun returnsCorrectThresholdPerBackend() {
        assertEquals(
            FaceEmbeddingStore.ONNX_MATCH_THRESHOLD,
            FaceEmbeddingStore.getThresholdForBackend(FaceEmbeddingStore.BACKEND_ONNX),
            0.0001f
        )
        assertEquals(
            FaceEmbeddingStore.LANDMARK_MATCH_THRESHOLD,
            FaceEmbeddingStore.getThresholdForBackend(FaceEmbeddingStore.BACKEND_LANDMARK_12),
            0.0001f
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnsupportedOwnerId() {
        FaceEmbeddingStore.validateOwnerId(3)
    }
}
