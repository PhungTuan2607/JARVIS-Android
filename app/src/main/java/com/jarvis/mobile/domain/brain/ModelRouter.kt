package com.jarvis.mobile.domain.brain

import android.util.Log
import com.jarvis.mobile.core.network.NetworkMonitor
import com.jarvis.mobile.domain.repository.SettingsRepository
import com.jarvis.mobile.domain.system.DevicePerformanceMode
import com.jarvis.mobile.domain.system.SystemHealthMonitor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import java.io.IOException

class LocalUnhealthyException(
    message: String = ModelRouter.LOCAL_UNHEALTHY_MESSAGE
) : IOException(message)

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
    private val networkMonitor: NetworkMonitor,
    private val systemHealthMonitor: SystemHealthMonitor = SystemHealthMonitor()
) {

    suspend fun routeAndGenerate(prompt: String, tools: List<ToolDef>): LlmResult =
        routeAndGenerate(LlmRequest(prompt = prompt, tools = tools)).result

    suspend fun routeAndGenerate(
        request: LlmRequest,
        localPrompt: String = request.prompt,
        localTools: List<ToolDef> = request.tools
    ): RoutedLlmResult {
        val isProactive = request.source == "PROACTIVE" || request.channel == "background"
        if (isProactive) {
            Log.e("PROACTIVE_DEBUG", "3.1.1. ModelRouter xử lý sự kiện PROACTIVE")
            Log.d("ProactiveDebug", "Proactive request detected (source=${request.source}): attempting Local LLM first with 30s timeout")
            var localResult: LlmResult? = null
            if (!isDeviceUnhealthyForLocal()) {
                localResult = try {
                    withTimeout(30_000L) {
                        tryTier(
                            tier = ModelTier.LOCAL,
                            request = LlmRequest(
                                prompt = localPrompt,
                                tools = localTools,
                                systemInstruction = request.systemInstruction,
                                contents = request.contents,
                                source = request.source,
                                channel = request.channel
                            ),
                            allowNotReady = false
                        )
                    }
                } catch (e: TimeoutCancellationException) {
                    Log.e("PROACTIVE_DEBUG", "3.1.1. LỖI: Local LLM bị timeout sau 30 giây")
                    Log.w("ProactiveDebug", "Proactive Local LLM execution timed out after 30 seconds")
                    null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e("PROACTIVE_DEBUG", "3.1.1. LỖI: Local LLM thất bại: ${e.javaClass.simpleName} - ${e.message}")
                    Log.w("ProactiveDebug", "Proactive Local LLM execution failed: ${e.javaClass.simpleName} - ${e.message}", e)
                    null
                }
            } else {
                Log.w("ProactiveDebug", "Local LLM skipped for proactive: device unhealthy")
            }

            if (localResult != null && localResult.text.isNotBlank()) {
                return RoutedLlmResult(
                    result = localResult,
                    tier = ModelTier.LOCAL,
                    usedFallback = false,
                    isOffline = !networkMonitor.isOnline()
                )
            }

            if (networkMonitor.isOnline()) {
                Log.i(TAG, "Proactive Local LLM unavailable or empty, attempting Cloud LLM fallback")
                val cloudProvider = registry.getByTier(ModelTier.CLOUD).firstOrNull { it.isReady() }
                if (cloudProvider != null) {
                    try {
                        val cloudRes = cloudProvider.generate(request)
                        if (cloudRes.text.isNotBlank()) {
                            return RoutedLlmResult(cloudRes, ModelTier.CLOUD, usedFallback = true)
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Proactive Cloud LLM fallback failed: ${e.message}")
                    }
                }
            }

            return RoutedLlmResult(
                result = LlmResult(text = ""),
                tier = ModelTier.LOCAL,
                usedFallback = true,
                isOffline = !networkMonitor.isOnline()
            )
        }

        if (!networkMonitor.isOnline()) {
            if (isDeviceUnhealthyForLocal()) {
                Log.w(TAG, "Offline mode: Device performance mode is BLOCKED or unhealthy")
                return RoutedLlmResult(
                    result = LlmResult(text = LOCAL_UNHEALTHY_MESSAGE),
                    tier = ModelTier.LOCAL,
                    usedFallback = true,
                    isOffline = true
                )
            }
            val localProviders = registry.getByTier(ModelTier.LOCAL)
            if (localProviders.isEmpty()) {
                val reason = "No local providers registered in ProviderRegistry"
                Log.e(TAG, "Offline error: $reason")
                throw IOException("Offline and no local provider available: $reason")
            }
            for (provider in localProviders) {
                val ready = provider.isReady()
                Log.d(TAG, "Offline check provider '${provider.id}': isReady=$ready")
            }
            val localResult = try {
                tryTier(
                    tier = ModelTier.LOCAL,
                    request = LlmRequest(prompt = localPrompt, tools = localTools),
                    allowNotReady = true
                )
            } catch (e: CancellationException) {
                if (e !is TimeoutCancellationException) throw e
                null
            } catch (e: Exception) {
                val msg = e.message.orEmpty()
                if (msg.contains("quá nóng") || msg.contains("pin yếu") || msg.contains("BLOCKED") || msg.contains("blocked")) {
                    Log.w(TAG, "Offline local LLM execution threw BLOCKED error: ${e.message}")
                    return RoutedLlmResult(
                        result = LlmResult(text = LOCAL_UNHEALTHY_MESSAGE),
                        tier = ModelTier.LOCAL,
                        usedFallback = true,
                        isOffline = true
                    )
                }
                null
            }
            if (localResult != null) {
                return RoutedLlmResult(localResult, ModelTier.LOCAL, usedFallback = true, isOffline = true)
            }
            val providerStatus = localProviders.joinToString { p -> "${p.id}(isReady=${p.isReady()})" }
            val failureReason = "Local LLM failed to generate or initialize. Provider status: $providerStatus"
            Log.e(TAG, "Offline error: $failureReason")
            throw IOException("Offline and no local provider available ($failureReason)")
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
        val enabled = try {
            settingsRepository?.isLocalFallbackEnabled() ?: true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            true
        }
        if (!enabled) return null
        if (isDeviceUnhealthyForLocal()) {
            if (networkMonitor.isOnline()) {
                val cloudResult = try {
                    tryTier(
                        tier = ModelTier.CLOUD,
                        request = LlmRequest(prompt = localPrompt, tools = localTools),
                        allowNotReady = false
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (cloudResult != null) {
                    return RoutedLlmResult(cloudResult, ModelTier.CLOUD, usedFallback = true)
                }
            }
            throw LocalUnhealthyException()
        }
        val localResult = try {
            tryTier(
                tier = ModelTier.LOCAL,
                request = LlmRequest(prompt = localPrompt, tools = localTools),
                allowNotReady = true
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return null
        return RoutedLlmResult(localResult, ModelTier.LOCAL, usedFallback = true)
    }

    private fun isDeviceUnhealthyForLocal(): Boolean {
        val mode = systemHealthMonitor.getPerformanceMode()
        if (mode == DevicePerformanceMode.BLOCKED) {
            return true
        }
        val battery = systemHealthMonitor.getBatteryLevel()
        if (battery in 0 until MIN_BATTERY_FOR_LOCAL) {
            return true
        }
        if (mode == DevicePerformanceMode.DEGRADED) {
            Log.d("PROACTIVE_DEBUG", "Cho phép chạy Local LLM ở chế độ DEGRADED cho Proactive")
        }
        return false
    }

    private suspend fun tryTier(
        tier: ModelTier,
        request: LlmRequest,
        allowNotReady: Boolean
    ): LlmResult? {
        val candidates = registry.getByTier(tier)
        for (provider in candidates) {
            if (!allowNotReady && !provider.isReady()) {
                Log.d(TAG, "Provider '${provider.id}' (tier=$tier) is not ready, skipping.")
                continue
            }
            try {
                return provider.generate(request.prompt, request.tools)
            } catch (e: CancellationException) {
                if (e !is TimeoutCancellationException) throw e
            } catch (e: Exception) {
                Log.e(TAG, "Provider '${provider.id}' (tier=$tier) generate failed: ${e.message}", e)
            }
        }
        return null
    }

    companion object {
        private const val TAG = "ModelRouter"
        const val MIN_BATTERY_FOR_LOCAL = 15
        const val LOCAL_UNHEALTHY_MESSAGE = "Thưa ngài, thiết bị đang quá nhiệt hoặc pin yếu. Tôi không thể chạy bộ não cục bộ lúc này."
    }
}
