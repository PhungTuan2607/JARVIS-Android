package com.jarvis.mobile.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.mobile.data.local.entity.TaskEntity
import com.jarvis.mobile.domain.model.HomeActions
import com.jarvis.mobile.domain.model.HomeUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val FINISHED_STATUSES = setOf("SUCCEEDED", "FAILED", "CANCELLED")

@Composable
internal fun TaskPanel(ui: HomeUiState, actions: HomeActions) {
    val hasFinished = ui.tasks.any { it.status in FINISHED_STATUSES }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, end = 4.dp, top = 12.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "TIẾN TRÌNH NGẦM (${ui.tasks.size})",
                        color = JC.TextDim,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        letterSpacing = 2.sp,
                        modifier = Modifier.weight(1f)
                    )
                    if (hasFinished) {
                        Text(
                            "Dọn xong",
                            color = JC.BlueLight,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .background(JC.ChipOff, RoundedCornerShape(8.dp))
                                .border(1.dp, JC.Line, RoundedCornerShape(8.dp))
                                .clickable(onClick = actions::onClearFinishedTasks)
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            if (ui.tasks.isEmpty()) {
                item {
                    Text(
                        "Chưa có tiến trình ngầm nào đang chạy.",
                        color = JC.TextDim,
                        fontSize = 13.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            items(ui.tasks, key = { "task-${it.id}" }) { task ->
                TaskRow(
                    task = task,
                    onCancel = { actions.onCancelTask(task.id) },
                    onDelete = { actions.onDeleteTask(task.id) }
                )
            }
        }
    }
}

@Composable
private fun TaskRow(
    task: TaskEntity,
    onCancel: () -> Unit,
    onDelete: () -> Unit
) {
    val dateFormat = remember { SimpleDateFormat("HH:mm:ss dd/MM", Locale.getDefault()) }
    val dateStr = dateFormat.format(Date(task.updatedAt))
    val isFinished = task.status in FINISHED_STATUSES

    val statusColor = when (task.status) {
        "SUCCEEDED" -> JC.Green
        "RUNNING" -> JC.Blue
        "WAITING_APPROVAL" -> JC.Amber
        "FAILED" -> JC.Red
        "CANCELLED" -> JC.Off
        else -> JC.TextDim
    }

    val statusIcon = when (task.status) {
        "SUCCEEDED" -> Icons.Filled.CheckCircle
        "RUNNING" -> Icons.Filled.PlayCircle
        "FAILED" -> Icons.Filled.Error
        "CANCELLED" -> Icons.Filled.Cancel
        else -> Icons.Filled.HourglassEmpty
    }

    Column(
        Modifier
            .fillMaxWidth()
            .background(JC.Card, RoundedCornerShape(12.dp))
            .border(1.dp, JC.CardBorder, RoundedCornerShape(12.dp))
            .padding(start = 12.dp, top = 10.dp, end = 6.dp, bottom = 10.dp)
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
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
            if (isFinished) {
                IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = "Xóa tiến trình",
                        tint = JC.IconDim,
                        modifier = Modifier.size(18.dp)
                    )
                }
            } else {
                IconButton(onClick = onCancel, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "Hủy tiến trình",
                        tint = JC.RedDim,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        if (task.status == "RUNNING" || task.progress in 1..99) {
            Spacer(Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(end = 6.dp)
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
                fontSize = 12.sp,
                modifier = Modifier.padding(end = 6.dp)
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
