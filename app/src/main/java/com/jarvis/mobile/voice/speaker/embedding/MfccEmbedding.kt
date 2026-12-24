package com.jarvis.mobile.voice.speaker.embedding

import android.util.Log
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Fallback Speaker Embedding Implementation using 26-dimensional MFCC (13 Mean + 13 Standard Deviation).
 */
class MfccEmbedding : SpeakerEmbedding {

    companion object {
        private const val TAG = "MfccEmbedding"
        private const val DEFAULT_SAMPLE_RATE = 16000
        private const val FRAME_LENGTH = DEFAULT_SAMPLE_RATE * 25 / 1000 // 400 samples
        private const val HOP_LENGTH = DEFAULT_SAMPLE_RATE * 10 / 1000   // 160 samples
        private const val FFT_SIZE = 512
        private const val MEL_FILTER_COUNT = 26
        private const val MFCC_COUNT = 13
        const val EMBEDDING_DIMENSION = MFCC_COUNT * 2 // 26
        private const val LOG_EPSILON = 1e-10

        private val DFT_COS = Array(FFT_SIZE / 2 + 1) { bin ->
            DoubleArray(FRAME_LENGTH) { sample ->
                cos(2.0 * PI * bin * sample / FFT_SIZE)
            }
        }
        private val DFT_SIN = Array(FFT_SIZE / 2 + 1) { bin ->
            DoubleArray(FRAME_LENGTH) { sample ->
                sin(2.0 * PI * bin * sample / FFT_SIZE)
            }
        }
    }

    override fun extract(pcm: ShortArray, sampleRate: Int): FloatArray {
        val zeroEmbedding = FloatArray(EMBEDDING_DIMENSION)
        val sampleCount = pcm.size
        if (sampleCount < FRAME_LENGTH) {
            Log.w(TAG, "Audio too short for MFCC (samples=$sampleCount, minimum=$FRAME_LENGTH)")
            return zeroEmbedding
        }

        val frameCount = 1 + (sampleCount - FRAME_LENGTH) / HOP_LENGTH
        if (frameCount <= 0) {
            Log.w(TAG, "No MFCC frames available (samples=$sampleCount)")
            return zeroEmbedding
        }

        val melFilters = createMelFilterbank(sampleRate)
        val mfccFrames = ArrayList<DoubleArray>(frameCount)
        val windowedFrame = DoubleArray(FRAME_LENGTH)
        val magnitudes = DoubleArray(FFT_SIZE / 2 + 1)
        val melEnergies = DoubleArray(MEL_FILTER_COUNT)

        for (frameIndex in 0 until frameCount) {
            val frameStart = frameIndex * HOP_LENGTH
            for (i in 0 until FRAME_LENGTH) {
                val hamming = 0.54 - 0.46 * cos(2.0 * PI * i / (FRAME_LENGTH - 1))
                windowedFrame[i] = (pcm[frameStart + i].toDouble() / 32768.0) * hamming
            }

            for (binIndex in magnitudes.indices) {
                val bin = binIndex.coerceIn(0, FFT_SIZE / 2)
                var real = 0.0
                var imaginary = 0.0
                for (i in 0 until FRAME_LENGTH) {
                    real += windowedFrame[i] * DFT_COS[bin][i]
                    imaginary -= windowedFrame[i] * DFT_SIN[bin][i]
                }
                magnitudes[bin] = sqrt(real * real + imaginary * imaginary)
            }

            for (filter in 0 until MEL_FILTER_COUNT) {
                var energy = 0.0
                for (binIndex in magnitudes.indices) {
                    val bin = binIndex.coerceIn(0, FFT_SIZE / 2)
                    energy += magnitudes[bin] * melFilters[filter][bin]
                }
                melEnergies[filter] = ln(energy + LOG_EPSILON)
            }

            val mfcc = DoubleArray(MFCC_COUNT)
            for (coefficient in 0 until MFCC_COUNT) {
                var value = 0.0
                for (filter in 0 until MEL_FILTER_COUNT) {
                    value += melEnergies[filter] *
                        cos(PI * coefficient * (filter + 0.5) / MEL_FILTER_COUNT)
                }
                mfcc[coefficient] = value
            }
            mfccFrames += mfcc
        }

        val embedding = FloatArray(EMBEDDING_DIMENSION)
        for (coefficient in 0 until MFCC_COUNT) {
            var mean = 0.0
            for (frame in mfccFrames) mean += frame[coefficient]
            mean /= frameCount

            var variance = 0.0
            for (frame in mfccFrames) {
                val difference = frame[coefficient] - mean
                variance += difference * difference
            }
            val standardDeviation = sqrt(variance / frameCount)
            embedding[coefficient] = mean.toFloat()
            embedding[MFCC_COUNT + coefficient] = standardDeviation.toFloat()
        }

        normalizeL2(embedding)
        return embedding
    }

    private fun createMelFilterbank(sampleRate: Int): Array<DoubleArray> {
        val minMel = hzToMel(0.0)
        val maxMel = hzToMel(sampleRate / 2.0)
        val melPoints = DoubleArray(MEL_FILTER_COUNT + 2) { index ->
            melToHz(minMel + (maxMel - minMel) * index / (MEL_FILTER_COUNT + 1))
        }
        val filters = Array(MEL_FILTER_COUNT) { DoubleArray(FFT_SIZE / 2 + 1) }

        for (filter in 0 until MEL_FILTER_COUNT) {
            val left = melPoints[filter]
            val center = melPoints[filter + 1]
            val right = melPoints[filter + 2]
            for (bin in filters[filter].indices) {
                val clampedBin = bin.coerceIn(0, FFT_SIZE / 2)
                val frequency = clampedBin * sampleRate.toDouble() / FFT_SIZE
                val weight = when {
                    frequency < left || frequency > right -> 0.0
                    frequency <= center -> (frequency - left) / (center - left)
                    else -> (right - frequency) / (right - center)
                }
                filters[filter][clampedBin] = weight.coerceAtLeast(0.0)
            }
        }
        return filters
    }

    private fun hzToMel(hz: Double): Double = 2595.0 * ln(1.0 + hz / 700.0)

    private fun melToHz(mel: Double): Double = 700.0 * (exp(mel / 2595.0) - 1.0)

    private fun normalizeL2(vector: FloatArray): FloatArray {
        var sumSq = 0f
        for (v in vector) {
            sumSq += v * v
        }
        val norm = sqrt(sumSq)
        if (norm > 0f) {
            for (i in vector.indices) {
                vector[i] /= norm
            }
        }
        return vector
    }
}
