package com.jarvis.mobile.ui.home

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.mobile.data.local.entity.DocumentEntity
import com.jarvis.mobile.domain.model.HomeActions
import com.jarvis.mobile.domain.model.HomeUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun KnowledgeBasePanel(ui: HomeUiState, actions: HomeActions) {
    val context = LocalContext.current
    var documentToDelete by remember { mutableStateOf<DocumentEntity?>(null) }
    var documentForDetail by remember { mutableStateOf<DocumentEntity?>(null) }
    var isReindexingId by remember { mutableStateOf<Long?>(null) }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { actions.onImportDocument(it) }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Button(
                onClick = { filePickerLauncher.launch(arrayOf("text/plain", "application/pdf", "image/*")) },
                enabled = !ui.isKnowledgeProcessing,
                colors = ButtonDefaults.buttonColors(containerColor = JC.ChipOn, contentColor = JC.TextMain),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Nhập tài liệu (TXT, PDF, Ảnh)", fontSize = 14.sp)
            }

            if (ui.isKnowledgeProcessing) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = JC.TextMain,
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Đang xử lý...", color = JC.TextDim, fontSize = 12.sp)
                }
            }
        }

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item { SectionLabel("TÀI LIỆU CÁ NHÂN (${ui.documents.size})") }

            if (ui.documents.isEmpty()) {
                item {
                    Text(
                        "Chưa có tài liệu nào. Nhấn \"Nhập tài liệu\" để nạp tệp văn bản vào trí thức JARVIS.",
                        color = JC.TextDim,
                        fontSize = 13.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            items(ui.documents, key = { "doc-${it.id}" }) { doc ->
                DocumentRow(
                    doc = doc,
                    isReindexing = isReindexingId == doc.id,
                    onClick = { documentForDetail = doc },
                    onReindex = {
                        isReindexingId = doc.id
                        actions.onReindexDocument(doc.id) { success ->
                            isReindexingId = null
                            if (success) {
                                Toast.makeText(context, "Đã re-index thành công", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, "Không thể re-index tệp này", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    onDelete = { documentToDelete = doc }
                )
            }
        }
    }

    documentForDetail?.let { doc ->
        DocumentDetailDialog(
            doc = doc,
            actions = actions,
            onDismiss = { documentForDetail = null }
        )
    }

    documentToDelete?.let { doc ->
        AlertDialog(
            onDismissRequest = { documentToDelete = null },
            title = { Text("Xóa tài liệu", color = JC.TextMain) },
            text = { Text("Bạn có chắc muốn xóa tài liệu \"${doc.title}\" khỏi cơ sở trí thức?", color = JC.TextBody) },
            confirmButton = {
                TextButton(onClick = {
                    actions.onDeleteDocument(doc.id)
                    documentToDelete = null
                }) {
                    Text("Xóa", color = JC.Red)
                }
            },
            dismissButton = {
                TextButton(onClick = { documentToDelete = null }) {
                    Text("Hủy", color = JC.TextDim)
                }
            },
            containerColor = JC.Card
        )
    }
}

@Composable
private fun DocumentRow(
    doc: DocumentEntity,
    isReindexing: Boolean,
    onClick: () -> Unit,
    onReindex: () -> Unit,
    onDelete: () -> Unit
) {
    val dateFormat = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }
    val displayDate = if (doc.updatedAt > 0) doc.updatedAt else doc.createdAt
    val dateStr = dateFormat.format(Date(displayDate))

    Row(
        Modifier
            .fillMaxWidth()
            .background(JC.Card, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Filled.Description,
            contentDescription = null,
            tint = JC.TextMain,
            modifier = Modifier.size(24.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(doc.title, color = JC.TextMain, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "Owner: ${doc.ownerId} | Quyền: ${doc.accessPolicy} | v${doc.version}",
                color = JC.TextBody,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 2.dp)
            )
            Text("Cập nhật: $dateStr", color = JC.TextDim, fontSize = 11.sp, modifier = Modifier.padding(top = 1.dp))
        }
        if (isReindexing) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp).padding(end = 4.dp),
                color = JC.TextMain,
                strokeWidth = 2.dp
            )
        } else {
            IconButton(onClick = onReindex) {
                Icon(Icons.Filled.Refresh, contentDescription = "Re-index tài liệu", tint = JC.IconDim)
            }
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Filled.Delete, contentDescription = "Xóa tài liệu", tint = JC.IconDim)
        }
    }
}

@Composable
private fun DocumentDetailDialog(
    doc: DocumentEntity,
    actions: HomeActions,
    onDismiss: () -> Unit
) {
    var chunkCount by remember { mutableStateOf(0) }
    var totalSize by remember { mutableStateOf(0L) }
    val dateFormat = remember { SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()) }
    val displayDate = if (doc.updatedAt > 0) doc.updatedAt else doc.createdAt
    val updatedDateStr = dateFormat.format(Date(displayDate))

    LaunchedEffect(doc.id) {
        actions.onGetDocumentDetails(doc.id) { count, size ->
            chunkCount = count
            totalSize = size
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Chi tiết tài liệu", color = JC.TextMain, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Tên: ${doc.title}", color = JC.TextMain, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text("Chủ sở hữu: ${doc.ownerId}", color = JC.TextBody, fontSize = 13.sp)
                Text("Quyền truy cập (ACL): ${doc.accessPolicy}", color = JC.TextBody, fontSize = 13.sp)
                Text("Phiên bản: v${doc.version}", color = JC.TextBody, fontSize = 13.sp)
                Text("Cập nhật lần cuối: $updatedDateStr", color = JC.TextBody, fontSize = 13.sp)
                Text("Loại tệp: ${doc.mimeType}", color = JC.TextBody, fontSize = 13.sp)
                if (doc.filePath.isNotBlank()) {
                    Text("Đường dẫn: ${doc.filePath}", color = JC.TextDim, fontSize = 12.sp)
                }
                Spacer(Modifier.height(4.dp))
                Text("Số đoạn (chunks): $chunkCount", color = JC.TextMain, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text("Tổng dung lượng: ${formatBytes(totalSize)}", color = JC.TextMain, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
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

private fun formatBytes(bytes: Long): String {
    return when {
        bytes >= 1_048_576 -> String.format(Locale.getDefault(), "%.2f MB", bytes / 1_048_576.0)
        bytes >= 1024 -> String.format(Locale.getDefault(), "%.2f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}