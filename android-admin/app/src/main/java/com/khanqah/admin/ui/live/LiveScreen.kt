package com.khanqah.admin.ui.live

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.khanqah.admin.data.model.Category
import com.khanqah.admin.data.model.LiveSession
import com.khanqah.admin.data.model.ScheduledSession
import com.khanqah.admin.ui.theme.*
import kotlinx.coroutines.delay

// ── Live on-air full-screen ───────────────────────────────────────────────────

@Composable
internal fun LiveOnAirScreen(session: LiveSession, isStreaming: Boolean, error: String?, listenerCount: Int, onEnd: (String) -> Unit) {
    val startEpochMs = remember(session.id) {
        session.startedAt?.let {
            runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull()
        } ?: System.currentTimeMillis()
    }
    var elapsedSeconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(session.id) {
        while (true) {
            elapsedSeconds = ((System.currentTimeMillis() - startEpochMs) / 1000).toInt().coerceAtLeast(0)
            delay(1000)
        }
    }

    val timerText = if (elapsedSeconds < 3600) {
        "%02d:%02d".format(elapsedSeconds / 60, elapsedSeconds % 60)
    } else {
        "%02d:%02d:%02d".format(elapsedSeconds / 3600, (elapsedSeconds % 3600) / 60, elapsedSeconds % 60)
    }

    val context = LocalContext.current
    val infiniteTransition = rememberInfiniteTransition(label = "livePulse")
    val dotAlpha by infiniteTransition.animateFloat(
        initialValue = 1f, targetValue = 0.15f,
        animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "dot",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AdminBackground),
    ) {
        // ── Center content ──
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // ON AIR indicator
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(9.dp)
                        .alpha(dotAlpha)
                        .background(AdminCoral, CircleShape),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    // The session is live on the server, but listeners only hear it while audio is reaching the relay.
                    if (isStreaming) "ON AIR" else "NOT REACHING LISTENERS",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 12.sp,
                        letterSpacing = 0.20.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = if (isStreaming) AdminCoral else AdminError,
                )
            }
            error?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = AdminError)
            }

            Spacer(Modifier.height(28.dp))

            // Session title
            Text(
                session.titleEn,
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Serif,
                    letterSpacing = (-0.5).sp,
                    lineHeight = 42.sp,
                ),
                color = AdminCream,
                textAlign = TextAlign.Center,
            )

            // Urdu subtitle
            if (session.titleUr.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    session.titleUr,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontStyle = FontStyle.Italic,
                        fontFamily = FontFamily.Serif,
                        letterSpacing = 0.sp,
                    ),
                    color = AdminGold.copy(alpha = 0.75f),
                    textAlign = TextAlign.Center,
                )
            }

            Spacer(Modifier.height(44.dp))

            // Timer
            Text(
                timerText,
                style = MaterialTheme.typography.displayMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Serif,
                    letterSpacing = 2.sp,
                ),
                color = AdminGold,
            )

            Spacer(Modifier.height(10.dp))

            // Listeners
            Text(
                "$listenerCount ${if (listenerCount == 1) "LISTENER" else "LISTENERS"}",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    letterSpacing = 0.16.sp,
                ),
                color = AdminCream.copy(alpha = 0.38f),
            )

            Spacer(Modifier.height(28.dp))

            // Share: a link that plays this broadcast in any browser, for people without the app
            Surface(
                shape = RoundedCornerShape(50.dp),
                color = Color.Transparent,
                border = BorderStroke(1.dp, AdminGold.copy(alpha = 0.55f)),
                modifier = Modifier
                    .clip(RoundedCornerShape(50.dp))
                    .clickable { shareLive(context, session) },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Outlined.Share,
                        contentDescription = null,
                        tint = AdminGold,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "SHARE LINK",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.12.sp,
                        ),
                        color = AdminGold,
                    )
                }
            }
        }

        // ── Stop button ──
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 24.dp, vertical = 52.dp)
                .fillMaxWidth()
                .height(60.dp)
                .shadow(
                    elevation = 12.dp,
                    shape = RoundedCornerShape(30.dp),
                    ambientColor = AdminCoral.copy(alpha = 0.35f),
                    spotColor = AdminCoral.copy(alpha = 0.45f),
                )
                .clip(RoundedCornerShape(30.dp))
                .background(AdminCoral)
                .clickable { onEnd(session.id) },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "STOP BROADCAST",
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.10.sp,
                ),
                color = Color.White,
            )
        }
    }
}

// Same link the listener app shares and opens: the website plays the broadcast in the browser.
private fun shareLive(context: Context, session: LiveSession) {
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, "Live now: ${session.titleEn}\nhttps://arrashid.ennbi.com/live/${session.id}")
    context.startActivity(Intent.createChooser(send, null))
}

// ── Next session card ─────────────────────────────────────────────────────────

@Composable
internal fun NextSessionCard(session: ScheduledSession, onUse: () -> Unit) {
    val (day, mon, time) = parseDateParts(session.scheduledAt, session.isRecurring, session.recurrenceRule)
    val recurrenceLabel = when {
        session.recurrenceRule?.contains("DAILY") == true   -> "DAILY"
        session.recurrenceRule?.contains("WEEKLY") == true  -> "WEEKLY"
        session.recurrenceRule?.contains("MONTHLY") == true -> "MONTHLY"
        else -> null
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 18.dp,
                shape = RoundedCornerShape(16.dp),
                ambientColor = AdminGold.copy(alpha = 0.22f),
                spotColor = AdminGold.copy(alpha = 0.30f),
            )
            .clip(RoundedCornerShape(16.dp))
            .background(AdminSurface)
            .border(1.dp, AdminGold.copy(alpha = 0.60f), RoundedCornerShape(16.dp))
            .clickable { onUse() }
            .padding(18.dp),
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).background(AdminGold, CircleShape))
                    Spacer(Modifier.width(7.dp))
                    Text(
                        "NEXT SCHEDULED  •  TAP TO USE",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.sp,
                            letterSpacing = 0.12.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = AdminGold,
                    )
                }
                if (recurrenceLabel != null) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = AdminGold.copy(alpha = 0.12f),
                        border = BorderStroke(0.5.dp, AdminGold.copy(alpha = 0.45f)),
                    ) {
                        Text(
                            recurrenceLabel,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.08.sp,
                            ),
                            color = AdminGold,
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = AdminGold.copy(alpha = 0.10f),
                    border = BorderStroke(0.5.dp, AdminGold.copy(alpha = 0.40f)),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp).widthIn(min = 50.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            day,
                            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                            color = AdminGold,
                            lineHeight = 30.sp,
                        )
                        Text(
                            mon,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = AdminGold.copy(alpha = 0.75f),
                        )
                    }
                }

                Spacer(Modifier.width(14.dp))

                Column(Modifier.weight(1f)) {
                    Text(
                        session.titleEn,
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = AdminCream,
                    )
                    if (session.titleUr.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(session.titleUr, fontSize = 15.sp, color = AdminGold.copy(alpha = 0.90f))
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        time,
                        style = MaterialTheme.typography.bodySmall,
                        color = AdminCream.copy(alpha = 0.45f),
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = AdminGold.copy(alpha = 0.18f), thickness = 0.5.dp)
            Spacer(Modifier.height(10.dp))
            Text(
                "Tap to prefill session details  →",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = AdminGold.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
        }
    }
}

// ── Utilities ─────────────────────────────────────────────────────────────────

internal fun List<ScheduledSession>.nextUpcoming(): ScheduledSession? {
    val now = java.time.Instant.now()
    return mapNotNull { s ->
        runCatching {
            val base = java.time.Instant.parse(s.scheduledAt)
            if (!s.isRecurring || s.recurrenceRule == null) {
                return@mapNotNull if (base.isAfter(now)) (s to base) else null
            }
            if (base.isAfter(now)) return@mapNotNull s to base
            val zone = java.time.ZoneId.systemDefault()
            var d = base.atZone(zone)
            val rule = s.recurrenceRule
            when {
                rule.contains("DAILY")   -> { while (!d.toInstant().isAfter(now)) d = d.plusDays(1) }
                rule.contains("WEEKLY")  -> { while (!d.toInstant().isAfter(now)) d = d.plusWeeks(1) }
                rule.contains("MONTHLY") -> { while (!d.toInstant().isAfter(now)) d = d.plusMonths(1) }
                else -> return@mapNotNull if (base.isAfter(now)) s to base else null
            }
            s to d.toInstant()
        }.getOrNull()
    }.minByOrNull { (_, inst) -> inst }?.first
}

internal fun parseDateParts(scheduledAt: String, isRecurring: Boolean, rule: String?): Triple<String, String, String> =
    try {
        val now  = java.time.Instant.now()
        val base = java.time.Instant.parse(scheduledAt)
        val zone = java.time.ZoneId.systemDefault()
        val inst = if (!isRecurring || rule == null || base.isAfter(now)) base else {
            var d = base.atZone(zone)
            when {
                rule.contains("DAILY")   -> { while (!d.toInstant().isAfter(now)) d = d.plusDays(1) }
                rule.contains("WEEKLY")  -> { while (!d.toInstant().isAfter(now)) d = d.plusWeeks(1) }
                rule.contains("MONTHLY") -> { while (!d.toInstant().isAfter(now)) d = d.plusMonths(1) }
            }
            d.toInstant()
        }
        val zdt = inst.atZone(zone)
        val h = zdt.hour; val m = zdt.minute
        val h12 = if (h % 12 == 0) 12 else h % 12
        val mm  = "%02d".format(m)
        val period = if (h < 12) "AM" else "PM"
        Triple(
            zdt.dayOfMonth.toString(),
            zdt.month.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH).uppercase(),
            "${zdt.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH)}, $h12:$mm $period",
        )
    } catch (_: Exception) { Triple("?", "???", scheduledAt) }
