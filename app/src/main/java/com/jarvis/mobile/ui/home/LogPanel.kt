package com.jarvis.mobile.ui.home

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.mobile.data.local.entity.MemoryEntity
import com.jarvis.mobile.data.local.entity.NoteEntity
import com.jarvis.mobile.data.local.entity.ReminderEntity
import com.jarvis.mobile.data.local.entity.TodoEntity
import com.jarvis.mobile.domain.model.ChatMessage
import com.jarvis.mobile.domain.model.HomeActions
import com.jarvis.mobile.domain.model.HomeUiState
import com.jarvis.mobile.domain.model.QuickCall
import com.jarvis.mobile.domain.model.SessionPreview
import com.jarvis.mobile.domain.model.SessionSummary
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private const val DAY = 24L * 60 * 60 * 1000

private fun startOfDay(t: Long): Long = Calendar.getInstance().apply {
    timeInMillis = t; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

private val hm = SimpleDateFormat("HH:mm", Locale.getDefault())
private val dm = SimpleDateFormat("dd/MM", Locale.getDefault())

internal fun shortTime(t: Long, now: Long = System.currentTimeMillis()) =
    if (startOfDay(t) == startOfDay(now)) hm.format(t) else dm.format(t)

/** Tab Nhật ký: Hội thoại + Hệ thống (thiết kế H2/F2/F3/F4/F5). */
@Composable
internal fun LogPanel(ui: HomeUiState, actions: HomeActions, onResumed: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(0) }
    val preview = ui.preview
    if (preview != null) {
        SessionPreviewView(preview, onBack = actions::onClosePreview, onResume = {
            actions.onResumeSession(preview.session.id); onResumed()
        }, onRename = { actions.onRenameSession(preview.session.id, it) }, onDelete = {
            actions.onDeleteSession(preview.session.id); actions.onClosePreview()
        })
        return
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.padding(horizontal = 4.dp).fillMaxWidth().background(JC.ChipOff, RoundedCornerShape(14.dp)).padding(2.dp),
        ) {
            listOf("Hội thoại" to ui.sessions.size, "Trí nhớ" to ui.memories.size, "Hệ thống" to null, "Công việc" to null, "Tri thức" to ui.documents.size, "Tác vụ" to ui.tasks.size, "Tự động" to ui.workflows.size).forEachIndexed { i, (label, count) ->
                val on = tab == i
                Row(
                    Modifier
                        .weight(1f)
                        .height(36.dp)
                        .background(if (on) JC.ChipOn else Color.Transparent, RoundedCornerShape(10.dp))
                        .then(if (on) Modifier.border(1.dp, JC.BorderOn, RoundedCornerShape(10.dp)) else Modifier)
                        .clickable { tab = i },
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(label, color = if (on) JC.TextMain else JC.IconDim, fontSize = 9.sp, maxLines = 1)
                    if (count != null) Text(" $count", color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 8.sp)
                }
            }
        }
        when (tab) {
            0 -> ConversationsTab(ui, actions, onResumed)
            1 -> MemoryTab(ui, actions)
            2 -> SystemTab(ui, actions)
            3 -> TasksTab(ui, actions)
            4 -> KnowledgeBasePanel(ui, actions)
            5 -> TaskPanel(ui, actions)
            else -> AutomationPanel(ui, actions)
        }
    }
}

@Composable
private fun TasksTab(ui: HomeUiState, actions: HomeActions) {
    val context = LocalContext.current
    var noteToExport by remember { mutableStateOf<NoteEntity?>(null) }

    val createDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri: Uri? ->
        val targetNote = noteToExport
        if (uri != null && targetNote != null) {
            actions.onSaveNoteToUri(targetNote, uri) { success ->
                val msg = if (success) "Đã lưu file thành công" else "Lưu file thất bại"
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        }
        noteToExport = null
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { SectionLabel("VIỆC CẦN LÀM") }
        if (ui.todos.isEmpty()) item { EmptyTaskMessage("Chưa có việc cần làm") }
        items(ui.todos, key = { "todo-${it.id}" }) { todo -> TodoTaskRow(todo, actions) }
        item { SectionLabel("GHI CHÚ") }
        if (ui.notes.isEmpty()) item { EmptyTaskMessage("Chưa có ghi chú") }
        items(ui.notes, key = { "note-${it.id}" }) { note ->
            NoteTaskRow(note = note, onExport = { target ->
                noteToExport = target
                val sanitizedTitle = target.title.ifBlank { "Ghi_chu" }
                    .replace(Regex("""[^\w\s\-]"""), "_")
                    .replace(Regex("""\s+"""), "_")
                createDocLauncher.launch("$sanitizedTitle.txt")
            })
        }
        item { SectionLabel("NHẮC NHỞ") }
        if (ui.reminders.isEmpty()) item { EmptyTaskMessage("Chưa có lời nhắc") }
        items(ui.reminders, key = { "reminder-${it.id}" }) { reminder -> ReminderTaskRow(reminder) }
    }
}

@Composable
private fun EmptyTaskMessage(text: String) {
    Text(text, color = JC.TextDim, fontSize = 13.sp, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp))
}

@Composable
private fun TodoTaskRow(todo: TodoEntity, actions: HomeActions) {
    Row(
        Modifier.fillMaxWidth().background(JC.Card, RoundedCornerShape(12.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = todo.isCompleted, onCheckedChange = { checked -> if (checked) actions.onCompleteTodo(todo.id) })
        Text(todo.title, color = JC.TextBody, fontSize = 14.sp, modifier = Modifier.weight(1f))
        IconButton(onClick = { actions.onDeleteTodo(todo.id) }) { Icon(Icons.Filled.Delete, contentDescription = "Xóa việc", tint = JC.IconDim) }
    }
}

@Composable
private fun NoteTaskRow(note: NoteEntity, onExport: (NoteEntity) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(JC.Card, RoundedCornerShape(12.dp)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(note.title, color = JC.TextMain, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(note.content, color = JC.TextBody, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
        }
        IconButton(onClick = { onExport(note) }) {
            Icon(Icons.Filled.Share, contentDescription = "Xuất ghi chú", tint = JC.IconDim)
        }
    }
}

@Composable
private fun ReminderTaskRow(reminder: ReminderEntity) {
    Column(Modifier.fillMaxWidth().background(JC.Card, RoundedCornerShape(12.dp)).padding(12.dp)) {
        Text(SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(reminder.targetEpochMillis), color = JC.BlueLight, fontSize = 12.sp)
        Text(reminder.title, color = JC.TextBody, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConversationsTab(ui: HomeUiState, actions: HomeActions, onResumed: () -> Unit) {
    var sheetFor by remember { mutableStateOf<SessionSummary?>(null) }
    val now = System.currentTimeMillis()
    val today = startOfDay(now)
    val groups = remember(ui.sessions) {
        ui.sessions.groupBy {
            val d = startOfDay(it.lastAt)
            when { d == today -> "HÔM NAY"; d == today - DAY -> "HÔM QUA"; else -> "TRƯỚC ĐÓ" }
        }.toList().sortedBy { listOf("HÔM NAY", "HÔM QUA", "TRƯỚC ĐÓ").indexOf(it.first) }
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
            item { SearchField(ui.searchQuery, actions::onSearch) }
            if (ui.quickCalls.isNotEmpty() && ui.searchQuery.isBlank()) item { QuickCallsCard(ui.quickCalls) }
            if (ui.sessions.isEmpty()) item {
                Text(
                    if (ui.searchQuery.isBlank()) "Chưa có đoạn chat nào" else "Không tìm thấy",
                    color = JC.TextDim, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().padding(32.dp),
                )
            }
            groups.forEach { (label, list) ->
                item(key = "h_$label") { SectionLabel(label) }
                items(list, key = { it.id }) { s ->
                    SessionRow(
                        s, now,
                        Modifier.combinedClickable(onClick = { actions.onOpenPreview(s.id) }, onLongClick = { sheetFor = s }),
                    )
                }
            }
        }
        // Nút Đoạn mới
        Row(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = 28.dp)
                .height(52.dp)
                .background(JC.Blue, RoundedCornerShape(26.dp))
                .clickable { actions.onNewSession(); onResumed() }
                .padding(start = 16.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Add, contentDescription = null, tint = JC.OnBlue)
            Spacer(Modifier.width(8.dp))
            Text("Đoạn mới", color = JC.OnBlue, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        sheetFor?.let { s ->
            SessionActionsSheet(
                s,
                onDismiss = { sheetFor = null },
                onRename = { actions.onRenameSession(s.id, it); sheetFor = null },
                onDelete = { actions.onDeleteSession(s.id); sheetFor = null },
            )
        }
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit) {
    Row(
        Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp).fillMaxWidth().height(44.dp)
            .border(1.dp, JC.Line, RoundedCornerShape(22.dp)).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Search, contentDescription = null, tint = JC.TextDim, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text("Tìm trong các đoạn chat", color = JC.TextDim, fontSize = 14.sp)
            BasicTextField(
                value = query, onValueChange = onQuery, singleLine = true,
                textStyle = TextStyle(color = JC.TextMain, fontSize = 14.sp),
                cursorBrush = SolidColor(JC.Blue), modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun QuickCallsCard(list: List<QuickCall>) {
    Column(
        Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp).fillMaxWidth()
            .background(JC.Card, RoundedCornerShape(16.dp)).border(1.dp, JC.CardBorder, RoundedCornerShape(16.dp))
            .padding(bottom = 6.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Bolt, contentDescription = null, tint = JC.BlueLight, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Text("GỌI NHANH", color = JC.BlueLight, fontFamily = FontFamily.Monospace, fontSize = 11.sp, letterSpacing = 2.sp, modifier = Modifier.weight(1f))
            Text("tự xóa sau 24 giờ", color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
        }
        list.take(5).forEach { q ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(q.question, color = JC.TextBody, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(0.45f))
                Spacer(Modifier.width(10.dp))
                Text(q.answer, color = JC.IconDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(0.55f))
                Spacer(Modifier.width(10.dp))
                Text(shortTime(q.at), color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
            }
        }
    }
}

/** Biểu tượng đoạn chat: vòng nhỏ có các hạt, nhiều tin thì nhiều hạt. */
@Composable
private fun SessionGlyph(count: Int, live: Boolean) {
    val k = (count / 2).coerceIn(2, 8)
    Box(
        Modifier.size(36.dp)
            .background(if (live) Color(0xFF0A1E36) else Color.Transparent, CircleShape)
            .border(1.dp, if (live) JC.BorderOn else JC.Line, CircleShape),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2, size.height / 2); val r = size.width * 11f / 36f; val u = size.width / 36f
            for (i in 0 until k) {
                val a = -PI / 2 + i * 2 * PI / k; val f = i / max(1f, k - 1f)
                drawCircle(JC.Blue.copy(alpha = 0.35f + 0.6f * f), (1.3f + 1.2f * f) * u, c + Offset((cos(a) * r).toFloat(), (sin(a) * r).toFloat()))
            }
            drawCircle(if (live) JC.Blue else JC.BorderOn, 4 * u, c, style = Stroke(1.2f * u))
        }
    }
}

@Composable
private fun SessionRow(s: SessionSummary, now: Long, modifier: Modifier) {
    Row(modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
        SessionGlyph(s.messageCount, s.isCurrent)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(s.title, color = JC.TextMain, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(s.preview, color = JC.IconDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${shortTime(s.lastAt, now)} · ${s.messageCount} tin", color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                val daysLeft = ((s.expiresAt - now) / DAY).toInt()
                when {
                    s.isCurrent -> Badge("ĐANG CHAT", JC.Blue, JC.ChipOn, JC.BorderOn)
                    daysLeft in 0..7 -> Badge("còn ${max(1, daysLeft)} ngày", JC.Amber, JC.Amber.copy(alpha = 0.10f), null)
                }
            }
        }
    }
}

@Composable
private fun Badge(text: String, fg: Color, bg: Color, border: Color?) {
    Spacer(Modifier.width(8.dp))
    Text(
        text, color = fg, fontFamily = FontFamily.Monospace, fontSize = 10.sp, letterSpacing = 1.sp,
        modifier = Modifier.background(bg, RoundedCornerShape(6.dp))
            .then(if (border != null) Modifier.border(1.dp, border, RoundedCornerShape(6.dp)) else Modifier)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** Xem trước một đoạn chat, nút "Tiếp tục đoạn này" (F3). */
@Composable
private fun SessionPreviewView(
    p: SessionPreview,
    onBack: () -> Unit,
    onResume: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
) {
    var sheet by remember { mutableStateOf(false) }
    val s = p.session
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại", tint = JC.BlueLight) }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { sheet = true }) { Icon(Icons.Filled.Edit, contentDescription = "Đổi tên hoặc xóa", tint = JC.IconDim) }
            }
            Column(Modifier.padding(horizontal = 20.dp)) {
                Text(s.title, color = JC.TextMain, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, lineHeight = 29.sp)
                Text(
                    "${shortTime(s.lastAt)} · ${s.messageCount} tin · tự xóa ${dm.format(s.expiresAt)}",
                    color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp),
                )
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
                reverseLayout = true,
                contentPadding = PaddingValues(top = 12.dp, bottom = 140.dp),
            ) {
                items(p.messages.asReversed(), key = { it.id }) { ChatBubbleStatic(it) }
            }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(0f to JC.Bg.copy(alpha = 0f), 0.38f to JC.Bg))
                .padding(start = 20.dp, end = 20.dp, top = 40.dp, bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PrimaryButton("Tiếp tục đoạn này", onResume, icon = { Icon(Icons.Filled.Mic, contentDescription = null, tint = JC.OnBlue) })
            Text(
                "Đoạn này sẽ ra màn hình chính, JARVIS nhớ nội dung đã nói",
                color = JC.TextDim, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp),
            )
        }
        if (sheet) SessionActionsSheet(s, onDismiss = { sheet = false }, onRename = { onRename(it); sheet = false }, onDelete = { sheet = false; onDelete() })
    }
}

/** Bảng nhấn giữ: đổi tên / xóa (F5). */
@Composable
private fun SessionActionsSheet(s: SessionSummary, onDismiss: () -> Unit, onRename: (String) -> Unit, onDelete: () -> Unit) {
    var name by rememberSaveable(s.id) { mutableStateOf(s.title) }
    var confirmDelete by remember(s.id) { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(Color(0xB8010409)).clickable(onClick = onDismiss)) {
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(JC.Card, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .border(1.dp, JC.Line, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .imePadding()
                .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 28.dp),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(40.dp, 4.dp).background(JC.Line, RoundedCornerShape(2.dp)))
            Spacer(Modifier.height(16.dp))
            Text("ĐỔI TÊN", color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 10.sp, letterSpacing = 2.sp)
            OutlinedTextField(
                value = name, onValueChange = { name = it }, singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = JC.Blue, unfocusedBorderColor = JC.Line,
                    focusedTextColor = JC.TextMain, unfocusedTextColor = JC.TextMain, cursorColor = JC.Blue,
                ),
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            )
            Text("Tên do JARVIS tự đặt từ nội dung, có thể sửa", color = JC.TextDim, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlineAction("Hủy", Modifier.weight(1f), onDismiss)
                Box(
                    Modifier.weight(1f).height(48.dp).background(JC.Blue, RoundedCornerShape(14.dp))
                        .clickable { name.trim().takeIf { it.isNotEmpty() }?.let(onRename) },
                    contentAlignment = Alignment.Center,
                ) { Text("Lưu tên", color = JC.OnBlue, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
            }
            Box(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 6.dp).height(1.dp).background(JC.CardBorder))
            Row(
                Modifier.fillMaxWidth().height(48.dp).clickable { if (confirmDelete) onDelete() else confirmDelete = true },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Delete, contentDescription = null, tint = JC.Red, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text(if (confirmDelete) "Chạm lần nữa để xóa" else "Xóa đoạn chat", color = JC.Red, fontSize = 15.sp, modifier = Modifier.weight(1f))
                Text("tự xóa ${dm.format(s.expiresAt)}", color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun OutlineAction(text: String, modifier: Modifier, onClick: () -> Unit, icon: (@Composable () -> Unit)? = null, color: Color = JC.BlueLight, enabled: Boolean = true) {
    Row(
        modifier.height(48.dp).border(1.dp, JC.Line, RoundedCornerShape(14.dp)).clickable(enabled = enabled, onClick = onClick),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { icon(); Spacer(Modifier.width(8.dp)) }
        Text(text, color = color, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

/** Tab Hệ thống (F4): chi phí Gemini, dừng khẩn cấp, sao lưu, nhật ký lệnh, xóa mẫu giọng. */
@Composable
private fun SystemTab(ui: HomeUiState, actions: HomeActions) {
    var isProcessing by remember { mutableStateOf(false) }

    fun runProcessingAction(action: ((() -> Unit) -> Unit)) {
        if (isProcessing) return
        isProcessing = true
        action { isProcessing = false }
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "device_health") {
            val health = ui.deviceHealth
            val thermalText = if (health.isThermalThrottled) "Nóng" else "Bình thường"
            val ramGb = health.availableRamBytes / (1024.0 * 1024.0 * 1024.0)
            val ramFormatted = String.format(Locale.US, "%.1f", ramGb)
            val isWarning = health.isThermalThrottled || health.batteryLevel < 15
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(JC.Card, RoundedCornerShape(12.dp))
                    .border(
                        1.dp,
                        if (isWarning) JC.Amber.copy(alpha = 0.6f) else JC.CardBorder,
                        RoundedCornerShape(12.dp)
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Sức khỏe thiết bị: Pin ${health.batteryLevel}% | Nhiệt độ: $thermalText | RAM trống: $ramFormatted GB",
                    color = if (isWarning) JC.Amber else JC.TextBody,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
        ui.usage?.let { u ->
            item(key = "gemini_usage") {
                Column(Modifier.fillMaxWidth().background(JC.Card, RoundedCornerShape(16.dp)).border(1.dp, JC.CardBorder, RoundedCornerShape(16.dp)).padding(16.dp)) {
                    Text("GEMINI HÔM NAY", color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 10.sp, letterSpacing = 2.sp)
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.Bottom) {
                        Stat(String.format(Locale.US, "$%.4f", u.costUsd), "chi phí", 26)
                        Spacer(Modifier.width(14.dp))
                        Stat("${u.callsToday} / ${u.dailyLimit}", "lượt", 20)
                        Spacer(Modifier.width(14.dp))
                        Stat("${u.lastLatencyMs} ms", "gần nhất", 20, if (u.lastLatencyMs > 3000) JC.Amber else JC.Green)
                        Spacer(Modifier.weight(1f))
                        Stat(String.format(Locale.US, "%.1fs", u.avgLatencyMs / 1000f), "độ trễ TB", 20, if (u.avgLatencyMs > 5000) JC.Amber else JC.TextMain)
                    }
                    val frac = if (u.dailyLimit > 0) min(1f, u.callsToday / u.dailyLimit.toFloat()) else 0f
                    Box(Modifier.padding(top = 14.dp).fillMaxWidth().height(4.dp).background(JC.Divider, RoundedCornerShape(2.dp))) {
                        Box(Modifier.fillMaxWidth(max(0.02f, frac)).height(4.dp).background(JC.Blue, RoundedCornerShape(2.dp)))
                    }
                }
            }
        }
        item(key = "emergency_stop") {
            Row(
                Modifier.fillMaxWidth().height(56.dp).background(JC.Red.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                    .border(1.dp, JC.Red.copy(alpha = 0.55f), RoundedCornerShape(16.dp)).clickable(onClick = actions::onEmergencyStop),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Warning, contentDescription = null, tint = JC.Red)
                Spacer(Modifier.width(10.dp))
                Text("DỪNG KHẨN CẤP", color = JC.Red, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
            }
        }
        item(key = "backup_actions") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlineAction("Xuất sao lưu", Modifier.weight(1f), { runProcessingAction(actions::onExportBackup) }, { Icon(Icons.Filled.Upload, null, tint = JC.BlueLight, modifier = Modifier.size(18.dp)) }, enabled = !isProcessing)
                OutlineAction("Khôi phục", Modifier.weight(1f), { runProcessingAction(actions::onRestoreBackup) }, { Icon(Icons.Filled.Download, null, tint = JC.BlueLight, modifier = Modifier.size(18.dp)) }, enabled = !isProcessing)
            }
        }
        if (ui.pendingApprovals.isNotEmpty()) {
            item(key = "approvals_card_header") {
                SectionLabel("CHỜ PHÊ DUYỆT (${ui.pendingApprovals.size})")
            }
            items(ui.pendingApprovals, key = { it.id }) { item ->
                Column(
                    Modifier.fillMaxWidth()
                        .background(JC.Card, RoundedCornerShape(16.dp))
                        .border(1.dp, JC.Amber.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Text(item.toolName, color = JC.TextMain, fontFamily = FontFamily.Monospace, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    if (item.details.isNotBlank()) {
                        Text(formatApprovalMessage(item.toolName, item.details), color = JC.IconDim, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlineAction("Từ chối", Modifier.weight(1f), {
                            runProcessingAction { onComplete -> actions.onRejectAction(item.id, onComplete) }
                        }, color = JC.Red, enabled = !isProcessing)
                        Box(
                            Modifier.weight(1f).height(48.dp).background(JC.Blue, RoundedCornerShape(14.dp))
                                .clickable(enabled = !isProcessing) {
                                    runProcessingAction { onComplete -> actions.onApproveAction(item.id, onComplete) }
                                },
                            contentAlignment = Alignment.Center,
                        ) { Text("Duyệt", color = JC.OnBlue, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                    }
                }
            }
        }
        item(key = "tool_logs_header") {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp)) {
                Text("NHẬT KÝ LỆNH", color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp, letterSpacing = 2.sp, modifier = Modifier.weight(1f))
                Text("${ui.toolLogCount24h} lệnh / 24h", color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            }
        }
        if (ui.toolLogs.isEmpty()) {
            item(key = "tool_logs_empty") {
                Text("Chưa có lệnh nào", color = JC.TextDim, fontSize = 13.sp, modifier = Modifier.padding(vertical = 12.dp))
            }
        }
        items(ui.toolLogs.take(30), key = { it.id }) { l ->
            Column(
                Modifier.fillMaxWidth()
                    .background(JC.Card, RoundedCornerShape(16.dp))
                    .border(1.dp, JC.CardBorder, RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 11.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(l.tool, color = JC.TextMain, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                        if (l.detail.isNotBlank()) Text(l.detail, color = JC.IconDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                    }
                    Text("R${l.risk}", color = JC.IconDim, fontFamily = FontFamily.Monospace, fontSize = 10.sp,
                        modifier = Modifier.border(1.dp, JC.Line, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp))
                    Spacer(Modifier.width(8.dp))
                    val ok = l.decision.equals("ALLOWED", true)
                    Text(l.decision, color = if (ok) JC.Green else JC.Red, fontFamily = FontFamily.Monospace, fontSize = 10.sp,
                        modifier = Modifier.background((if (ok) JC.Green else JC.Red).copy(alpha = 0.10f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(shortTime(l.at), color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                }
            }
        }
        item(key = "delete_voiceprint") {
            Row(
                Modifier.fillMaxWidth().height(48.dp).clickable(onClick = actions::onDeleteVoicePrint),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Xóa mẫu giọng chủ nhân", color = JC.RedDim, fontSize = 14.sp)
                Spacer(Modifier.width(8.dp))
                Text("PIN", color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 10.sp,
                    modifier = Modifier.border(1.dp, JC.Line, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp))
            }
        }
    }
}

@Composable
private fun MemoryTab(ui: HomeUiState, actions: HomeActions) {
    var filterType by remember { mutableStateOf<String?>(null) }
    var filterInferredOnly by remember { mutableStateOf(false) }
    var editItem by remember { mutableStateOf<MemoryEntity?>(null) }
    var editValueInput by rememberSaveable { mutableStateOf("") }

    val filteredList = remember(ui.memories, filterType, filterInferredOnly) {
        ui.memories.filter { item ->
            val matchType = filterType == null || item.type.equals(filterType, true)
            val matchInferred = !filterInferredOnly || item.source.equals("inferred", true)
            matchType && matchInferred && item.supersededBy.isEmpty()
        }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "memory_filters") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val filters = listOf(null to "Tất cả", "fact" to "Sự thật", "preference" to "Sở thích", "rule" to "Quy tắc")
                    filters.forEach { (typeKey, label) ->
                        val on = filterType == typeKey && !filterInferredOnly
                        Box(
                            Modifier
                                .height(30.dp)
                                .background(if (on) JC.ChipOn else Color.Transparent, RoundedCornerShape(15.dp))
                                .border(1.dp, if (on) JC.Blue else JC.Line, RoundedCornerShape(15.dp))
                                .clickable { filterType = typeKey; filterInferredOnly = false }
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center
                        ) { Text(label, color = if (on) JC.TextMain else JC.BlueLight, fontSize = 12.sp) }
                    }
                    Box(
                        Modifier
                            .height(30.dp)
                            .background(if (filterInferredOnly) JC.Amber.copy(alpha = 0.2f) else Color.Transparent, RoundedCornerShape(15.dp))
                            .border(1.dp, if (filterInferredOnly) JC.Amber else JC.Line, RoundedCornerShape(15.dp))
                            .clickable { filterInferredOnly = !filterInferredOnly }
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) { Text("Inferred", color = if (filterInferredOnly) JC.Amber else JC.IconDim, fontSize = 12.sp) }
                }
            }

            item(key = "memory_header") {
                Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp)) {
                    Text("QUẢN LÝ TRÍ NHỚ TRỢ LÝ", color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp, letterSpacing = 2.sp, modifier = Modifier.weight(1f))
                    Text("${filteredList.size} mục", color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                }
            }

            if (filteredList.isEmpty()) {
                item(key = "memory_empty") {
                    Text("Không có mục trí nhớ nào phù hợp", color = JC.TextDim, fontSize = 13.sp, modifier = Modifier.padding(vertical = 16.dp))
                }
            }

            items(filteredList, key = { it.key }) { mem ->
                Column(
                    Modifier.fillMaxWidth()
                        .background(JC.Card, RoundedCornerShape(16.dp))
                        .border(1.dp, JC.CardBorder, RoundedCornerShape(16.dp))
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(mem.key, color = JC.TextMain, fontFamily = FontFamily.Monospace, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Text(mem.type, color = JC.BlueLight, fontFamily = FontFamily.Monospace, fontSize = 10.sp,
                            modifier = Modifier.border(1.dp, JC.Line, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(mem.source, color = if (mem.source == "inferred") JC.Amber else JC.Green, fontFamily = FontFamily.Monospace, fontSize = 10.sp,
                            modifier = Modifier.background((if (mem.source == "inferred") JC.Amber else JC.Green).copy(alpha = 0.12f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp))
                    }
                    Text(mem.value, color = JC.TextBody, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlineAction("Sửa", Modifier.weight(1f), onClick = { editItem = mem; editValueInput = mem.value })
                        OutlineAction("Xóa", Modifier.weight(1f), onClick = { actions.onDeleteMemory(mem.key) }, color = JC.Red)
                    }
                }
            }
        }

        editItem?.let { mem ->
            Box(Modifier.fillMaxSize().background(Color(0xB8010409)).clickable { editItem = null }) {
                Column(
                    Modifier.align(Alignment.Center).fillMaxWidth(0.9f).background(JC.Card, RoundedCornerShape(20.dp)).border(1.dp, JC.CardBorder, RoundedCornerShape(20.dp)).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("SỬA TRÍ NHỚ: ${mem.key}", color = JC.TextMain, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = editValueInput,
                        onValueChange = { editValueInput = it },
                        singleLine = false,
                        maxLines = 4,
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = JC.Blue, unfocusedBorderColor = JC.Line, focusedTextColor = JC.TextMain, unfocusedTextColor = JC.TextMain),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlineAction("Hủy", Modifier.weight(1f), onClick = { editItem = null })
                        Box(
                            Modifier.weight(1f).height(48.dp).background(JC.Blue, RoundedCornerShape(14.dp)).clickable {
                                if (editValueInput.isNotBlank()) {
                                    actions.onUpdateMemory(mem.key, editValueInput.trim(), mem.type, "user_stated")
                                    editItem = null
                                }
                            },
                            contentAlignment = Alignment.Center
                        ) { Text("Lưu", color = JC.OnBlue, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Stat(value: String, label: String, size: Int, color: Color = JC.TextMain) {
    Column {
        Text(value, color = color, fontSize = size.sp, fontWeight = FontWeight.SemiBold)
        Text(label, color = JC.IconDim, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
    }
}
