package com.jarvis.mobile.ui.home

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.jarvis.mobile.data.local.entity.ProposalHistoryEntity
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

    var selectedHistoryProposal by remember { mutableStateOf<ImprovementProposalEntity?>(null) }

    fun refreshData(includeLists: Boolean = true) {
        scope.launch(Dispatchers.IO) {
            isLoading = true
            try {
                val db = JarvisDatabase.getInstance(context)
                val monitor = HealthMonitor(context, db)
                val currentSnapshot = monitor.collectSnapshot()
                if (includeLists) {
                    val detectedGaps = monitor.detectCapabilityGaps()
                    val currentProposals = db.improvementProposalDao().getAll()
                    withContext(Dispatchers.Main) {
                        snapshot = currentSnapshot
                        gaps = detectedGaps
                        proposals = currentProposals
                        isLoading = false
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        snapshot = currentSnapshot
                        isLoading = false
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    isLoading = false
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        var tick = 0
        while (true) {
            refreshData(includeLists = (tick % 4 == 0))
            tick++
            delay(2500L)
        }
    }

    val currentSnapshot = snapshot ?: ui.healthSnapshot

    val pendingList = proposals.filter { it.status == "PENDING" }
    val approvedList = proposals.filter { it.status == "APPROVED" }
    val implementingList = proposals.filter { it.status == "IMPLEMENTING" }
    val implementedList = proposals.filter { it.status == "IMPLEMENTED" }
    val rejectedList = proposals.filter { it.status == "REJECTED" }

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
                        tint = JC.Red,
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
                    Row(
                        modifier = Modifier
                            .background(JC.Green.copy(alpha = 0.16f), RoundedCornerShape(20.dp))
                            .border(1.dp, JC.Green.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .background(JC.Green, RoundedCornerShape(50))
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "LIVE",
                            color = JC.Green,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(modifier = Modifier.width(4.dp))

                    IconButton(onClick = { refreshData(includeLists = true) }) {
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
            HealthStatusCard(currentSnapshot)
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
                text = "Đề Xuất Cải Tiến Advanced (${proposals.size})",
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
                        text = "Chưa có đề xuất cải tiến nào.",
                        color = JC.TextDim,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        } else {
            // Grouped Rendering: PENDING -> APPROVED -> IMPLEMENTING -> IMPLEMENTED -> REJECTED
            val groupedProposals = pendingList + approvedList + implementingList + implementedList + rejectedList
            itemsIndexed(groupedProposals, key = { index, proposal -> "proposal_${proposal.id}_$index" }) { _, proposal ->
                ProposalCard(
                    proposal = proposal,
                    actions = actions,
                    onRefresh = { refreshData() },
                    onShowHistory = { selectedHistoryProposal = proposal }
                )
            }
        }
    }

    selectedHistoryProposal?.let { proposal ->
        ProposalHistoryDialog(
            proposal = proposal,
            actions = actions,
            onDismiss = { selectedHistoryProposal = null }
        )
    }
}

@Composable
private fun HealthStatusCard(snapshot: SystemHealthSnapshot) {
    val statusColor = when (snapshot.healthStatus) {
        HealthStatus.HEALTHY -> JC.Green
        HealthStatus.DEGRADED -> JC.Amber
        HealthStatus.UNHEALTHY -> JC.Red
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
                val batteryText = if (snapshot.isCharging) "${snapshot.batteryPercent}% (đang sạc)" else "${snapshot.batteryPercent}%"
                MetricItem("Pin", batteryText)
                MetricItem("Nhiệt độ", getThermalDescription(snapshot.thermalStatus))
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
                    color = JC.Red,
                    fontSize = 11.sp,
                    maxLines = 3
                )
            }
        }
    }
}

internal fun getThermalDescription(thermalStatus: Int): String {
    val desc = when (thermalStatus) {
        0 -> "Bình thường"
        1 -> "Nhẹ"
        2 -> "Ấm"
        3 -> "Ấm cao"
        4 -> "Nóng"
        5 -> "Rất nóng"
        6 -> "Nguy hiểm"
        else -> "Bình thường"
    }
    return "Level $thermalStatus - $desc"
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
        "HIGH", "CRITICAL" -> JC.Red
        "MEDIUM" -> JC.Amber
        else -> JC.Blue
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
    actions: HomeActions,
    onRefresh: () -> Unit,
    onShowHistory: () -> Unit
) {
    val context = LocalContext.current
    var isExpanded by remember { mutableStateOf(false) }

    val statusColor = when (proposal.status.uppercase()) {
        "APPROVED" -> JC.Green
        "IMPLEMENTING" -> JC.Teal
        "IMPLEMENTED" -> JC.Purple
        "REJECTED" -> JC.Red
        else -> JC.Amber // PENDING
    }

    val evidenceSummary = remember(proposal.evidenceJson) {
        try {
            if (proposal.evidenceJson.startsWith("{")) {
                val json = JSONObject(proposal.evidenceJson)
                val cap = json.optString("capabilityName", "")
                val freq = json.optInt("frequency", 0)
                val sev = json.optString("severity", "")
                "Bằng chứng: '$cap' (lỗi $freq lần, mức $sev)"
            } else proposal.evidenceJson
        } catch (_: Exception) {
            proposal.evidenceJson
        }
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = proposal.title,
                        color = JC.TextMain,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "v${proposal.version}",
                        color = JC.TextDim,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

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

            if (evidenceSummary.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(text = evidenceSummary, color = JC.BlueLight, fontSize = 11.sp)
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(text = "Tác động (Impact): ${proposal.impact}", color = JC.TextDim, fontSize = 11.sp)

            if (isExpanded) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(text = "Kế hoạch Test: ${proposal.testPlan}", color = JC.TextBody, fontSize = 11.sp)
                Text(text = "Phương án Rollback: ${proposal.rollbackPlan}", color = JC.TextBody, fontSize = 11.sp)
                if (proposal.requiredPermissions.isNotBlank() && proposal.requiredPermissions != "None") {
                    Text(text = "Quyền yêu cầu: ${proposal.requiredPermissions}", color = JC.TextBody, fontSize = 11.sp)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isExpanded) "Thu gọn ▲" else "Xem thêm ▼",
                    color = JC.TextDim,
                    fontSize = 11.sp,
                    modifier = Modifier
                        .clickable { isExpanded = !isExpanded }
                        .padding(vertical = 4.dp)
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    when (proposal.status.uppercase()) {
                        "PENDING" -> {
                            OutlinedButton(
                                onClick = {
                                    actions.onRejectProposal(proposal.id) {
                                        Toast.makeText(context, "Đã từ chối đề xuất", Toast.LENGTH_SHORT).show()
                                        onRefresh()
                                    }
                                },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = JC.Red),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.height(42.dp)
                            ) {
                                Icon(imageVector = Icons.Default.Close, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(2.dp))
                                Text(text = "Từ chối", fontSize = 11.sp)
                            }

                            Spacer(modifier = Modifier.width(6.dp))

                            Button(
                                onClick = {
                                    actions.onApproveProposal(proposal.id) {
                                        Toast.makeText(context, "Đã duyệt đề xuất", Toast.LENGTH_SHORT).show()
                                        onRefresh()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = JC.Green),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.height(42.dp)
                            ) {
                                Icon(imageVector = Icons.Default.Check, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(2.dp))
                                Text(text = "Duyệt", fontSize = 11.sp, color = Color.White)
                            }
                        }

                        "APPROVED" -> {
                            OutlinedButton(
                                onClick = {
                                    actions.onRollbackProposal(proposal.id) {
                                        Toast.makeText(context, "Đã rollback đề xuất", Toast.LENGTH_SHORT).show()
                                        onRefresh()
                                    }
                                },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = JC.Red),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.height(42.dp)
                            ) {
                                Icon(imageVector = Icons.AutoMirrored.Filled.Undo, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(2.dp))
                                Text(text = "Rollback", fontSize = 11.sp)
                            }

                            Spacer(modifier = Modifier.width(6.dp))

                            Button(
                                onClick = {
                                    actions.onStartImplementation(proposal.id) {
                                        Toast.makeText(context, "Bắt đầu triển khai", Toast.LENGTH_SHORT).show()
                                        onRefresh()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = JC.Teal),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.height(42.dp)
                            ) {
                                Icon(imageVector = Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(2.dp))
                                Text(text = "Bắt đầu triển khai", fontSize = 11.sp, color = Color.White)
                            }
                        }

                        "IMPLEMENTING" -> {
                            OutlinedButton(
                                onClick = {
                                    actions.onRollbackProposal(proposal.id) {
                                        Toast.makeText(context, "Đã rollback đề xuất", Toast.LENGTH_SHORT).show()
                                        onRefresh()
                                    }
                                },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = JC.Red),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.height(42.dp)
                            ) {
                                Icon(imageVector = Icons.AutoMirrored.Filled.Undo, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(2.dp))
                                Text(text = "Rollback", fontSize = 11.sp)
                            }

                            Spacer(modifier = Modifier.width(6.dp))

                            Button(
                                onClick = {
                                    actions.onCompleteImplementation(proposal.id) {
                                        Toast.makeText(context, "Đã hoàn thành triển khai", Toast.LENGTH_SHORT).show()
                                        onRefresh()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = JC.Purple),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.height(42.dp)
                            ) {
                                Icon(imageVector = Icons.Default.Done, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(2.dp))
                                Text(text = "Đã triển khai xong", fontSize = 11.sp, color = Color.White)
                            }
                        }

                        else -> { // IMPLEMENTED or REJECTED
                            OutlinedButton(
                                onClick = onShowHistory,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.height(42.dp)
                            ) {
                                Icon(imageVector = Icons.Default.History, contentDescription = null, modifier = Modifier.size(14.dp), tint = JC.TextMain)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(text = "Xem lịch sử", fontSize = 11.sp, color = JC.TextMain)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProposalHistoryDialog(
    proposal: ImprovementProposalEntity,
    actions: HomeActions,
    onDismiss: () -> Unit
) {
    var historyList by remember { mutableStateOf<List<ProposalHistoryEntity>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    val dateFormat = remember { SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()) }

    LaunchedEffect(proposal.id) {
        actions.onGetProposalHistory(proposal.id) { list ->
            historyList = list
            isLoading = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Lịch sử đề xuất #${proposal.id}", color = JC.TextMain, fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text("Tiêu đề: ${proposal.title}", color = JC.TextMain, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Spacer(modifier = Modifier.height(8.dp))

                if (isLoading) {
                    Text("Đang tải lịch sử...", color = JC.TextDim, fontSize = 13.sp)
                } else if (historyList.isEmpty()) {
                    Text("Chưa có lịch sử thay đổi.", color = JC.TextDim, fontSize = 13.sp)
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(260.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(historyList) { item ->
                            val typeColor = when (item.changeType) {
                                "CREATED" -> JC.Blue
                                "APPROVED" -> JC.Green
                                "START_IMPL" -> JC.Teal
                                "COMPLETE_IMPL" -> JC.Purple
                                "ROLLBACK", "REJECTED" -> JC.Red
                                else -> JC.TextMain
                            }
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = JC.ChipOff),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Column(modifier = Modifier.padding(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = item.changeType,
                                            color = typeColor,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = dateFormat.format(Date(item.changedAt)),
                                            color = JC.TextDim,
                                            fontSize = 11.sp
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "Người thực hiện: ${item.changedBy}",
                                        color = JC.TextBody,
                                        fontSize = 11.sp
                                    )
                                    if (item.notes.isNotBlank()) {
                                        Text(
                                            text = "Ghi chú: ${item.notes}",
                                            color = JC.TextDim,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Đóng", color = JC.TextMain)
            }
        },
        containerColor = JC.Card
    )
}
