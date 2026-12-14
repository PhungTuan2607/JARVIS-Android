package com.jarvis.mobile.health

import com.jarvis.mobile.data.local.dao.ImprovementProposalDao
import com.jarvis.mobile.data.local.entity.CapabilityGapEntity
import com.jarvis.mobile.domain.health.HealthMonitor
import com.jarvis.mobile.domain.health.ProposalGenerator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class ProposalGeneratorTest {

    private val healthMonitor: HealthMonitor = mock()
    private val proposalDao: ImprovementProposalDao = mock()

    private lateinit var generator: ProposalGenerator

    @Before
    fun setUp() {
        generator = ProposalGenerator(healthMonitor, null, proposalDao)
    }

    @Test
    fun testGenerateProposalsForLowAndMediumGaps() = runBlocking {
        whenever(proposalDao.insert(any())).thenReturn(1L)

        val gaps = listOf(
            CapabilityGapEntity(id = 1, capabilityName = "web_search", description = "Lỗi web_search 5 lần", frequency = 5, severity = "MEDIUM"),
            CapabilityGapEntity(id = 2, capabilityName = "place_call", description = "Lỗi place_call 2 lần", frequency = 2, severity = "LOW")
        )

        val proposals = generator.generateProposals(gaps)

        // All gaps >= LOW generate proposals
        assertEquals(2, proposals.size)
        assertEquals("PENDING", proposals[0].status)
        assertEquals("PENDING", proposals[1].status)
        assertNotNull(proposals[0].title)
        assertNotNull(proposals[1].title)
    }
}
