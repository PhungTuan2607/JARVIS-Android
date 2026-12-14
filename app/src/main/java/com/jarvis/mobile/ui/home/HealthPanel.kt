package com.jarvis.mobile.ui.home

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.data.local.entity.CapabilityGapEntity
import com.jarvis.mobile.data.local.entity.ImprovementProposalEntity
import com.jarvis.mobile.data.local.entity.LogEntity
import com.jarvis.mobile.data.local.entity.SystemHealthSnapshot
import com.jarvis.mobile.domain.health.HealthMonitor
import com.jarvis.mobile.domain.health.HealthStatus
import com.jarvis.mobile.domain.model.HomeActions
import com.jarvis.mobile.domain.model.HomeUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HealthPanel(ui: HomeUiState, actions: HomeActions) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var snapshot by remember { mutableStateOf<SystemHealthSnapshot?>(null) }
    var gaps by remember { mutableStateOf<List<CapabilityGapEntity>>(emptyList()) }
    var proposals by remember { mutableStateOf<List<ImprovementProposalEntity>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }

    fun refreshData() {
        scope.launch(Dispatchers.IO) {
            isLoading = true
            try {
                val db = JarvisDatabase.getInstance(context)
                val monitor = HealthMonitor(context, db)
                val currentSnapshot = monitor.collectSnapshot()
                val detectedGaps = monitor.detectCapabilityGaps()
                val currentProposals = db.improvementProposalDao().getAll()

                withContext(Dispatchers.Main) {
                    snapshot = currentSnapshot
                    gaps = detectedGaps
                    proposals = currentProposals
                    isLoading = false
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    isLoading = false
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        refreshData()
    }

    val currentSnapshot = snapshot

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header & Refresh Button
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Favorite,
                        contentDescription = null,
                        tint = Color(0xFFEF4444),
                        modifier = Modifier.padding(end = 8.dp)
                    )
                    Text(
                        text = "Tự Chẩn Đoán & Sức Khỏe",
                        color = JC.TextMain,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                        onClick = {
                            scope.launch(Dispatchers.IO) {
                                isLoading = true
                                actions.onRunSelfDiagnosticsNow()
                                delay(800)
                                refreshData()
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "Đã hoàn thành chẩn đoán hệ thống!", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Text(text = "Chạy chẩn đoán ngay", fontSize = 11.sp, color = JC.TextMain)
                    }

                    Spacer(modifier = Modifier.width(4.dp))

                    IconButton(onClick = { refreshData() }) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh",
                            tint = JC.TextMain
                        )
                    }
                }
            }
        }

        // 1. Current Health Snapshot Card
        item {
            if (currentSnapshot != null) {
                HealthStatusCard(currentSnapshot)
            } else {
                Text(
                    text = if (isLoading) "Đang tải dữ liệu sức khỏe..." else "Chưa có dữ liệu snapshot",
                    color = JC.TextDim,
                    fontSize = 14.sp
                )
            }
        }

        // 2. Open Capability Gaps Section
        item {
            Text(
                text = "Lỗ Hổng Năng Lực (${gaps.size})",
                color = JC.TextMain,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 8.dp)
            )
        }

        if (gaps.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = JC.ChipOff),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = "Không phát hiện lỗ hổng năng lực nào trong 7 ngày qua.",
                        color = JC.TextDim,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        } else {
            itemsIndexed(gaps, key = { index, gap -> "gap_${gap.id}_$index" }) { _, gap ->
                CapabilityGapCard(gap)
            }
        }

        // 3. Improvement Proposals Section
        item {
            Text(
                text = "Đề Xuất Cải Tiến (${proposals.size})",
                color = JC.TextMain,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 12.dp)
            )
        }

        if (proposals.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = JC.ChipOff),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = "Chưa có đề xuất cải tiến nào đang chờ duyệt.",
                        color = JC.TextDim,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        } else {
            itemsIndexed(proposals, key = { index, proposal -> "proposal_${proposal.id}_$index" }) { _, proposal ->
                ProposalCard(
                    proposal = proposal,
                    onApprove = {
                        scope.launch(Dispatchers.IO) {
                            val db = JarvisDatabase.getInstance(context)
                            db.improvementProposalDao().updateStatus(proposal.id, "APPROVED", System.currentTimeMillis())
                            db.logDao().insert(
                                LogEntity(
                                    userId = "owner",
                                    action = "approve_proposal",
                                    details = "Chủ nhân đã DUYỆT đề xuất cải tiến '${proposal.title}'",
                                    riskLevel = 1,
                                    decision = "ALLOWED",
                                    result = "APPROVED"
                                )
                            )
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, "Đã duyệt đề xuất: ${proposal.title}", Toast.LENGTH_SHORT).show()
                                refreshData()
                            }
                        }
                    },
                    onReject = {
                        scope.launch(Dispatchers.IO) {
                            val db = JarvisDatabase.getInstance(context)
                            db.improvementProposalDao().updateStatus(proposal.id, "REJECTED", System.currentTimeMillis())
                            db.logDao().insert(
                                LogEntity(
                                    userId = "owner",
                                    action = "reject_proposal",
                                    details = "Chủ nhân đã TỪ CHỐI đề xuất cải tiến '${proposal.title}'",
                                    riskLevel = 1,
                                    decision = "DENIED",
                                    result = "REJECTED"
                                )
                            )
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, "Đã từ chối đề xuất: ${proposal.title}", Toast.LENGTH_SHORT).show()
                                refreshData()
                            }
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun HealthStatusCard(snapshot: SystemHealthSnapshot) {
    val statusColor = when (snapshot.healthStatus) {
        HealthStatus.HEALTHY -> Color(0xFF10B981)
        HealthStatus.DEGRADED -> Color(0xFFF59E0B)
        HealthStatus.UNHEALTHY -> Color(0xFFEF4444)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, statusColor.copy(alpha = 0.5f), RoundedCornerShape(14.dp)),
        colors = CardDefaults.cardColors(containerColor = JC.ChipOff),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Trạng thái Hệ Thống",
                    color = JC.TextMain,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )

                Box(
                    modifier = Modifier
                        .background(statusColor.copy(alpha = 0.2f), RoundedCornerShape(20.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = snapshot.healthStatus.name,
                        color = statusColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                MetricItem("RAM", "${snapshot.ramUsedMb} / ${snapshot.ramTotalMb} MB")
                MetricItem("Pin", "${snapshot.batteryPercent}%")
                MetricItem("Nhiệt độ", "Level ${snapshot.thermalStatus}")
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                MetricItem("Mạng", snapshot.networkStatus)
                MetricItem("Provider", snapshot.activeProvider)
                MetricItem("Lỗi 24h", String.format(Locale.getDefault(), "%.1f%%", snapshot.errorRate * 100))
            }

            val formattedError = formatLastError(snapshot.lastError)
            if (formattedError.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Lỗi gần nhất: $formattedError",
                    color = Color(0xFFEF4444),
                    fontSize = 11.sp,
                    maxLines = 3
                )
            }
        }
    }
}

internal fun formatLastError(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""

    if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
        try {
            val json = JSONObject(trimmed)
            val errorObj = json.optJSONObject("error")
            val code = errorObj?.optString("code", "") ?: json.optString("code", "")
            val message = errorObj?.optString("message", "")
                ?: json.optString("message", json.optString("answer", json.optString("details", "")))

            val readableCode = when (code) {
                "invalid_params" -> "Tham số không hợp lệ"
                "permission_denied" -> "Từ chối quyền"
                "policy_denied" -> "Chính sách an toàn từ chối"
                else -> code
            }

            if (readableCode.isNotBlank() && message.isNotBlank()) {
                return "$readableCode: $message"
            } else if (message.isNotBlank()) {
                return "Lỗi: $message"
            } else if (readableCode.isNotBlank()) {
                return "Lỗi: $readableCode"
            }
        } catch (_: Exception) {
            // Fallback to raw string
        }
    }

    return if (trimmed.length > 120) trimmed.take(120) + "..." else trimmed
}

@Composable
private fun MetricItem(label: String, value: String) {
    Column {
        Text(text = label, color = JC.TextDim, fontSize = 11.sp)
        Text(text = value, color = JC.TextMain, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun CapabilityGapCard(gap: CapabilityGapEntity) {
    val severityColor = when (gap.severity.uppercase()) {
        "HIGH", "CRITICAL" -> Color(0xFFEF4444)
        "MEDIUM" -> Color(0xFFF59E0B)
        else -> Color(0xFF3B82F6)
    }

    val dateFormat = SimpleDateFormat("HH:mm dd/MM", Locale.getDefault())
    val formattedTime = dateFormat.format(Date(gap.lastOccurredAt))

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = JC.ChipOff),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = gap.capabilityName.ifBlank { "Gap #${gap.id}" },
                    color = JC.TextMain,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )

                Box(
                    modifier = Modifier
                        .background(severityColor.copy(alpha = 0.2f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = gap.severity,
                        color = severityColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Text(text = gap.description, color = JC.TextMain, fontSize = 12.sp)

            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(text = "Tần suất: ${gap.frequency} lần", color = JC.TextDim, fontSize = 11.sp)
                Text(text = "Gần nhất: $formattedTime", color = JC.TextDim, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun ProposalCard(
    proposal: ImprovementProposalEntity,
    onApprove: () -> Unit,
    onReject: () -> Unit
) {
    val statusColor = when (proposal.status.uppercase()) {
        "APPROVED" -> Color(0xFF10B981)
        "REJECTED" -> Color(0xFFEF4444)
        "IMPLEMENTED" -> Color(0xFF3B82F6)
        else -> Color(0xFFF59E0B)
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = JC.ChipOff),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = proposal.title,
                    color = JC.TextMain,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )

                Box(
                    modifier = Modifier
                        .background(statusColor.copy(alpha = 0.2f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = proposal.status,
                        color = statusColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(text = proposal.description, color = JC.TextMain, fontSize = 12.sp)

            Spacer(modifier = Modifier.height(6.dp))
            Text(text = "Tác động (Impact): ${proposal.impact}", color = JC.TextDim, fontSize = 11.sp)
            Text(text = "Kế hoạch Test: ${proposal.testPlan}", color = JC.TextDim, fontSize = 11.sp)
            Text(text = "Rollback: ${proposal.rollbackPlan}", color = JC.TextDim, fontSize = 11.sp)

            if (proposal.status == "PENDING") {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    OutlinedButton(
                        onClick = onReject,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFEF4444)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.height(36.dp)
                    ) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                        Text(text = "Từ chối", fontSize = 12.sp)
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Button(
                        onClick = onApprove,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.height(36.dp)
                    ) {
                        Icon(imageVector = Icons.Default.Check, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                        Text(text = "Duyệt", fontSize = 12.sp, color = Color.White)
                    }
                }
            }
        }
    }
}
