package com.jarvis.mobile.domain.search

import android.content.Context
import android.net.Uri
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.jarvis.mobile.data.local.dao.DocumentChunkDao
import com.jarvis.mobile.data.local.dao.DocumentDao
import com.jarvis.mobile.data.local.entity.DocumentChunkEntity
import com.jarvis.mobile.data.local.entity.DocumentEntity
import com.jarvis.mobile.data.security.SensitiveDataFilter
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.sqrt

class KnowledgeBaseManager(
    private val documentDao: DocumentDao? = null,
    private val documentChunkDao: DocumentChunkDao? = null,
    private val embeddingProvider: EmbeddingProvider,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {

    suspend fun ingestDocument(
        title: String,
        content: String,
        filePath: String = "",
        mimeType: String = "text/plain",
        ownerId: String = "owner",
        accessPolicy: String = "PRIVATE"
    ): Long = withContext(ioDispatcher) {
        val trimmedContent = content.trim()
        if (trimmedContent.isEmpty()) {
            Log.w("KnowledgeBaseManager", "ingestDocument aborted: content is empty")
            return@withContext 0L
        }
        if (SensitiveDataFilter.isSensitiveData(trimmedContent)) {
            Log.w("KnowledgeBaseManager", "ingestDocument aborted: sensitive data detected")
            return@withContext 0L
        }

        Log.d("KnowledgeBaseManager", "ingestDocument START: title=\"$title\", length=${trimmedContent.length} chars")

        val docEntity = DocumentEntity(
            title = title.ifBlank { "Tài liệu không tên" },
            filePath = filePath,
            mimeType = mimeType,
            createdAt = System.currentTimeMillis(),
            ownerId = ownerId,
            accessPolicy = accessPolicy,
            version = 1,
            updatedAt = System.currentTimeMillis()
        )

        val docId = documentDao?.insertDocument(docEntity) ?: 1L
        val chunks = chunkText(trimmedContent)
        Log.d("KnowledgeBaseManager", "ingestDocument CHUNKS: cut into ${chunks.size} chunks for docId=$docId")

        val chunkEntities = mutableListOf<DocumentChunkEntity>()
        chunks.forEachIndexed { index, chunkText ->
            val vector = try {
                embeddingProvider.embed(chunkText)
            } catch (e: Exception) {
                Log.w("KnowledgeBaseManager", "Failed to embed chunk $index: ${e.message}")
                FloatArray(0)
            }
            val blob = floatArrayToByteArray(vector)
            chunkEntities.add(
                DocumentChunkEntity(
                    documentId = docId,
                    content = chunkText,
                    embeddingBlob = blob,
                    chunkIndex = index,
                    ownerId = ownerId,
                    accessPolicy = accessPolicy
                )
            )
        }

        if (chunkEntities.isNotEmpty()) {
            documentChunkDao?.insertChunks(chunkEntities)
            Log.d("KnowledgeBaseManager", "ingestDocument SUCCESS: saved ${chunkEntities.size} chunk entities to DB for docId=$docId")
        } else {
            Log.w("KnowledgeBaseManager", "ingestDocument WARNING: 0 chunk entities saved for docId=$docId")
        }

        docId
    }

    suspend fun deleteDocument(documentId: Long) = withContext(ioDispatcher) {
        documentChunkDao?.deleteChunksByDocumentId(documentId)
        documentDao?.deleteDocument(documentId)
    }

    suspend fun countOrphanedChunks(): Int = withContext(ioDispatcher) {
        val allChunks = documentChunkDao?.getAllChunks().orEmpty()
        val allDocIds = documentDao?.getAllDocuments()?.map { it.id }?.toSet().orEmpty()
        allChunks.count { it.documentId !in allDocIds }
    }

    suspend fun countAccessibleChunks(currentUserId: String = "owner"): Int = withContext(ioDispatcher) {
        val allChunks = documentChunkDao?.getAllChunks().orEmpty()
        allChunks.count { it.accessPolicy == "PUBLIC" || it.ownerId == currentUserId }
    }

    suspend fun getTotalChunkCount(): Int = withContext(ioDispatcher) {
        documentChunkDao?.getAllChunks()?.size ?: 0
    }

    suspend fun getDocumentChunkCount(documentId: Long): Int = withContext(ioDispatcher) {
        documentChunkDao?.getChunksByDocumentId(documentId)?.size ?: 0
    }

    suspend fun getDocumentTotalSize(documentId: Long): Long = withContext(ioDispatcher) {
        val chunks = documentChunkDao?.getChunksByDocumentId(documentId).orEmpty()
        chunks.sumOf { it.content.toByteArray(Charsets.UTF_8).size.toLong() + it.embeddingBlob.size.toLong() }
    }

    suspend fun reindexDocument(
        documentId: Long,
        context: Context? = null
    ): Boolean = withContext(ioDispatcher) {
        val doc = documentDao?.getDocumentById(documentId)
        if (doc == null) {
            Log.w("KnowledgeBaseManager", "reindexDocument failed: document $documentId not found")
            return@withContext false
        }

        var content: String? = null

        if (doc.filePath.isNotBlank()) {
            val file = File(doc.filePath)
            if (file.exists() && file.isFile) {
                content = try {
                    file.readText(Charsets.UTF_8)
                } catch (e: Exception) {
                    Log.w("KnowledgeBaseManager", "Failed to read file ${doc.filePath}: ${e.message}")
                    null
                }
            } else if (context != null && doc.filePath.startsWith("content://")) {
                content = try {
                    val uri = Uri.parse(doc.filePath)
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        stream.bufferedReader(Charsets.UTF_8).readText()
                    }
                } catch (e: Exception) {
                    Log.w("KnowledgeBaseManager", "Failed to read content Uri ${doc.filePath}: ${e.message}")
                    null
                }
            }
        }

        if (content.isNullOrBlank()) {
            val existingChunks = documentChunkDao?.getChunksByDocumentId(documentId).orEmpty()
            if (existingChunks.isNotEmpty()) {
                content = existingChunks.sortedBy { it.chunkIndex }.joinToString(" ") { it.content }
            }
        }

        val trimmedContent = content?.trim().orEmpty()
        if (trimmedContent.isBlank()) {
            Log.w("KnowledgeBaseManager", "reindexDocument failed: no content available for document $documentId")
            return@withContext false
        }

        if (SensitiveDataFilter.isSensitiveData(trimmedContent)) {
            Log.w("KnowledgeBaseManager", "reindexDocument aborted: sensitive data detected")
            return@withContext false
        }

        documentChunkDao?.deleteChunksByDocumentId(documentId)

        val chunks = chunkText(trimmedContent)
        val chunkEntities = mutableListOf<DocumentChunkEntity>()
        chunks.forEachIndexed { index, chunkText ->
            val vector = try {
                embeddingProvider.embed(chunkText)
            } catch (e: Exception) {
                Log.w("KnowledgeBaseManager", "Failed to embed chunk $index during reindex: ${e.message}")
                FloatArray(0)
            }
            val blob = floatArrayToByteArray(vector)
            chunkEntities.add(
                DocumentChunkEntity(
                    documentId = documentId,
                    content = chunkText,
                    embeddingBlob = blob,
                    chunkIndex = index,
                    ownerId = doc.ownerId,
                    accessPolicy = doc.accessPolicy
                )
            )
        }

        if (chunkEntities.isNotEmpty()) {
            documentChunkDao?.insertChunks(chunkEntities)
        }

        val updatedDoc = doc.copy(
            version = doc.version + 1,
            updatedAt = System.currentTimeMillis()
        )
        documentDao?.insertDocument(updatedDoc)

        Log.d("KnowledgeBaseManager", "reindexDocument SUCCESS for docId=$documentId (version ${updatedDoc.version}, ${chunkEntities.size} chunks)")
        true
    }

    suspend fun ingestPdf(
        context: Context,
        uri: Uri,
        title: String? = null
    ): Long = withContext(ioDispatcher) {
        try {
            PDFBoxResourceLoader.init(context.applicationContext)
        } catch (_: Exception) {}

        val extractedText = try {
            context.contentResolver.openInputStream(uri)?.use { inputStream ->
                PDDocument.load(inputStream).use { pdDocument ->
                    val stripper = PDFTextStripper()
                    stripper.getText(pdDocument)
                }
            }.orEmpty()
        } catch (e: Exception) {
            Log.e("KnowledgeBaseManager", "Failed to extract text from PDF ($uri): ${e.message}", e)
            ""
        }

        if (extractedText.isBlank()) {
            Log.w("KnowledgeBaseManager", "ingestPdf aborted: no text extracted from PDF ($uri)")
            return@withContext 0L
        }

        val docTitle = title.orEmpty().ifBlank { "PDF Document ${System.currentTimeMillis()}" }
        ingestDocument(docTitle, extractedText, uri.toString(), "application/pdf")
    }

    suspend fun ingestImage(
        context: Context,
        uri: Uri,
        title: String? = null
    ): Long = withContext(ioDispatcher) {
        val extractedText = try {
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val image = InputImage.fromFilePath(context, uri)
            suspendCancellableCoroutine { continuation ->
                recognizer.process(image)
                    .addOnSuccessListener { visionText ->
                        continuation.resume(visionText.text)
                    }
                    .addOnFailureListener { exception ->
                        continuation.resumeWithException(exception)
                    }
            }
        } catch (e: Exception) {
            Log.e("KnowledgeBaseManager", "Failed to extract OCR text from image ($uri): ${e.message}", e)
            ""
        }

        if (extractedText.isBlank()) {
            Log.w("KnowledgeBaseManager", "ingestImage aborted: no OCR text extracted from image ($uri)")
            return@withContext 0L
        }

        val docTitle = title.orEmpty().ifBlank { "Ảnh OCR ${System.currentTimeMillis()}" }
        ingestDocument(docTitle, extractedText, uri.toString(), "image/*")
    }

    suspend fun searchKnowledge(
        query: String,
        limit: Int = 3,
        currentUserId: String = "owner"
    ): List<String> = withContext(ioDispatcher) {
        val trimmedQuery = query.trim()
        if (trimmedQuery.isEmpty()) {
            Log.d("KnowledgeBaseManager", "searchKnowledge aborted: query is empty")
            return@withContext emptyList()
        }

        Log.d("KnowledgeBaseManager", "searchKnowledge START: query=\"$trimmedQuery\", user=$currentUserId")

        val allChunks = documentChunkDao?.getAllChunks().orEmpty()
        Log.d("KnowledgeBaseManager", "searchKnowledge: total chunks in DB = ${allChunks.size}")

        if (allChunks.isEmpty()) {
            Log.w("KnowledgeBaseManager", "searchKnowledge: DB has NO chunks stored!")
            return@withContext emptyList()
        }

        val aclChunks = allChunks.filter { it.accessPolicy == "PUBLIC" || it.ownerId == currentUserId }
        if (aclChunks.isEmpty()) {
            Log.w("KnowledgeBaseManager", "searchKnowledge: NO chunks accessible for currentUserId=$currentUserId")
            return@withContext emptyList()
        }

        val queryVector = try {
            embeddingProvider.embed(trimmedQuery)
        } catch (e: Exception) {
            Log.w("KnowledgeBaseManager", "Failed to embed query: ${e.message}")
            FloatArray(0)
        }
        Log.d("KnowledgeBaseManager", "searchKnowledge: queryVector size = ${queryVector.size}")

        val scoredChunks = if (queryVector.isNotEmpty()) {
            aclChunks.map { chunk ->
                val chunkVec = byteArrayToFloatArray(chunk.embeddingBlob)
                val score = if (chunkVec.isNotEmpty()) cosineSimilarity(queryVector, chunkVec) else 0f
                chunk to score
            }.sortedByDescending { it.second }
        } else {
            aclChunks.map { chunk ->
                val score = if (chunk.content.contains(trimmedQuery, ignoreCase = true)) 1f else 0f
                chunk to score
            }.sortedByDescending { it.second }
        }

        if (scoredChunks.isNotEmpty()) {
            val topScore = scoredChunks.first().second
            val topSnippet = scoredChunks.first().first.content.take(80).replace("\n", " ")
            Log.d("KnowledgeBaseManager", "searchKnowledge TOP 1: score = $topScore | snippet = \"$topSnippet\"")
        } else {
            Log.d("KnowledgeBaseManager", "searchKnowledge: no chunks scored in DB")
        }

        var results = scoredChunks.take(limit).map { it.first.content }
        if (results.isEmpty()) {
            val queryKeywords = trimmedQuery.lowercase().split(Regex("""\s+""")).filter { it.length >= 2 }
            Log.d("KnowledgeBaseManager", "searchKnowledge: fallback keyword search with ${queryKeywords.size} keywords")
            results = aclChunks.map { chunk ->
                val contentLower = chunk.content.lowercase()
                val matchCount = queryKeywords.count { contentLower.contains(it) }
                chunk to matchCount
            }.filter { it.second > 0 }
                .sortedByDescending { it.second }
                .take(limit)
                .map { it.first.content }
        }

        Log.d("KnowledgeBaseManager", "searchKnowledge END: returning ${results.size} matching chunk contents")
        return@withContext results
    }

    private fun chunkText(text: String, chunkSize: Int = 500, overlap: Int = 50): List<String> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return emptyList()
        if (trimmed.length <= chunkSize) return listOf(trimmed)

        val chunks = mutableListOf<String>()
        var start = 0
        while (start < trimmed.length) {
            val end = (start + chunkSize).coerceAtMost(trimmed.length)
            val chunk = trimmed.substring(start, end).trim()
            if (chunk.isNotEmpty()) {
                chunks.add(chunk)
            }
            start += (chunkSize - overlap).coerceAtLeast(1)
            if (start >= trimmed.length || end == trimmed.length) break
        }
        return chunks
    }

    companion object {
        fun floatArrayToByteArray(floats: FloatArray): ByteArray {
            if (floats.isEmpty()) return ByteArray(0)
            val buffer = ByteBuffer.allocate(floats.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            for (f in floats) {
                buffer.putFloat(f)
            }
            return buffer.array()
        }

        fun byteArrayToFloatArray(bytes: ByteArray): FloatArray {
            if (bytes.isEmpty() || bytes.size % 4 != 0) return FloatArray(0)
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val floats = FloatArray(bytes.size / 4)
            for (i in floats.indices) {
                floats[i] = buffer.getFloat()
            }
            return floats
        }

        fun cosineSimilarity(v1: FloatArray, v2: FloatArray): Float {
            if (v1.isEmpty() || v2.isEmpty() || v1.size != v2.size) return 0f
            var dotProduct = 0f
            var norm1 = 0f
            var norm2 = 0f
            for (i in v1.indices) {
                dotProduct += v1[i] * v2[i]
                norm1 += v1[i] * v1[i]
                norm2 += v2[i] * v2[i]
            }
            if (norm1 == 0f || norm2 == 0f) return 0f
            return dotProduct / (sqrt(norm1) * sqrt(norm2))
        }
    }
}
