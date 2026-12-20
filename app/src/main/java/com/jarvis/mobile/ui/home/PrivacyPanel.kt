package com.jarvis.mobile.ui.home

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.health.connect.client.PermissionController
import com.jarvis.mobile.domain.health.HealthConnectManager
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.mobile.domain.model.HomeActions
import com.jarvis.mobile.domain.model.HomeUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class PrivacyAppInfo(
    val packageName: String,
    val name: String,
    val category: String
)

val POPULAR_APPS = listOf(
    PrivacyAppInfo("com.zing.zalo", "Zalo", "App nhắn tin"),
    PrivacyAppInfo("com.facebook.orca", "Facebook Messenger", "App nhắn tin"),
    PrivacyAppInfo("org.telegram.messenger", "Telegram", "App nhắn tin"),
    PrivacyAppInfo("com.whatsapp", "WhatsApp", "App nhắn tin"),
    PrivacyAppInfo("com.google.android.apps.messaging", "Tin nhắn SMS", "App nhắn tin"),
    PrivacyAppInfo("com.VCB", "Vietcombank", "Ngân hàng"),
    PrivacyAppInfo("com.techncombank.bbs", "Techcombank", "Ngân hàng"),
    PrivacyAppInfo("com.mbmobile", "MB Bank", "Ngân hàng"),
    PrivacyAppInfo("com.mservice.momopay", "Ví MoMo", "Ví điện tử")
)

fun isNotificationServiceEnabled(context: Context): Boolean {
    val pkgName = context.packageName
    val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
    return flat != null && flat.contains(pkgName)
}

@Composable
fun PrivacyPanel(ui: HomeUiState, actions: HomeActions) {
    val context = LocalContext.current
    val isGranted by remember { mutableStateOf(isNotificationServiceEnabled(context)) }
    val dateFormat = remember { SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault()) }

    val (startHour, endHour) = ui.quietHours

    val healthConnectManager = remember(context) { HealthConnectManager(context) }
    val requestPermissionActivityContract = remember { PermissionController.createRequestPermissionResultContract() }
    val healthPermissionLauncher = rememberLauncherForActivityResult(
        contract = requestPermissionActivityContract
    ) {
        actions.onRefreshHealthConnectStatus()
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0D1117))
            .padding(16.dp),
        contentPadding = PaddingValues(bottom = 80.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Notification Listener Permission Status Card
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF161B22), shape = RoundedCornerShape(12.dp))
                    .border(1.dp, Color(0xFF30363D), shape = RoundedCornerShape(12.dp))
                    .padding(16.dp)
            ) {
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Shield,
                                contentDescription = null,
                                tint = Color(0xFF58A6FF),
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Trung tâm Quyền riêng tư",
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (isGranted) Icons.Default.CheckCircle else Icons.Default.Warning,
                            contentDescription = null,
                            tint = if (isGranted) Color(0xFF3FB950) else Color(0xFFF85149),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isGranted) "Quyền đọc thông báo: Đã cấp" else "Quyền đọc thông báo: Chưa cấp",
                            color = if (isGranted) Color(0xFF3FB950) else Color(0xFFF85149),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Button(
                        onClick = {
                            val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                            context.startActivity(intent)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF238636)),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = Color.White
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Mở Cài đặt Quyền thông báo", color = Color.White, fontSize = 13.sp)
                    }
                }
            }
        }

        // 2. Health Connect Card
        item {
            val isAvailable = ui.isHealthConnectAvailable
            val isGranted = ui.isHealthConnectGranted
            val isEnabled = ui.isHealthConnectEnabled
            val summaryText = ui.healthSummaryText

            val statusText = when {
                !isAvailable -> "Không khả dụng trên thiết bị này"
                isGranted -> "Đã cấp quyền"
                else -> "Chưa cấp quyền"
            }
            val statusColor = when {
                !isAvailable -> Color(0xFFD29922)
                isGranted -> Color(0xFF3FB950)
                else -> Color(0xFFF85149)
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF161B22), shape = RoundedCornerShape(12.dp))
                    .border(1.dp, Color(0xFF30363D), shape = RoundedCornerShape(12.dp))
                    .padding(16.dp)
            ) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Favorite,
                                contentDescription = null,
                                tint = Color(0xFFEF4444),
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Health Connect",
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Switch(
                            checked = isEnabled,
                            onCheckedChange = { checked ->
                                actions.onToggleHealthConnect(checked)
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = Color(0xFF238636),
                                uncheckedThumbColor = Color(0xFF8B949E),
                                uncheckedTrackColor = Color(0xFF21262D)
                            )
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Cho phép đọc dữ liệu sức khỏe (bước chân, nhịp tim, giấc ngủ) từ Health Connect.",
                        color = Color(0xFF8B949E),
                        fontSize = 12.sp
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (isGranted) Icons.Default.CheckCircle else Icons.Default.Warning,
                            contentDescription = null,
                            tint = statusColor,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Trạng thái: $statusText",
                            color = statusColor,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    if (isAvailable && !isGranted) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = {
                                healthPermissionLauncher.launch(healthConnectManager.getRequiredPermissions())
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF238636)),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = Color.White
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Cấp quyền Health", color = Color.White, fontSize = 13.sp)
                        }
                    }

                    if (summaryText != null) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF0D1117), shape = RoundedCornerShape(8.dp))
                                .padding(10.dp)
                        ) {
                            Text(
                                text = summaryText,
                                color = Color(0xFF58A6FF),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }

        // 3. Quiet Hours Card
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF161B22), shape = RoundedCornerShape(12.dp))
                    .border(1.dp, Color(0xFF30363D), shape = RoundedCornerShape(12.dp))
                    .padding(16.dp)
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Schedule,
                            contentDescription = null,
                            tint = Color(0xFFA371F7),
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Khung giờ yên tĩnh (Quiet Hours)",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Tự động ẩn thông báo proactive không khẩn cấp từ ${String.format(Locale.getDefault(), "%02d:00", startHour)} đến ${String.format(Locale.getDefault(), "%02d:00", endHour)}.",
                        color = Color(0xFF8B949E),
                        fontSize = 13.sp
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Start Hour selector
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Bắt đầu: ", color = Color.White, fontSize = 13.sp)
                            IconButton(
                                onClick = {
                                    val newStart = if (startHour > 0) startHour - 1 else 23
                                    actions.onUpdateQuietHours(newStart, endHour)
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Text("<", color = Color(0xFF58A6FF), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            }
                            Text(
                                String.format(Locale.getDefault(), "%02d:00", startHour),
                                color = Color(0xFF58A6FF),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            IconButton(
                                onClick = {
                                    val newStart = (startHour + 1) % 24
                                    actions.onUpdateQuietHours(newStart, endHour)
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Text(">", color = Color(0xFF58A6FF), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        // End Hour selector
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Kết thúc: ", color = Color.White, fontSize = 13.sp)
                            IconButton(
                                onClick = {
                                    val newEnd = if (endHour > 0) endHour - 1 else 23
                                    actions.onUpdateQuietHours(startHour, newEnd)
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Text("<", color = Color(0xFF58A6FF), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            }
                            Text(
                                String.format(Locale.getDefault(), "%02d:00", endHour),
                                color = Color(0xFF58A6FF),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            IconButton(
                                onClick = {
                                    val newEnd = (endHour + 1) % 24
                                    actions.onUpdateQuietHours(startHour, newEnd)
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Text(">", color = Color(0xFF58A6FF), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        // 3. Calendar Triggers Card
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF161B22), shape = RoundedCornerShape(12.dp))
                    .border(1.dp, Color(0xFF30363D), shape = RoundedCornerShape(12.dp))
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CalendarMonth,
                            contentDescription = null,
                            tint = Color(0xFFD29922),
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Bật Calendar Triggers",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Tự động nhắc nhở trước 30 phút cho các sự kiện sắp diễn ra",
                                color = Color(0xFF8B949E),
                                fontSize = 12.sp
                            )
                        }
                    }

                    Switch(
                        checked = ui.isCalendarTriggersEnabled,
                        onCheckedChange = { checked ->
                            actions.onToggleCalendarTriggers(checked)
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = Color(0xFF238636),
                            uncheckedThumbColor = Color(0xFF8B949E),
                            uncheckedTrackColor = Color(0xFF21262D)
                        )
                    )
                }
            }
        }

        // 4. Proactive Audit Log Card
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF161B22), shape = RoundedCornerShape(12.dp))
                    .border(1.dp, Color(0xFF30363D), shape = RoundedCornerShape(12.dp))
                    .padding(16.dp)
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.History,
                            contentDescription = null,
                            tint = Color(0xFF58A6FF),
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Nhật ký Proactive Audit (10 gần nhất)",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    if (ui.proactiveAuditLogs.isEmpty()) {
                        Text(
                            text = "Chưa có nhật ký sự kiện proactive nào.",
                            color = Color(0xFF8B949E),
                            fontSize = 13.sp
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            ui.proactiveAuditLogs.take(10).forEach { log ->
                                val dateStr = dateFormat.format(Date(log.timestamp))
                                val isAllowed = log.decision == "ALLOWED"

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(Color(0xFF0D1117), shape = RoundedCornerShape(8.dp))
                                        .padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = log.action.removePrefix("PROACTIVE_"),
                                                color = Color.White,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = if (isAllowed) "TRIGGERED" else "SKIPPED",
                                                color = if (isAllowed) Color(0xFF3FB950) else Color(0xFFD29922),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        Text(
                                            text = log.details,
                                            color = Color(0xFF8B949E),
                                            fontSize = 12.sp,
                                            modifier = Modifier.padding(top = 2.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = dateStr,
                                        color = Color(0xFF8B949E),
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 5. Allowed Apps Header & List
        item {
            Text(
                text = "Danh sách ứng dụng cho phép lọc thông báo:",
                color = Color(0xFF8B949E),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
        }

        items(POPULAR_APPS) { app ->
            val isAllowed = ui.allowedApps.any { allowed -> app.packageName.lowercase().contains(allowed.lowercase()) }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF161B22), shape = RoundedCornerShape(8.dp))
                    .border(1.dp, Color(0xFF21262D), shape = RoundedCornerShape(8.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = app.name,
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "${app.category} • ${app.packageName}",
                        color = Color(0xFF8B949E),
                        fontSize = 12.sp
                    )
                }

                Switch(
                    checked = isAllowed,
                    onCheckedChange = { checked ->
                        actions.onToggleAllowedApp(app.packageName, checked)
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = Color(0xFF238636),
                        uncheckedThumbColor = Color(0xFF8B949E),
                        uncheckedTrackColor = Color(0xFF21262D)
                    )
                )
            }
        }
    }
}
