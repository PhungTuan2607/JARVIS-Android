package com.jarvis.mobile.ui.home

import android.content.Intent
import android.provider.Settings
import android.util.Log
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
import androidx.compose.material.icons.filled.AutoMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.mobile.automation.ShizukuManager
import com.jarvis.mobile.automation.ShizukuStatus
import com.jarvis.mobile.data.local.entity.WorkflowEntity
import com.jarvis.mobile.domain.model.HomeActions
import com.jarvis.mobile.domain.model.HomeUiState
import kotlinx.coroutines.launch

@Composable
internal fun AutomationPanel(ui: HomeUiState, actions: HomeActions) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val shizukuStatus by ShizukuManager.statusFlow.collectAsState()
    val lastError by ShizukuManager.lastErrorFlow.collectAsState()

    LaunchedEffect(Unit) {
        ShizukuManager.updateStatus(context)
    }

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val (shizukuBtnText, shizukuBtnColor, shizukuBtnIcon) = when (shizukuStatus) {
                ShizukuStatus.CONNECTED -> Triple("Đồng bộ Shizuku Manager", JC.ChipOn, Icons.Filled.Refresh)
                ShizukuStatus.NEED_SYNC, ShizukuStatus.PERMISSION_DENIED -> Triple("Cấp quyền Shizuku (Mở hộp thoại)", JC.Blue, Icons.Filled.VpnKey)
                ShizukuStatus.NOT_RUNNING -> Triple("Mở Shizuku", JC.Blue, Icons.Filled.Terminal)
                ShizukuStatus.NOT_INSTALLED -> Triple("Cài đặt Shizuku", JC.Blue, Icons.Filled.Terminal)
            }

            Button(
                onClick = {
                    try {
                        Log.i("ShizukuDebug", "[stage=ui_panel_click] User clicked primary Shizuku button (status=$shizukuStatus). ${ShizukuManager.getContextStateSummary(context)}")
                        when (shizukuStatus) {
                            ShizukuStatus.CONNECTED, ShizukuStatus.NEED_SYNC, ShizukuStatus.PERMISSION_DENIED -> {
                                Log.i("ShizukuDebug", "[stage=ui_panel_click] Calling ShizukuManager.requestPermissionForce()...")
                                ShizukuManager.requestPermissionForce()
                            }
                            ShizukuStatus.NOT_RUNNING, ShizukuStatus.NOT_INSTALLED -> {
                                Log.i("ShizukuDebug", "[stage=ui_panel_click] Calling openShizukuApp()...")
                                ShizukuManager.openShizukuApp(context)
                            }
                        }
                    } catch (t: Throwable) {
                        Log.e("ShizukuDebug", "[stage=ui_panel_click] Exception on Shizuku button click: ${t.javaClass.name}: ${t.message}", t)
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = shizukuBtnColor,
                    contentColor = JC.TextMain
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Icon(
                    shizukuBtnIcon,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(shizukuBtnText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Button(
                    onClick = {
                        try {
                            Log.i("ShizukuDebug", "[stage=ui_panel_click] User clicked 'Mở Shizuku'")
                            ShizukuManager.openShizukuApp(context)
                        } catch (t: Throwable) {
                            Log.e("ShizukuDebug", "[stage=ui_panel_click] Exception opening Shizuku app: ${t.message}", t)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = JC.ChipOn, contentColor = JC.TextMain),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Filled.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Mở Shizuku", fontSize = 11.sp)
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
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Filled.Notifications, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Quyền đọc thông báo", fontSize = 11.sp)
                }
            }
        }

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item { SectionLabel("ĐIỀU KHIỂN TỰ ĐỘNG (SHIZUKU / ADB SHELL)") }

            item {
                val (statusTitle, statusColor, descText) = when (shizukuStatus) {
                    ShizukuStatus.CONNECTED -> Triple(
                        "Shizuku: Đã ủy quyền (qua Shizuku)",
                        JC.Green,
                        "Dịch vụ Shizuku đang chạy (uid=2000 shell). Lưu ý: nếu quyền API_V23 được bật trực tiếp trong Settings Android, shizuku_server sẽ auto-grant và không mở dialog nên danh sách 'Quản lí ứng dụng' trong Shizuku Manager có thể trống."
                    )
                    ShizukuStatus.NEED_SYNC -> Triple(
                        "Chưa ủy quyền qua Shizuku Manager",
                        JC.BlueLight,
                        "Shizuku daemon đang trả trạng thái GRANTED trong bộ nhớ nhưng chưa đồng bộ qua hộp thoại ở phiên này. Vui lòng bấm 'Cấp quyền Shizuku (Mở hộp thoại)' để Shizuku Manager ghi nhận ứng dụng."
                    )
                    ShizukuStatus.PERMISSION_DENIED -> Triple(
                        "Chưa ủy quyền qua Shizuku Manager",
                        JC.BlueLight,
                        "Dịch vụ Shizuku đang chạy trên thiết bị nhưng JARVIS chưa được cấp quyền qua hộp thoại Shizuku. Vui lòng bấm 'Cấp quyền Shizuku (Mở hộp thoại)'."
                    )
                    ShizukuStatus.NOT_RUNNING -> Triple(
                        "Shizuku chưa chạy",
                        JC.TextDim,
                        "Shizuku không cần Internet nhưng cần bật Wireless Debugging / Wi-Fi hotspot hoặc ADB để khởi động server (hoặc mở app Shizuku để khởi động lại server)."
                    )
                    ShizukuStatus.NOT_INSTALLED -> Triple(
                        "Shizuku chưa cài đặt",
                        JC.TextDim,
                        "Chưa tìm thấy ứng dụng Shizuku trên máy. Cài đặt Shizuku để JARVIS điều khiển thiết bị an toàn, không bị app ngân hàng chặn."
                    )
                }

                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(JC.Card, RoundedCornerShape(12.dp))
                        .padding(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.Terminal,
                            contentDescription = null,
                            tint = statusColor,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = statusTitle,
                                color = statusColor,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = descText,
                                color = JC.TextBody,
                                fontSize = 12.sp
                            )
                        }
                    }

                    if (!lastError.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = lastError.orEmpty(),
                            color = JC.Red,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    if (shizukuStatus == ShizukuStatus.CONNECTED || shizukuStatus == ShizukuStatus.NEED_SYNC) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (shizukuStatus == ShizukuStatus.CONNECTED) {
                                Button(
                                    onClick = {
                                        scope.launch {
                                            val res = ShizukuManager.testShellPermission()
                                            Log.i("ShizukuDebug", "[stage=ui_panel_click] testShellPermission exitCode=${res.exitCode} out='${res.output}' err='${res.error}'")
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = JC.ChipOn, contentColor = JC.TextMain),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                                ) {
                                    Text("Kiểm tra shell (id)", fontSize = 11.sp)
                                }
                            }
                            Button(
                                onClick = {
                                    ShizukuManager.resetPermissionSync(context)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = JC.ChipOff, contentColor = JC.TextBody),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Text("Reset đồng bộ", fontSize = 11.sp)
                            }
                        }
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
