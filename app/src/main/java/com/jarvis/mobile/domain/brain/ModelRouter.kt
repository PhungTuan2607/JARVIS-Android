package com.jarvis.mobile.domain.brain

import com.jarvis.mobile.core.network.NetworkMonitor
import com.jarvis.mobile.domain.repository.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import java.io.IOException

data class RoutedLlmResult(
    val result: LlmResult,
    val tier: ModelTier,
    val usedFallback: Boolean,
    val isOffline: Boolean = false
) {
    val isLocalOnly: Boolean get() = tier == ModelTier.LOCAL || usedFallback
}

class ModelRouter(
    private val registry: ProviderRegistry,
    private val settingsRepository: SettingsRepository? = null,
    private val networkMonitor: NetworkMonitor
) {

    suspend fun routeAndGenerate(prompt: String, tools: List<ToolDef>): LlmResult =
        routeAndGenerate(LlmRequest(prompt = prompt, tools = tools)).result

    suspend fun routeAndGenerate(
        request: LlmRequest,
        localPrompt: String = request.prompt,
        localTools: List<ToolDef> = request.tools
    ): RoutedLlmResult {
        if (!networkMonitor.isOnline()) {
            val localResult = tryTier(
                tier = ModelTier.LOCAL,
                request = LlmRequest(prompt = localPrompt, tools = localTools),
                allowNotReady = true
            )
            if (localResult != null) {
                return RoutedLlmResult(localResult, ModelTier.LOCAL, usedFallback = true, isOffline = true)
            }
            throw IOException("Offline and no local provider available")
        }

        val cloudProvider = registry.getByTier(ModelTier.CLOUD).firstOrNull { it.isReady() }
        if (cloudProvider != null) {
            try {
                val res = cloudProvider.generate(request)
                return RoutedLlmResult(res, ModelTier.CLOUD, usedFallback = false)
            } catch (e: CancellationException) {
                if (e !is TimeoutCancellationException) throw e
                val fallback = tryLowerTiers(localPrompt, localTools)
                if (fallback != null) return fallback
                throw e
            } catch (e: Exception) {
                val fallback = tryLowerTiers(localPrompt, localTools)
                if (fallback != null) return fallback
                throw e
            }
        }

        val serverProvider = registry.getByTier(ModelTier.SERVER).firstOrNull { it.isReady() }
        if (serverProvider != null) {
            try {
                val res = serverProvider.generate(request)
                return RoutedLlmResult(res, ModelTier.SERVER, usedFallback = false)
            } catch (e: CancellationException) {
                if (e !is TimeoutCancellationException) throw e
                val fallback = tryLocalTierIfEnabled(localPrompt, localTools)
                if (fallback != null) return fallback
                throw e
            } catch (e: Exception) {
                val fallback = tryLocalTierIfEnabled(localPrompt, localTools)
                if (fallback != null) return fallback
                throw e
            }
        }

        val localFallback = tryLocalTierIfEnabled(localPrompt, localTools)
        if (localFallback != null) return localFallback

        throw IOException("No ready LLM provider available")
    }

    private suspend fun tryLowerTiers(
        localPrompt: String,
        localTools: List<ToolDef>
    ): RoutedLlmResult? {
        val serverResult = tryTier(
            tier = ModelTier.SERVER,
            request = LlmRequest(prompt = localPrompt, tools = localTools),
            allowNotReady = false
        )
        if (serverResult != null) {
            return RoutedLlmResult(serverResult, ModelTier.SERVER, usedFallback = true)
        }
        return tryLocalTierIfEnabled(localPrompt, localTools)
    }

    private suspend fun tryLocalTierIfEnabled(
        localPrompt: String,
        localTools: List<ToolDef>
    ): RoutedLlmResult? {
        val enabled = runCatching { settingsRepository?.isLocalFallbackEnabled() ?: true }
            .getOrDefault(true)
        if (!enabled) return null
        val localResult = tryTier(
            tier = ModelTier.LOCAL,
            request = LlmRequest(prompt = localPrompt, tools = localTools),
            allowNotReady = true
        ) ?: return null
        return RoutedLlmResult(localResult, ModelTier.LOCAL, usedFallback = true)
    }

    private suspend fun tryTier(
        tier: ModelTier,
        request: LlmRequest,
        allowNotReady: Boolean
    ): LlmResult? {
        val candidates = registry.getByTier(tier)
        for (provider in candidates) {
            if (!allowNotReady && !provider.isReady()) continue
            try {
                return provider.generate(request.prompt, request.tools)
            } catch (e: CancellationException) {
                if (e !is TimeoutCancellationException) throw e
            } catch (_: Exception) {
            }
        }
        return null
    }
}
