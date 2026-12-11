package com.ennbi.khanqah.ui.notifications

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ennbi.khanqah.data.model.AppNotification
import com.ennbi.khanqah.ui.theme.NastaleeqFontFamily
import com.ennbi.khanqah.ui.utils.LocalIsUrdu
import com.ennbi.khanqah.ui.utils.NotifStr
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsScreen(
    viewModel: NotificationsViewModel,
    liveNow: Boolean,
    onBack: () -> Unit,
    onContentClick: (String) -> Unit,
    onLiveClick: () -> Unit,
) {
    val ur = LocalIsUrdu.current
    val state by viewModel.state.collectAsState()
    LaunchedEffect(Unit) { viewModel.refresh() }
    // Opening the inbox reads whatever is in it, including items that arrive while it is open.
    LaunchedEffect(state.items) { viewModel.markAllSeen() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (ur) NotifStr.TITLE_UR else NotifStr.TITLE_EN,
                        fontFamily = if (ur) NastaleeqFontFamily else null,
                        fontSize = if (ur) 20.sp else 18.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onBackground)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
    ) { padding ->
        when {
            state.items.isEmpty() && state.loading ->
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            state.items.isEmpty() ->
                Column(
                    Modifier.fillMaxSize().padding(padding).padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(Icons.Outlined.Notifications, null, Modifier.size(40.dp),
                        tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.35f))
                    Spacer(Modifier.height(12.dp))
                    Text(
                        if (state.failed) (if (ur) NotifStr.FAILED_UR else NotifStr.FAILED_EN)
                        else (if (ur) NotifStr.EMPTY_UR else NotifStr.EMPTY_EN),
                        fontFamily = if (ur) NastaleeqFontFamily else null,
                        fontSize = if (ur) 18.sp else 15.sp,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                    )
                    if (state.failed) {
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { viewModel.refresh() }) {
                            Text(if (ur) NotifStr.RETRY_UR else NotifStr.RETRY_EN,
                                fontFamily = if (ur) NastaleeqFontFamily else null)
                        }
                    }
                }
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.items, key = { it.id }) { n ->
                    NotificationRow(
                        n = n, ur = ur,
                        onClick = when {
                            n.kind == "content" && n.refId != null -> ({ onContentClick(n.refId) })
                            n.kind == "live" && liveNow -> onLiveClick
                            else -> null
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun NotificationRow(n: AppNotification, ur: Boolean, onClick: (() -> Unit)?) {
    // Urdu readers get the Urdu text when the notice has it; older entries and English readers get English.
    val title = if (ur && n.titleUr.isNotBlank()) n.titleUr else n.titleEn
    val body = if (ur && n.bodyUr.isNotBlank()) n.bodyUr else n.bodyEn
    val urduText = ur && n.titleUr.isNotBlank()
    val font = if (urduText) NastaleeqFontFamily else null
    val gold = MaterialTheme.colorScheme.tertiary

    Surface(
        modifier = Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it },
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(gold.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center,
            ) { Icon(kindIcon(n.kind), null, tint = gold, modifier = Modifier.size(20.dp)) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title, modifier = Modifier.weight(1f),
                        fontFamily = font, fontSize = if (urduText) 17.sp else 15.sp,
                        fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        formatWhen(n.createdAt, ur),
                        fontFamily = if (ur) NastaleeqFontFamily else null,
                        fontSize = if (ur) 13.sp else 11.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    body, fontFamily = font,
                    fontSize = if (urduText) 16.sp else 14.sp,
                    lineHeight = if (urduText) 28.sp else 20.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                )
            }
        }
    }
}

private fun kindIcon(kind: String): ImageVector = when (kind) {
    "live" -> Icons.Filled.GraphicEq
    "live_ended" -> Icons.Filled.StopCircle
    "content" -> Icons.Filled.LibraryMusic
    else -> Icons.Filled.Campaign
}

private val TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
private val DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

/** "3:45 PM" today, "Yesterday", then "9 Dec" (and the year once it is not this one). */
private fun formatWhen(createdAt: String?, ur: Boolean): String {
    val at = try { Instant.parse(createdAt).atZone(ZoneId.systemDefault()) } catch (_: Exception) { return "" }
    val today = LocalDate.now()
    return when (at.toLocalDate()) {
        today -> at.format(TIME)
        today.minusDays(1) -> if (ur) NotifStr.YESTERDAY_UR else NotifStr.YESTERDAY_EN
        else -> if (at.year == today.year) at.format(DAY) else at.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH))
    }
}
