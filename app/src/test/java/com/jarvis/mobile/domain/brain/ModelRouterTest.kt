package com.jarvis.mobile.domain.brain

import com.jarvis.mobile.core.network.NetworkMonitor
import com.jarvis.mobile.domain.system.DevicePerformanceMode
import com.jarvis.mobile.domain.system.SystemHealthMonitor
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class ModelRouterTest {

    private fun fakeProvider(
        id: String,
        tier: ModelTier,
        ready: Boolean = true,
        reply: String = "reply-$id"
    ): LlmProvider {
        val provider: LlmProvider = mock()
        whenever(provider.id).thenReturn(id)
        whenever(provider.tier).thenReturn(tier)
        whenever(provider.isReady()).thenReturn(ready)
        return provider.also {
            kotlinx.coroutines.runBlocking {
                whenever(it.generate(any<LlmRequest>())).thenReturn(LlmResult(reply))
                whenever(it.generate(any<String>(), any())).thenReturn(LlmResult(reply))
            }
        }
    }

    @Test
    fun offlineAndThermalThrottledReturnsHealthErrorWithoutRunningLocal() = runTest {
        val local = fakeProvider("local", ModelTier.LOCAL)
        val registry = ProviderRegistry().apply { register(local) }
        val networkMonitor = object : NetworkMonitor { override fun isOnline() = false }
        val healthMonitor: SystemHealthMonitor = mock()
        whenever(healthMonitor.getPerformanceMode()).thenReturn(DevicePerformanceMode.BLOCKED)
        whenever(healthMonitor.isThermalThrottled()).thenReturn(true)
        whenever(healthMonitor.getBatteryLevel()).thenReturn(80)

        val router = ModelRouter(registry, networkMonitor = networkMonitor, systemHealthMonitor = healthMonitor)
        val routed = router.routeAndGenerate(LlmRequest(prompt = "hello"))

        assertEquals(ModelRouter.LOCAL_UNHEALTHY_MESSAGE, routed.result.text)
        assertTrue(routed.isOffline)
        verify(local, never()).generate(any<String>(), any())
    }

    @Test
    fun offlineAndLowBatteryReturnsHealthErrorWithoutRunningLocal() = runTest {
        val local = fakeProvider("local", ModelTier.LOCAL)
        val registry = ProviderRegistry().apply { register(local) }
        val networkMonitor = object : NetworkMonitor { override fun isOnline() = false }
        val healthMonitor: SystemHealthMonitor = mock()
        whenever(healthMonitor.isThermalThrottled()).thenReturn(false)
        whenever(healthMonitor.getBatteryLevel()).thenReturn(14)

        val router = ModelRouter(registry, networkMonitor = networkMonitor, systemHealthMonitor = healthMonitor)
        val routed = router.routeAndGenerate(LlmRequest(prompt = "hello"))

        assertEquals(ModelRouter.LOCAL_UNHEALTHY_MESSAGE, routed.result.text)
        assertTrue(routed.isOffline)
        verify(local, never()).generate(any<String>(), any())
    }

    @Test
    fun offlineAndHealthyRunsLocalProvider() = runTest {
        val local = fakeProvider("local", ModelTier.LOCAL, reply = "local-ok")
        val registry = ProviderRegistry().apply { register(local) }
        val networkMonitor = object : NetworkMonitor { override fun isOnline() = false }
        val healthMonitor: SystemHealthMonitor = mock()
        whenever(healthMonitor.isThermalThrottled()).thenReturn(false)
        whenever(healthMonitor.getBatteryLevel()).thenReturn(50)

        val router = ModelRouter(registry, networkMonitor = networkMonitor, systemHealthMonitor = healthMonitor)
        val routed = router.routeAndGenerate(LlmRequest(prompt = "hello"))

        assertEquals("local-ok", routed.result.text)
        assertEquals(ModelTier.LOCAL, routed.tier)
        assertTrue(routed.isOffline)
    }

    @Test
    fun onlineAndThrottledUsesCloudAndSkipsLocal() = runTest {
        val cloud = fakeProvider("gemini", ModelTier.CLOUD, reply = "cloud-ok")
        val local = fakeProvider("local", ModelTier.LOCAL, reply = "local-ok")
        val registry = ProviderRegistry().apply {
            register(cloud)
            register(local)
        }
        val networkMonitor = object : NetworkMonitor { override fun isOnline() = true }
        val healthMonitor: SystemHealthMonitor = mock()
        whenever(healthMonitor.getPerformanceMode()).thenReturn(DevicePerformanceMode.BLOCKED)
        whenever(healthMonitor.isThermalThrottled()).thenReturn(true)
        whenever(healthMonitor.getBatteryLevel()).thenReturn(10)

        val router = ModelRouter(registry, networkMonitor = networkMonitor, systemHealthMonitor = healthMonitor)
        val routed = router.routeAndGenerate(LlmRequest(prompt = "hello"))

        assertEquals("cloud-ok", routed.result.text)
        assertEquals(ModelTier.CLOUD, routed.tier)
        verify(local, never()).generate(any<String>(), any())
    }
}
