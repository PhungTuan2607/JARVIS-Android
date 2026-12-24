package com.jarvis.mobile.voice.speaker.embedding

/**
 * Interface abstraction for Neural Speaker Embedding Extraction.
 */
interface SpeakerEmbedding {

    /**
     * Extracts L2-normalized speaker embedding vector from PCM audio samples.
     *
     * @param pcm PCM 16-bit mono audio samples
     * @param sampleRate Sample rate in Hz (default: 16000)
     * @return L2-normalized embedding float array
     */
    fun extract(pcm: ShortArray, sampleRate: Int = 16000): FloatArray

    /**
     * Convenience helper to extract embedding from a list of byte chunks (16-bit LE mono PCM).
     */
    fun extract(pcmChunks: List<ByteArray>, sampleRate: Int = 16000): FloatArray {
        if (pcmChunks.isEmpty()) return FloatArray(0)
        val totalSamples = pcmChunks.sumOf { it.size / 2 }
        val pcm = ShortArray(totalSamples)
        var sampleIndex = 0
        pcmChunks.forEach { chunk ->
            var i = 0
            while (i + 1 < chunk.size) {
                val sample = (chunk[i].toInt() and 0xFF) or (chunk[i + 1].toInt() shl 8)
                pcm[sampleIndex++] = sample.toShort()
                i += 2
            }
        }
        return extract(pcm, sampleRate)
    }
}
