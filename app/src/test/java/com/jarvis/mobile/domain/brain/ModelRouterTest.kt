package com.jarvis.mobile.domain.brain

import com.jarvis.mobile.core.network.NetworkMonitor
import com.jarvis.mobile.domain.system.SystemHealthMonitor
import kotlinx.coroutines.runBlocking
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
            runBlocking {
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
        whenever(healthMonitor.getBatteryStatus()).thenReturn(Triple(80, false, false))
        whenever(healthMonitor.getThermalStatus()).thenReturn(4)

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
        whenever(healthMonitor.getBatteryStatus()).thenReturn(Triple(14, false, true))
        whenever(healthMonitor.getThermalStatus()).thenReturn(0)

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
        whenever(healthMonitor.getBatteryStatus()).thenReturn(Triple(50, false, false))
        whenever(healthMonitor.getThermalStatus()).thenReturn(0)

        val router = ModelRouter(registry, networkMonitor = networkMonitor, systemHealthMonitor = healthMonitor)
        val routed = router.routeAndGenerate(LlmRequest(prompt = "hello"))

        assertEquals("local-ok", routed.result.text)
        assertEquals(ModelTier.LOCAL, routed.tier)
        assertTrue(routed.isOffline)
    }

    @Test
    fun offlineLowBatteryButChargingRunsLocalProvider() = runTest {
        val local = fakeProvider("local", ModelTier.LOCAL, reply = "local-ok")
        val registry = ProviderRegistry().apply { register(local) }
        val networkMonitor = object : NetworkMonitor { override fun isOnline() = false }
        val healthMonitor: SystemHealthMonitor = mock()
        whenever(healthMonitor.getBatteryStatus()).thenReturn(Triple(10, true, true)) // 10% but charging
        whenever(healthMonitor.getThermalStatus()).thenReturn(0)

        val router = ModelRouter(registry, networkMonitor = networkMonitor, systemHealthMonitor = healthMonitor)
        val routed = router.routeAndGenerate(LlmRequest(prompt = "hello"))

        assertEquals("local-ok", routed.result.text)
        assertEquals(ModelTier.LOCAL, routed.tier)
        assertTrue(routed.isOffline)
    }

    @Test
    fun offlineThermalModerateRunsLocalProvider() = runTest {
        val local = fakeProvider("local", ModelTier.LOCAL, reply = "local-ok")
        val registry = ProviderRegistry().apply { register(local) }
        val networkMonitor = object : NetworkMonitor { override fun isOnline() = false }
        val healthMonitor: SystemHealthMonitor = mock()
        whenever(healthMonitor.getBatteryStatus()).thenReturn(Triple(50, false, false))
        whenever(healthMonitor.getThermalStatus()).thenReturn(2) // Moderate level 2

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
        whenever(healthMonitor.getBatteryStatus()).thenReturn(Triple(10, false, true))
        whenever(healthMonitor.getThermalStatus()).thenReturn(4)

        val router = ModelRouter(registry, networkMonitor = networkMonitor, systemHealthMonitor = healthMonitor)
        val routed = router.routeAndGenerate(LlmRequest(prompt = "hello"))

        assertEquals("cloud-ok", routed.result.text)
        assertEquals(ModelTier.CLOUD, routed.tier)
        verify(local, never()).generate(any<String>(), any())
    }

    @Test
    fun proactiveOnlinePrefersCloudOverLocal() = runTest {
        val cloud = fakeProvider("gemini", ModelTier.CLOUD, reply = "cloud-proactive")
        val local = fakeProvider("local", ModelTier.LOCAL, reply = "local-proactive")
        val registry = ProviderRegistry().apply {
            register(cloud)
            register(local)
        }
        val networkMonitor = object : NetworkMonitor { override fun isOnline() = true }
        val healthMonitor: SystemHealthMonitor = mock()
        whenever(healthMonitor.getBatteryStatus()).thenReturn(Triple(80, false, false))
        whenever(healthMonitor.getThermalStatus()).thenReturn(0)

        val router = ModelRouter(registry, networkMonitor = networkMonitor, systemHealthMonitor = healthMonitor)
        val routed = router.routeAndGenerate(LlmRequest(prompt = "pin yếu", source = "PROACTIVE"))

        assertEquals("cloud-proactive", routed.result.text)
        assertEquals(ModelTier.CLOUD, routed.tier)
        assertEquals(false, routed.usedFallback)
        verify(local, never()).generate(any<String>(), any())
    }

    @Test
    fun proactivePreferLocalUsesLocalEvenWhenOnline() = runTest {
        val cloud = fakeProvider("gemini", ModelTier.CLOUD, reply = "cloud-proactive")
        val local = fakeProvider("local", ModelTier.LOCAL, reply = "local-proactive")
        val registry = ProviderRegistry().apply {
            register(cloud)
            register(local)
        }
        val networkMonitor = object : NetworkMonitor { override fun isOnline() = true }
        val healthMonitor: SystemHealthMonitor = mock()
        whenever(healthMonitor.getBatteryStatus()).thenReturn(Triple(80, false, false))
        whenever(healthMonitor.getThermalStatus()).thenReturn(0)

        val router = ModelRouter(registry, networkMonitor = networkMonitor, systemHealthMonitor = healthMonitor)
        val routed = router.routeAndGenerate(
            LlmRequest(prompt = "dữ liệu riêng tư", source = "PROACTIVE", preferLocal = true)
        )

        assertEquals("local-proactive", routed.result.text)
        assertEquals(ModelTier.LOCAL, routed.tier)
        verify(cloud, never()).generate(any<LlmRequest>())
    }
}
