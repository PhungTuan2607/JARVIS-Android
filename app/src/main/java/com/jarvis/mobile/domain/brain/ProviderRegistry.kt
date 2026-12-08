package com.jarvis.mobile.domain.brain

import java.util.concurrent.CopyOnWriteArrayList

class ProviderRegistry {
    private val providers = CopyOnWriteArrayList<LlmProvider>()

    fun register(provider: LlmProvider) {
        providers.removeAll { it.id == provider.id }
        providers.add(provider)
    }

    fun getByTier(tier: ModelTier): List<LlmProvider> =
        providers.filter { it.tier == tier }

    fun getAvailable(): List<LlmProvider> =
        providers.filter { it.isReady() }

    fun getAll(): List<LlmProvider> = providers.toList()
}
