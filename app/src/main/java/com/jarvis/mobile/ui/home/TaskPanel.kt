package com.jarvis.mobile.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.mobile.data.local.entity.TaskEntity
import com.jarvis.mobile.domain.model.HomeActions
import com.jarvis.mobile.domain.model.HomeUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun TaskPanel(ui: HomeUiState, actions: HomeActions) {
    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item { SectionLabel("TÁC VỤ CHẠY NGẦM (${ui.tasks.size})") }

            if (ui.tasks.isEmpty()) {
                item {
                    Text(
                        "Chưa có tác vụ ngầm nào đang chạy.",
                        color = JC.TextDim,
                        fontSize = 13.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            items(ui.tasks, key = { "task-${it.id}" }) { task ->
                TaskRow(task = task)
            }
        }
    }
}

@Composable
private fun TaskRow(task: TaskEntity) {
    val dateFormat = remember { SimpleDateFormat("HH:mm:ss dd/MM", Locale.getDefault()) }
    val dateStr = dateFormat.format(Date(task.updatedAt))

    val statusColor = when (task.status) {
        "SUCCEEDED" -> JC.Green
        "RUNNING" -> JC.Blue
        "WAITING_APPROVAL" -> JC.Amber
        "FAILED" -> JC.Red
        else -> JC.TextDim
    }

    val statusIcon = when (task.status) {
        "SUCCEEDED" -> Icons.Filled.CheckCircle
        "RUNNING" -> Icons.Filled.PlayCircle
        "FAILED" -> Icons.Filled.Error
        else -> Icons.Filled.HourglassEmpty
    }

    Column(
        Modifier
            .fillMaxWidth()
            .background(JC.Card, RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                statusIcon,
                contentDescription = null,
                tint = statusColor,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                task.title,
                color = JC.TextMain,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Text(
                task.status,
                color = statusColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }

        if (task.status == "RUNNING" || task.progress in 1..99) {
            Spacer(Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                LinearProgressIndicator(
                    progress = { task.progress / 100f },
                    modifier = Modifier.weight(1f).height(6.dp),
                    color = JC.Blue,
                    trackColor = JC.ChipOff
                )
                Spacer(Modifier.width(8.dp))
                Text("${task.progress}%", color = JC.TextDim, fontSize = 11.sp)
            }
        }

        if (!task.result.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                "Kết quả: ${task.result}",
                color = JC.TextBody,
                fontSize = 12.sp
            )
        }

        Spacer(Modifier.height(4.dp))
        Text(
            "Cập nhật: $dateStr",
            color = JC.TextDim,
            fontSize = 11.sp
        )
    }
}
