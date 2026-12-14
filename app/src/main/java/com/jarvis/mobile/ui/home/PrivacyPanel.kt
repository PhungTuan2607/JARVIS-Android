package com.jarvis.mobile.ui.home

import android.content.Context
import android.content.Intent
import android.provider.Settings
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0D1117))
            .padding(16.dp)
    ) {
        // Notification Listener Permission Status Card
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

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "Danh sách ứng dụng cho phép lọc thông báo:",
            color = Color(0xFF8B949E),
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium
        )

        Spacer(modifier = Modifier.height(8.dp))

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize()
        ) {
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
}
