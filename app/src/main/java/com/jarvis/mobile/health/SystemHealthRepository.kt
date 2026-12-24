package com.jarvis.mobile.health

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Global Singleton Repository exposing Real-Time System Health Snapshot Flow.
 */
object SystemHealthRepository {

    private val _snapshotFlow = MutableStateFlow(HealthSnapshot())
    val snapshotFlow: StateFlow<HealthSnapshot> = _snapshotFlow.asStateFlow()

    fun updateSnapshot(snapshot: HealthSnapshot) {
        _snapshotFlow.value = snapshot
    }

    fun currentSnapshot(): HealthSnapshot = _snapshotFlow.value
}
