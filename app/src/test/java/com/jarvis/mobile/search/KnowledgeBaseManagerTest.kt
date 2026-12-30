package com.jarvis.mobile.search

import com.jarvis.mobile.data.local.dao.DocumentChunkDao
import com.jarvis.mobile.data.local.dao.DocumentDao
import com.jarvis.mobile.data.local.entity.DocumentChunkEntity
import com.jarvis.mobile.data.local.entity.DocumentEntity
import com.jarvis.mobile.domain.search.EmbeddingProvider
import com.jarvis.mobile.domain.search.KnowledgeBaseManager
import com.jarvis.mobile.tools.ToolExecutor
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KnowledgeBaseManagerTest {

    private class MockEmbeddingProvider : EmbeddingProvider {
        override suspend fun embed(text: String): FloatArray {
            return when {
                text.contains("JARVIS") -> floatArrayOf(1.0f, 0.0f, 0.0f)
                text.contains("Android") -> floatArrayOf(0.0f, 1.0f, 0.0f)
                else -> floatArrayOf(0.5f, 0.5f, 0.0f)
            }
        }
    }

    private class FakeDocumentDao : DocumentDao {
        private val docs = mutableMapOf<Long, DocumentEntity>()
        private var nextId = 1L

        override suspend fun insertDocument(document: DocumentEntity): Long {
            val id = if (document.id != 0L) document.id else nextId++
            docs[id] = document.copy(id = id)
            return id
        }

        override suspend fun getDocumentById(id: Long): DocumentEntity? = docs[id]
        override suspend fun getAllDocuments(): List<DocumentEntity> = docs.values.toList()
        override suspend fun deleteDocument(id: Long) { docs.remove(id) }
    }

    private class FakeDocumentChunkDao : DocumentChunkDao {
        private val chunks = mutableListOf<DocumentChunkEntity>()

        override suspend fun insertChunks(chunks: List<DocumentChunkEntity>) {
            this.chunks.addAll(chunks)
        }

        override suspend fun getChunksByDocumentId(documentId: Long): List<DocumentChunkEntity> {
            return chunks.filter { it.documentId == documentId }
        }

        override suspend fun getAllChunks(): List<DocumentChunkEntity> = chunks.toList()
        override suspend fun deleteChunksByDocumentId(documentId: Long) {
            chunks.removeAll { it.documentId == documentId }
        }
    }

    @Test
    fun `floatArrayToByteArray and byteArrayToFloatArray conversion is lossless`() {
        val original = floatArrayOf(0.123f, -0.456f, 1.0f, 0.0f)
        val bytes = KnowledgeBaseManager.floatArrayToByteArray(original)
        val converted = KnowledgeBaseManager.byteArrayToFloatArray(bytes)

        assertEquals(original.size, converted.size)
        for (i in original.indices) {
            assertEquals(original[i], converted[i], 0.0001f)
        }
    }

    @Test
    fun `cosineSimilarity computes correct dot product ratio`() {
        val v1 = floatArrayOf(1.0f, 0.0f)
        val v2 = floatArrayOf(1.0f, 0.0f)
        val v3 = floatArrayOf(0.0f, 1.0f)

        assertEquals(1.0f, KnowledgeBaseManager.cosineSimilarity(v1, v2), 0.0001f)
        assertEquals(0.0f, KnowledgeBaseManager.cosineSimilarity(v1, v3), 0.0001f)
    }

    @Test
    fun `ingestDocument chunks content and stores in DAO`() = runBlocking {
        val docDao = FakeDocumentDao()
        val chunkDao = FakeDocumentChunkDao()
        val manager = KnowledgeBaseManager(
            documentDao = docDao,
            documentChunkDao = chunkDao,
            embeddingProvider = MockEmbeddingProvider()
        )

        val docId = manager.ingestDocument(
            title = "JARVIS Manual",
            content = "JARVIS is an intelligent AI assistant built for Android devices."
        )

        assertEquals(1L, docId)
        val storedDocs = docDao.getAllDocuments()
        assertEquals(1, storedDocs.size)
        assertEquals("JARVIS Manual", storedDocs[0].title)

        val storedChunks = chunkDao.getAllChunks()
        assertTrue(storedChunks.isNotEmpty())
        assertTrue(storedChunks[0].content.contains("JARVIS"))
    }

    @Test
    fun `searchKnowledge returns top matching chunks`() = runBlocking {
        val docDao = FakeDocumentDao()
        val chunkDao = FakeDocumentChunkDao()
        val manager = KnowledgeBaseManager(
            documentDao = docDao,
            documentChunkDao = chunkDao,
            embeddingProvider = MockEmbeddingProvider()
        )

        manager.ingestDocument("Doc 1", "JARVIS AI is custom built.")
        manager.ingestDocument("Doc 2", "Android architecture components.")

        val results = manager.searchKnowledge("Tell me about JARVIS", limit = 1)
        assertEquals(1, results.size)
        assertTrue(results[0].contains("JARVIS"))
    }

    @Test
    fun `knowledge_search tool in ToolExecutor returns structured result`() = runBlocking {
        val docDao = FakeDocumentDao()
        val chunkDao = FakeDocumentChunkDao()
        val manager = KnowledgeBaseManager(
            documentDao = docDao,
            documentChunkDao = chunkDao,
            embeddingProvider = MockEmbeddingProvider()
        )
        manager.ingestDocument("Huong dan", "Lich trinh hop giao ban vao 9h sang.")

        val toolExecutor = ToolExecutor(
            db = null,
            knowledgeBaseManager = manager
        )

        val args = JSONObject().put("query", "Lich trinh hop")
        val result = toolExecutor.execute("knowledge_search", args, isOwner = true)

        assertTrue(result.data.optBoolean("success"))
        val resultsArr = result.data.optJSONArray("results")
        assertEquals(1, resultsArr?.length())
        assertTrue(resultsArr?.optJSONObject(0)?.optString("content")?.contains("Lich trinh hop") == true)
    }

    @Test
    fun `ACL filtering respects accessPolicy and ownerId`() = runBlocking {
        val docDao = FakeDocumentDao()
        val chunkDao = FakeDocumentChunkDao()
        val manager = KnowledgeBaseManager(
            documentDao = docDao,
            documentChunkDao = chunkDao,
            embeddingProvider = MockEmbeddingProvider()
        )

        manager.ingestDocument("Owner Secret", "JARVIS private data", ownerId = "owner", accessPolicy = "PRIVATE")
        manager.ingestDocument("Public Info", "JARVIS public announcement", ownerId = "user2", accessPolicy = "PUBLIC")
        manager.ingestDocument("Other Secret", "JARVIS internal notes", ownerId = "user2", accessPolicy = "PRIVATE")

        val ownerResults = manager.searchKnowledge("JARVIS", limit = 10, currentUserId = "owner")
        assertEquals(2, ownerResults.size)
        assertTrue(ownerResults.any { it.contains("private data") })
        assertTrue(ownerResults.any { it.contains("public announcement") })

        val guestResults = manager.searchKnowledge("JARVIS", limit = 10, currentUserId = "guest")
        assertEquals(1, guestResults.size)
        assertTrue(guestResults[0].contains("public announcement"))
    }

    @Test
    fun `ACL restriction returns error result in ToolExecutor for unauthorized guest`() = runBlocking {
        val docDao = FakeDocumentDao()
        val chunkDao = FakeDocumentChunkDao()
        val manager = KnowledgeBaseManager(
            documentDao = docDao,
            documentChunkDao = chunkDao,
            embeddingProvider = MockEmbeddingProvider()
        )

        manager.ingestDocument("Private Doc", "JARVIS confidential document", ownerId = "owner", accessPolicy = "PRIVATE")

        val toolExecutor = ToolExecutor(
            db = null,
            knowledgeBaseManager = manager
        )

        val args = JSONObject().put("query", "confidential")
        val result = toolExecutor.execute("knowledge_search", args, isOwner = false)

        assertEquals(false, result.data.optBoolean("success"))
        assertEquals("Không có tài liệu phù hợp với quyền truy cập hiện tại.", result.data.optString("message"))
    }

    @Test
    fun `reindexDocument increments version and updates chunks`() = runBlocking {
        val docDao = FakeDocumentDao()
        val chunkDao = FakeDocumentChunkDao()
        val manager = KnowledgeBaseManager(
            documentDao = docDao,
            documentChunkDao = chunkDao,
            embeddingProvider = MockEmbeddingProvider()
        )

        val docId = manager.ingestDocument("Test Doc", "Content before reindex")
        val initialDoc = docDao.getDocumentById(docId)
        assertEquals(1, initialDoc?.version)

        val success = manager.reindexDocument(docId)
        assertTrue(success)

        val updatedDoc = docDao.getDocumentById(docId)
        assertEquals(2, updatedDoc?.version)
        assertTrue((updatedDoc?.updatedAt ?: 0) >= (initialDoc?.createdAt ?: 0))
    }

    @Test
    fun `deleteDocument removes chunks and countOrphanedChunks is zero`() = runBlocking {
        val docDao = FakeDocumentDao()
        val chunkDao = FakeDocumentChunkDao()
        val manager = KnowledgeBaseManager(
            documentDao = docDao,
            documentChunkDao = chunkDao,
            embeddingProvider = MockEmbeddingProvider()
        )

        val docId = manager.ingestDocument("Doc to delete", "Content to be removed")
        assertTrue(chunkDao.getAllChunks().isNotEmpty())

        manager.deleteDocument(docId)

        assertEquals(0, docDao.getAllDocuments().size)
        assertEquals(0, chunkDao.getAllChunks().size)
        assertEquals(0, manager.countOrphanedChunks())
    }

    @Test
    fun `searchKnowledge filters out unrelated low-similarity chunks`() = runBlocking {
        val docDao = FakeDocumentDao()
        val chunkDao = FakeDocumentChunkDao()
        val orthogonalProvider = object : EmbeddingProvider {
            override suspend fun embed(text: String): FloatArray {
                return if (text.contains("nấu ăn")) floatArrayOf(1f, 0f, 0f) else floatArrayOf(0f, 1f, 0f)
            }
        }
        val manager = KnowledgeBaseManager(
            documentDao = docDao,
            documentChunkDao = chunkDao,
            embeddingProvider = orthogonalProvider
        )

        manager.ingestDocument("Recipes", "Hướng dẫn nấu ăn ngon mỗi ngày.")

        val results = manager.searchKnowledge("lập trình lượng tử", limit = 3)
        assertTrue("Expected empty results for unrelated query, got $results", results.isEmpty())
    }

    @Test
    fun `searchKnowledge hybrid RRF finds keyword match even when embeddings fail`() = runBlocking {
        val docDao = FakeDocumentDao()
        val chunkDao = FakeDocumentChunkDao()
        val failingProvider = object : EmbeddingProvider {
            override suspend fun embed(text: String): FloatArray = FloatArray(0)
        }
        val manager = KnowledgeBaseManager(
            documentDao = docDao,
            documentChunkDao = chunkDao,
            embeddingProvider = failingProvider
        )

        manager.ingestDocument("Wifi", "Mật khẩu wifi văn phòng tầng 3 là Jarvis2026.")
        manager.ingestDocument("Other", "Ghi chú mua cà phê sáng.")

        val results = manager.searchKnowledge("mật khẩu wifi", limit = 1)
        assertEquals(1, results.size)
        assertTrue(results[0].contains("Jarvis2026"))
    }

    @Test
    fun `chunkText splits cleanly on sentence boundaries`() {
        val manager = KnowledgeBaseManager(embeddingProvider = MockEmbeddingProvider())
        val text = "Câu thứ nhất rất rõ ràng về AI. Câu thứ hai nói về Android. Câu thứ ba mô tả bảo mật SQLCipher."
        val chunks = manager.chunkText(text, chunkSize = 60, overlap = 10)

        assertTrue(chunks.size >= 2)
        assertTrue(chunks.first().endsWith("."))
    }
}
