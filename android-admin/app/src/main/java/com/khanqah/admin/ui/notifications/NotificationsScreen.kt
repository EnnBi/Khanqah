package com.khanqah.admin.ui.notifications

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.khanqah.admin.data.model.AppNotification
import com.khanqah.admin.ui.theme.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val MAX_TITLE = 80
private const val MAX_BODY = 400

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsScreen(
    items: List<AppNotification>,
    sending: Boolean,
    onDelete: (id: String) -> Unit,
    onSend: (titleEn: String, bodyEn: String, titleUr: String, bodyUr: String, onSent: () -> Unit) -> Unit,
) {
    var showSheet by remember { mutableStateOf(false) }
    var titleEn by remember { mutableStateOf("") }
    var bodyEn by remember { mutableStateOf("") }
    var titleUr by remember { mutableStateOf("") }
    var bodyUr by remember { mutableStateOf("") }
    var confirming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<AppNotification?>(null) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = AdminSurfaceVar, unfocusedContainerColor = AdminSurfaceVar,
        focusedBorderColor = AdminGold, unfocusedBorderColor = AdminGold.copy(alpha = 0.35f),
        focusedLabelColor = AdminGold, unfocusedLabelColor = AdminGold.copy(alpha = 0.55f),
        focusedTextColor = AdminCream, unfocusedTextColor = AdminCream, cursorColor = AdminGold,
    )
    val canSend = titleEn.isNotBlank() && bodyEn.isNotBlank() && !sending

    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Send to everyone?", color = AdminCream) },
            text = {
                Text(
                    "\"${titleEn.trim()}\" goes to every listener who has notifications on. It can't be taken back.",
                    color = AdminCreamMuted,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    onSend(titleEn, bodyEn, titleUr, bodyUr) {
                        titleEn = ""; bodyEn = ""; titleUr = ""; bodyUr = ""; showSheet = false
                    }
                }) { Text("Send", color = AdminGold, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("Cancel", color = AdminCreamMuted) } },
            containerColor = AdminSurface,
        )
    }

    deleting?.let { n ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Remove this notification?", color = AdminCream) },
            text = {
                Text(
                    "\"${n.titleEn}\" disappears from the list in every app. People who already received it keep it on their phones.",
                    color = AdminCreamMuted,
                )
            },
            confirmButton = {
                TextButton(onClick = { onDelete(n.id); deleting = null }) { Text("Remove", color = AdminCoral, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel", color = AdminCreamMuted) } },
            containerColor = AdminSurface,
        )
    }

    if (showSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSheet = false },
            containerColor = AdminSurface,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp).imePadding(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Send a notification", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), color = AdminCream)
                Text(
                    "Goes to everyone with notifications on, and appears in their notification list. English is required; add Urdu if you want it shown to Urdu readers.",
                    style = MaterialTheme.typography.bodySmall, color = AdminCreamMuted,
                )
                OutlinedTextField(
                    value = titleEn, onValueChange = { titleEn = it.take(MAX_TITLE) },
                    label = { Text("Title (English)") }, singleLine = true,
                    supportingText = { Text("${titleEn.length}/$MAX_TITLE", color = AdminCreamMuted) },
                    modifier = Modifier.fillMaxWidth(), colors = fieldColors,
                )
                OutlinedTextField(
                    value = bodyEn, onValueChange = { bodyEn = it.take(MAX_BODY) },
                    label = { Text("Message (English)") }, minLines = 3,
                    supportingText = { Text("${bodyEn.length}/$MAX_BODY", color = AdminCreamMuted) },
                    modifier = Modifier.fillMaxWidth(), colors = fieldColors,
                )
                OutlinedTextField(
                    value = titleUr, onValueChange = { titleUr = it.take(MAX_TITLE) },
                    label = { Text("عنوان (اردو)") }, singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(), colors = fieldColors,
                )
                OutlinedTextField(
                    value = bodyUr, onValueChange = { bodyUr = it.take(MAX_BODY) },
                    label = { Text("پیغام (اردو)") }, minLines = 3,
                    modifier = Modifier.fillMaxWidth(), colors = fieldColors,
                )
                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = { confirming = true },
                    enabled = canSend,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AdminGold, contentColor = AdminOnGold),
                ) { Text(if (sending) "Sending…" else "Send to everyone", fontWeight = FontWeight.SemiBold) }
            }
        }
    }

    Scaffold(
        containerColor = AdminBackground,
        floatingActionButton = {
            FloatingActionButton(onClick = { showSheet = true }, containerColor = AdminGold, contentColor = AdminOnGold) {
                Icon(Icons.Outlined.Add, contentDescription = "Send a notification")
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Text(
                    "NOTIFICATIONS",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, letterSpacing = 0.18.sp, fontWeight = FontWeight.Bold),
                    color = AdminGold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Everything sent to listeners: live alerts, new content and your own messages.",
                    style = MaterialTheme.typography.bodySmall, color = AdminCreamMuted,
                )
                Spacer(Modifier.height(4.dp))
            }
            if (items.isEmpty()) {
                item { Text("Nothing sent yet.", color = AdminCreamMuted) }
            }
            items(items, key = { it.id }) { n -> NotificationCard(n, onDelete = { deleting = n }) }
        }
    }
}

@Composable
private fun NotificationCard(n: AppNotification, onDelete: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(AdminSurface)
            .border(1.dp, AdminBorder, RoundedCornerShape(12.dp))
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                listOfNotNull(kindLabel(n.kind), formatSent(n.createdAt)).joinToString(" · "),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = if (n.kind == "announcement") AdminGold else AdminCreamMuted,
            )
            IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Outlined.Delete, contentDescription = "Remove", tint = AdminCoral, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(n.titleEn, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium), color = AdminCream)
        Text(n.bodyEn, style = MaterialTheme.typography.bodyMedium, color = AdminCreamMuted)
        if (n.titleUr.isNotBlank() || n.bodyUr.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(n.titleUr, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = AdminCream)
            Text(n.bodyUr, style = MaterialTheme.typography.bodySmall, color = AdminCreamMuted)
        }
    }
}

private fun kindLabel(kind: String) = when (kind) {
    "live" -> "Live alert"
    "live_ended" -> "Broadcast ended"
    "content" -> "New content"
    else -> "Announcement"
}

private val WHEN = DateTimeFormatter.ofPattern("d MMM, h:mm a", Locale.ENGLISH)

private fun formatSent(createdAt: String?): String? =
    try { Instant.parse(createdAt).atZone(ZoneId.systemDefault()).format(WHEN) } catch (_: Exception) { null }
