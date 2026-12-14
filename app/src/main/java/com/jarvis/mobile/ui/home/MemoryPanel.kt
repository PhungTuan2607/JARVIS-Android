package com.jarvis.mobile.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.mobile.data.local.entity.MemoryEntity
import com.jarvis.mobile.domain.model.HomeActions
import com.jarvis.mobile.domain.model.HomeUiState
import com.jarvis.mobile.domain.model.MemoryType
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MemoryPanel(ui: HomeUiState, actions: HomeActions) {
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedType by remember { mutableStateOf<MemoryType?>(null) }
    var itemToDelete by remember { mutableStateOf<MemoryEntity?>(null) }
    var editItem by remember { mutableStateOf<MemoryEntity?>(null) }
    var editValueInput by rememberSaveable { mutableStateOf("") }
    var showExportDialog by remember { mutableStateOf(false) }

    val clipboardManager = LocalClipboardManager.current

    val filteredList = remember(ui.memories, searchQuery, selectedType) {
        ui.memories.filter { mem ->
            val matchSuperseded = mem.supersededBy.isEmpty()
            val matchType = selectedType == null || mem.type.equals(selectedType?.value, ignoreCase = true)
            val matchQuery = searchQuery.isBlank() ||
                    mem.key.contains(searchQuery, ignoreCase = true) ||
                    mem.value.contains(searchQuery, ignoreCase = true)
            matchSuperseded && matchType && matchQuery
        }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Search Bar
            item(key = "search_bar") {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Tìm kiếm theo từ khóa...", color = JC.TextDim, fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = JC.IconDim) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Xóa", tint = JC.IconDim)
                            }
                        }
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = JC.Blue,
                        unfocusedBorderColor = JC.Line,
                        focusedTextColor = JC.TextMain,
                        unfocusedTextColor = JC.TextMain,
                        focusedContainerColor = JC.Card,
                        unfocusedContainerColor = JC.Card
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Type Filter Chips
            item(key = "type_filter_chips") {
                val scrollState = rememberScrollState()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(scrollState),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val filterOptions = listOf<Pair<MemoryType?, String>>(
                        null to "Tất cả",
                        MemoryType.FACT to "Fact",
                        MemoryType.PREFERENCE to "Preference",
                        MemoryType.EPISODE to "Episode",
                        MemoryType.SEMANTIC to "Semantic",
                        MemoryType.RULE to "Rule"
                    )

                    filterOptions.forEach { (type, label) ->
                        val isSelected = selectedType == type
                        Box(
                            modifier = Modifier
                                .height(32.dp)
                                .background(if (isSelected) JC.ChipOn else JC.ChipOff, RoundedCornerShape(16.dp))
                                .border(1.dp, if (isSelected) JC.Blue else JC.Line, RoundedCornerShape(16.dp))
                                .clickable { selectedType = type }
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = if (isSelected) JC.TextMain else JC.BlueLight,
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                }
            }

            // Header Section & Export JSON
            item(key = "memory_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "QUẢN LÝ TRÍ NHỚ TRỢ LÝ",
                        color = JC.TextDim,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        letterSpacing = 2.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${filteredList.size}/${ui.memories.filter { it.supersededBy.isEmpty() }.size} mục",
                        color = JC.TextDim,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                    Box(
                        modifier = Modifier
                            .height(28.dp)
                            .background(JC.ChipOn, RoundedCornerShape(8.dp))
                            .border(1.dp, JC.BorderOn, RoundedCornerShape(8.dp))
                            .clickable { showExportDialog = true }
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Export (JSON)", color = JC.BlueLight, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }

            // Empty state
            if (filteredList.isEmpty()) {
                item(key = "memory_empty") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (searchQuery.isNotBlank() || selectedType != null)
                                "Không tìm thấy trí nhớ nào phù hợp"
                            else "Chưa có dữ liệu trí nhớ",
                            color = JC.TextDim,
                            fontSize = 13.sp
                        )
                    }
                }
            }

            // Memory Items List
            items(filteredList, key = { it.key }) { mem ->
                MemoryCard(
                    mem = mem,
                    onEdit = {
                        editItem = mem
                        editValueInput = mem.value
                    },
                    onDelete = { itemToDelete = mem }
                )
            }
        }

        // Delete Confirm Dialog
        itemToDelete?.let { mem ->
            AlertDialog(
                onDismissRequest = { itemToDelete = null },
                title = { Text("Xác nhận xóa trí nhớ", color = JC.TextMain, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        "Bạn có chắc chắn muốn xóa trí nhớ '${mem.key}' không? Hành động này không thể hoàn tác.",
                        color = JC.TextBody,
                        fontSize = 13.sp
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            actions.onDeleteMemory(mem.key)
                            itemToDelete = null
                        }
                    ) {
                        Text("Xóa", color = JC.Red, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { itemToDelete = null }) {
                        Text("Hủy", color = JC.TextDim)
                    }
                },
                containerColor = JC.Card,
                shape = RoundedCornerShape(16.dp)
            )
        }

        // Edit Dialog
        editItem?.let { mem ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xB8010409))
                    .clickable { editItem = null }
            ) {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth(0.9f)
                        .background(JC.Card, RoundedCornerShape(20.dp))
                        .border(1.dp, JC.CardBorder, RoundedCornerShape(20.dp))
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("SỬA TRÍ NHỚ: ${mem.key}", color = JC.TextMain, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = editValueInput,
                        onValueChange = { editValueInput = it },
                        singleLine = false,
                        maxLines = 4,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = JC.Blue,
                            unfocusedBorderColor = JC.Line,
                            focusedTextColor = JC.TextMain,
                            unfocusedTextColor = JC.TextMain
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlineAction("Hủy", Modifier.weight(1f), onClick = { editItem = null })
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .background(JC.Blue, RoundedCornerShape(12.dp))
                                .clickable {
                                    if (editValueInput.isNotBlank()) {
                                        actions.onUpdateMemory(mem.key, editValueInput.trim(), mem.type, "user_stated")
                                        editItem = null
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Lưu", color = JC.OnBlue, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        // Export JSON Dialog
        if (showExportDialog) {
            val jsonExportString = remember(filteredList) {
                val array = JSONArray()
                filteredList.forEach { m ->
                    array.put(
                        JSONObject()
                            .put("key", m.key)
                            .put("value", m.value)
                            .put("type", m.type)
                            .put("confidence", m.confidence.toDouble())
                            .put("source", m.source)
                            .put("provenance", m.provenance)
                            .put("importance", m.importance.toDouble())
                            .put("happenedAt", m.happenedAt)
                            .put("expiresAt", m.expiresAt)
                            .put("updatedAt", m.updatedAt)
                    )
                }
                array.toString(2)
            }

            AlertDialog(
                onDismissRequest = { showExportDialog = false },
                title = { Text("Xuất Dữ Liệu Trí Nhớ (JSON)", color = JC.TextMain, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
                text = {
                    Column {
                        Text("${filteredList.size} mục được xuất:", color = JC.TextDim, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(200.dp)
                                .background(JC.ChipOff, RoundedCornerShape(8.dp))
                                .border(1.dp, JC.Line, RoundedCornerShape(8.dp))
                                .padding(8.dp)
                        ) {
                            Text(
                                text = jsonExportString,
                                color = JC.TextBody,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            clipboardManager.setText(AnnotatedString(jsonExportString))
                            showExportDialog = false
                        }
                    ) {
                        Text("Sao chép JSON", color = JC.BlueLight, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showExportDialog = false }) {
                        Text("Đóng", color = JC.TextDim)
                    }
                },
                containerColor = JC.Card,
                shape = RoundedCornerShape(16.dp)
            )
        }
    }
}

@Composable
private fun MemoryCard(
    mem: MemoryEntity,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val dateFormat = remember { SimpleDateFormat("HH:mm dd/MM/yyyy", Locale.getDefault()) }
    val formattedTime = remember(mem.updatedAt, mem.happenedAt) {
        val timeToDisplay = mem.happenedAt ?: mem.updatedAt
        dateFormat.format(Date(timeToDisplay))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(JC.Card, RoundedCornerShape(16.dp))
            .border(1.dp, JC.CardBorder, RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        // Top Row: Key & Tags
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = mem.key,
                color = JC.TextMain,
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            // Type badge
            Text(
                text = mem.type.uppercase(Locale.getDefault()),
                color = JC.BlueLight,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .background(JC.ChipOn, RoundedCornerShape(6.dp))
                    .border(1.dp, JC.Line, RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
            Spacer(Modifier.width(6.dp))
            // Provenance / Source badge
            val srcColor = if (mem.source == "inferred" || mem.provenance == "inferred") JC.Amber else JC.Green
            Text(
                text = mem.provenance,
                color = srcColor,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                modifier = Modifier
                    .background(srcColor.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }

        // Content / Value
        Text(
            text = mem.value,
            color = JC.TextBody,
            fontSize = 13.sp,
            modifier = Modifier.padding(top = 6.dp, bottom = 6.dp)
        )

        // Metadata row (Confidence, Timestamp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Độ tin cậy: ${(mem.confidence * 100).toInt()}%",
                color = JC.TextDim,
                fontSize = 11.sp
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = formattedTime,
                color = JC.TextDim,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )
        }

        // Action buttons
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlineAction("Sửa", Modifier.weight(1f), onClick = onEdit)
            OutlineAction("Xóa", Modifier.weight(1f), onClick = onDelete, color = JC.Red)
        }
    }
}
