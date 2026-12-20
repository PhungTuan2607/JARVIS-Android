package com.jarvis.mobile.domain.health

import android.content.Context
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.data.local.dao.ImprovementProposalDao
import com.jarvis.mobile.data.local.dao.ProposalHistoryDao
import com.jarvis.mobile.data.local.entity.ImprovementProposalEntity
import com.jarvis.mobile.data.local.entity.ProposalHistoryEntity

class ProposalManager(
    private val proposalDao: ImprovementProposalDao,
    private val historyDao: ProposalHistoryDao
) {
    constructor(db: JarvisDatabase) : this(
        proposalDao = db.improvementProposalDao(),
        historyDao = db.proposalHistoryDao()
    )

    constructor(context: Context) : this(
        JarvisDatabase.getInstance(context)
    )

    suspend fun approveProposal(proposalId: Long, changedBy: String = "owner", notes: String = ""): Boolean {
        val proposal = proposalDao.getById(proposalId) ?: return false
        if (proposal.status != "PENDING") return false
        val now = System.currentTimeMillis()
        val updated = proposal.copy(
            status = "APPROVED",
            reviewedAt = now
        )
        proposalDao.insert(updated)
        historyDao.insert(
            ProposalHistoryEntity(
                proposalId = proposalId,
                changeType = "APPROVED",
                changedAt = now,
                changedBy = changedBy,
                notes = notes
            )
        )
        return true
    }

    suspend fun rejectProposal(proposalId: Long, changedBy: String = "owner", notes: String = ""): Boolean {
        val proposal = proposalDao.getById(proposalId) ?: return false
        val now = System.currentTimeMillis()
        val updated = proposal.copy(
            status = "REJECTED",
            reviewedAt = now
        )
        proposalDao.insert(updated)
        historyDao.insert(
            ProposalHistoryEntity(
                proposalId = proposalId,
                changeType = "REJECTED",
                changedAt = now,
                changedBy = changedBy,
                notes = notes
            )
        )
        return true
    }

    suspend fun startImplementation(proposalId: Long, changedBy: String = "owner", notes: String = ""): Boolean {
        val proposal = proposalDao.getById(proposalId) ?: return false
        if (proposal.status != "APPROVED") return false
        val now = System.currentTimeMillis()
        val updated = proposal.copy(
            status = "IMPLEMENTING",
            implementationStartedAt = now
        )
        proposalDao.insert(updated)
        historyDao.insert(
            ProposalHistoryEntity(
                proposalId = proposalId,
                changeType = "START_IMPL",
                changedAt = now,
                changedBy = changedBy,
                notes = notes
            )
        )
        return true
    }

    suspend fun completeImplementation(proposalId: Long, changedBy: String = "owner", notes: String = ""): Boolean {
        val proposal = proposalDao.getById(proposalId) ?: return false
        if (proposal.status != "IMPLEMENTING") return false
        val now = System.currentTimeMillis()
        val updated = proposal.copy(
            status = "IMPLEMENTED",
            implementationCompletedAt = now
        )
        proposalDao.insert(updated)
        historyDao.insert(
            ProposalHistoryEntity(
                proposalId = proposalId,
                changeType = "COMPLETE_IMPL",
                changedAt = now,
                changedBy = changedBy,
                notes = notes
            )
        )
        return true
    }

    suspend fun rollbackProposal(proposalId: Long, changedBy: String = "owner", notes: String = ""): Boolean {
        val proposal = proposalDao.getById(proposalId) ?: return false
        val now = System.currentTimeMillis()
        val updated = proposal.copy(
            status = "REJECTED",
            rollbackTriggeredAt = now
        )
        proposalDao.insert(updated)
        historyDao.insert(
            ProposalHistoryEntity(
                proposalId = proposalId,
                changeType = "ROLLBACK",
                changedAt = now,
                changedBy = changedBy,
                notes = notes
            )
        )
        return true
    }

    suspend fun getProposalHistory(proposalId: Long): List<ProposalHistoryEntity> {
        return historyDao.getHistoryByProposalId(proposalId)
    }

    suspend fun getAllProposals(): List<ImprovementProposalEntity> {
        return proposalDao.getAll()
    }
}
