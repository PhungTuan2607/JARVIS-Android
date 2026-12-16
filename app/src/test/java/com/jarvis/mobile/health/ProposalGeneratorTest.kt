package com.jarvis.mobile.health

import com.jarvis.mobile.data.local.dao.ImprovementProposalDao
import com.jarvis.mobile.data.local.dao.ProposalHistoryDao
import com.jarvis.mobile.data.local.entity.CapabilityGapEntity
import com.jarvis.mobile.data.local.entity.ImprovementProposalEntity
import com.jarvis.mobile.domain.health.HealthMonitor
import com.jarvis.mobile.domain.health.ProposalGenerator
import com.jarvis.mobile.domain.health.ProposalManager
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

    @Test
    fun testProposalManagerStatusWorkflowAndRollback() = runBlocking {
        val proposalDao: ImprovementProposalDao = mock()
        val historyDao: ProposalHistoryDao = mock()
        val manager = ProposalManager(proposalDao, historyDao)

        val pendingProposal = ImprovementProposalEntity(
            id = 10L,
            title = "Cải tiến Test",
            status = "PENDING"
        )
        whenever(proposalDao.getById(10L)).thenReturn(pendingProposal)

        // Approve
        val approved = manager.approveProposal(10L)
        assertEquals(true, approved)

        // Start impl
        val approvedProposal = pendingProposal.copy(status = "APPROVED")
        whenever(proposalDao.getById(10L)).thenReturn(approvedProposal)
        val started = manager.startImplementation(10L)
        assertEquals(true, started)

        // Complete impl
        val implementingProposal = approvedProposal.copy(status = "IMPLEMENTING")
        whenever(proposalDao.getById(10L)).thenReturn(implementingProposal)
        val completed = manager.completeImplementation(10L)
        assertEquals(true, completed)

        // Rollback
        val rollback = manager.rollbackProposal(10L)
        assertEquals(true, rollback)
    }
}
