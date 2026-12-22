package com.jarvis.mobile.ui.home

import android.content.Intent
import android.provider.Settings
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
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.AutoMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.mobile.automation.JarvisAccessibilityService
import com.jarvis.mobile.data.local.entity.WorkflowEntity
import com.jarvis.mobile.domain.model.HomeActions
import com.jarvis.mobile.domain.model.HomeUiState

@Composable
internal fun AutomationPanel(ui: HomeUiState, actions: HomeActions) {
    val context = LocalContext.current
    val isAccessibilityEnabled = remember(ui) {
        JarvisAccessibilityService.isServiceEnabled(context)
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    try {
                        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(intent)
                    } catch (_: Exception) {}
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isAccessibilityEnabled) JC.ChipOn else JC.Blue,
                    contentColor = JC.TextMain
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Filled.TouchApp, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Bật điều khiển điện thoại", fontSize = 12.sp)
            }

            Button(
                onClick = {
                    try {
                        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(intent)
                    } catch (_: Exception) {}
                },
                colors = ButtonDefaults.buttonColors(containerColor = JC.ChipOn, contentColor = JC.TextMain),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Filled.Notifications, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Cấp quyền đọc thông báo", fontSize = 12.sp)
            }
        }

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item { SectionLabel("ĐIỀU KHIỂN TRỢ NĂNG (ACCESSIBILITY)") }

            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(JC.Card, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Filled.AccessibilityNew,
                        contentDescription = null,
                        tint = if (isAccessibilityEnabled) JC.Green else JC.IconDim,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = if (isAccessibilityEnabled) "Dịch vụ trợ năng: ĐÃ BẬT" else "Dịch vụ trợ năng: CHƯA BẬT",
                            color = if (isAccessibilityEnabled) JC.Green else JC.TextDim,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "Cho phép JARVIS tự động thực hiện thao tác cảm ứng theo lệnh thoại.",
                            color = JC.TextBody,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(JC.Card, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Xác nhận trước khi gửi / xóa",
                            color = JC.TextMain,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Hỏi ý kiến ngài trước khi thực hiện các hành động nhạy cảm",
                            color = JC.TextBody,
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = ui.isAutomationConfirmationEnabled,
                        onCheckedChange = { isChecked ->
                            actions.onToggleAutomationConfirmation(isChecked)
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = JC.Bg,
                            checkedTrackColor = JC.Blue,
                            uncheckedThumbColor = JC.TextDim,
                            uncheckedTrackColor = JC.ChipOff
                        )
                    )
                }
            }

            item { SectionLabel("QUY TRÌNH TỰ ĐỘNG HÓA (${ui.workflows.size})") }

            if (ui.workflows.isEmpty()) {
                item {
                    Text(
                        "Chưa có quy trình tự động hóa nào. Bạn có thể yêu cầu JARVIS tạo quy trình mới (ví dụ: 'Mỗi sáng 8h, tóm tắt tin tức').",
                        color = JC.TextDim,
                        fontSize = 13.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            items(ui.workflows, key = { "wf-${it.id}" }) { workflow ->
                WorkflowRow(workflow = workflow, actions = actions)
            }
        }
    }
}

@Composable
private fun WorkflowRow(workflow: WorkflowEntity, actions: HomeActions) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(JC.Card, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Filled.AutoMode,
            contentDescription = null,
            tint = if (workflow.isEnabled) JC.Blue else JC.IconDim,
            modifier = Modifier.size(24.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(workflow.name, color = JC.TextMain, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(8.dp))
                Text("(${workflow.cronExpression})", color = JC.BlueLight, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Text(workflow.promptTemplate, color = JC.TextBody, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
        }
        Switch(
            checked = workflow.isEnabled,
            onCheckedChange = { isChecked -> actions.onToggleWorkflow(workflow.id, isChecked) },
            colors = SwitchDefaults.colors(
                checkedThumbColor = JC.Bg,
                checkedTrackColor = JC.Blue,
                uncheckedThumbColor = JC.TextDim,
                uncheckedTrackColor = JC.ChipOff
            )
        )
        IconButton(onClick = { actions.onDeleteWorkflow(workflow.id) }) {
            Icon(Icons.Filled.Delete, contentDescription = "Xóa tự động hóa", tint = JC.IconDim)
        }
    }
}
