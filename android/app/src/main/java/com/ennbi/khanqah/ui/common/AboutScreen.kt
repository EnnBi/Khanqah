package com.ennbi.khanqah.ui.common

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ennbi.khanqah.ui.theme.NastaleeqFontFamily
import com.ennbi.khanqah.ui.utils.LocalIsUrdu
import com.ennbi.khanqah.ui.utils.ProfileStr

/** Content page for the About section. [title] picks the copy; pages with none yet show a placeholder. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(title: String, onBack: () -> Unit) {
    val ur = LocalIsUrdu.current
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        title,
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Spacer(Modifier.height(8.dp))
            val copy = if (title == ProfileStr.ABOUT_EN || title == ProfileStr.ABOUT_UR) {
                if (ur) ABOUT_KHANQAH_UR else ABOUT_KHANQAH_EN
            } else null
            if (copy != null) KhanqahStory(copy, ur) else Text(
                // TODO: replace with the real Bio copy once provided (English + Urdu).
                if (ur) "یہ مواد جلد شامل کیا جائے گا۔" else "Content will be added here shortly.",
                fontFamily = if (ur) NastaleeqFontFamily else null,
                fontSize = if (ur) 17.sp else 15.sp,
                lineHeight = if (ur) 32.sp else 24.sp,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.85f),
            )
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun KhanqahStory(copy: AboutCopy, ur: Boolean) {
    val font = if (ur) NastaleeqFontFamily else null
    val body = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.85f)
    val bodySize = if (ur) 17.sp else 15.sp
    val bodyLine = if (ur) 32.sp else 24.sp

    Text(
        copy.heading,
        modifier = Modifier.fillMaxWidth(),
        textAlign = TextAlign.Center,
        fontFamily = font,
        fontSize = if (ur) 26.sp else 24.sp,
        lineHeight = if (ur) 44.sp else 32.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onBackground,
    )
    Spacer(Modifier.height(8.dp))
    Text(
        copy.tagline,
        modifier = Modifier.fillMaxWidth(),
        textAlign = TextAlign.Center,
        fontFamily = font,
        fontSize = bodySize,
        lineHeight = bodyLine,
        color = body,
    )
    Spacer(Modifier.height(20.dp))
    Text(
        copy.couplet.joinToString("\n"),
        modifier = Modifier.fillMaxWidth(),
        textAlign = TextAlign.Center,
        fontFamily = font,
        fontSize = if (ur) 19.sp else 16.sp,
        lineHeight = if (ur) 36.sp else 26.sp,
        fontStyle = if (ur) FontStyle.Normal else FontStyle.Italic,
        color = MaterialTheme.colorScheme.onBackground,
    )
    Spacer(Modifier.height(4.dp))
    Text(
        copy.coupletSource,
        modifier = Modifier.fillMaxWidth(),
        textAlign = TextAlign.Center,
        fontFamily = font,
        fontSize = if (ur) 15.sp else 13.sp,
        color = body.copy(alpha = 0.7f),
    )
    Spacer(Modifier.height(20.dp))
    copy.paragraphs.forEach {
        Text(it, fontFamily = font, fontSize = bodySize, lineHeight = bodyLine, color = body)
        Spacer(Modifier.height(14.dp))
    }
    Spacer(Modifier.height(6.dp))
    Text(
        copy.dua,
        modifier = Modifier.fillMaxWidth(),
        textAlign = TextAlign.Center,
        fontFamily = font,
        fontSize = bodySize,
        lineHeight = bodyLine,
        color = MaterialTheme.colorScheme.onBackground,
    )
    Spacer(Modifier.height(16.dp))
    Text(
        copy.author,
        modifier = Modifier.fillMaxWidth(),
        textAlign = TextAlign.Center,
        fontFamily = font,
        fontSize = bodySize,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onBackground,
    )
    Text(
        copy.authorRole,
        modifier = Modifier.fillMaxWidth(),
        textAlign = TextAlign.Center,
        fontFamily = font,
        fontSize = if (ur) 15.sp else 13.sp,
        lineHeight = if (ur) 28.sp else 20.sp,
        color = body.copy(alpha = 0.7f),
    )
}
