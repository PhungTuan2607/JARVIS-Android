package com.jarvis.mobile.brain

/**
 * Configurable local GGUF model descriptor.
 * Default remains Qwen2.5-1.5B-Instruct Q4_K_M; Qwen3-4B presets are opt-in for benchmarking.
 */
data class LocalModelConfig(
    val id: String,
    val displayName: String,
    val relativeAssetPath: String,
    val contextLength: Int,
    val isQwen3: Boolean = false
) {
    companion object {
        val QWEN25_1_5B_Q4 = LocalModelConfig(
            id = "qwen2.5-1.5b-q4_k_m",
            displayName = "Qwen2.5 1.5B Instruct (Q4_K_M)",
            relativeAssetPath = "models/qwen2.5-1.5b-instruct-q4_k_m.gguf",
            contextLength = 2048,
            isQwen3 = false
        )

        val QWEN3_4B_Q4_K_M = LocalModelConfig(
            id = "qwen3-4b-q4_k_m",
            displayName = "Qwen3 4B (Q4_K_M)",
            relativeAssetPath = "models/qwen3-4b-q4_k_m.gguf",
            contextLength = 4096,
            isQwen3 = true
        )

        val QWEN3_4B_Q5_K_M = LocalModelConfig(
            id = "qwen3-4b-q5_k_m",
            displayName = "Qwen3 4B (Q5_K_M)",
            relativeAssetPath = "models/qwen3-4b-q5_k_m.gguf",
            contextLength = 4096,
            isQwen3 = true
        )

        val QWEN3_4B_Q6_K = LocalModelConfig(
            id = "qwen3-4b-q6_k",
            displayName = "Qwen3 4B (Q6_K)",
            relativeAssetPath = "models/qwen3-4b-q6_k.gguf",
            contextLength = 4096,
            isQwen3 = true
        )

        val DEFAULT: LocalModelConfig = QWEN25_1_5B_Q4

        val PRESETS: List<LocalModelConfig> = listOf(
            QWEN25_1_5B_Q4,
            QWEN3_4B_Q4_K_M,
            QWEN3_4B_Q5_K_M,
            QWEN3_4B_Q6_K
        )

        fun byId(id: String?): LocalModelConfig =
            PRESETS.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: DEFAULT
    }
}
