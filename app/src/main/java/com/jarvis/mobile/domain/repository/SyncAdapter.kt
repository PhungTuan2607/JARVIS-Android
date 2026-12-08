package com.jarvis.mobile.domain.repository

/**
 * SyncAdapter Extension Point (Section B2.17.3 of V2.0 Spec).
 * Extension point for cloud/remote sync implementation in future releases.
 */
interface SyncAdapter {
    suspend fun push()
    suspend fun pull()
    suspend fun sync()
}
