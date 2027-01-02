// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui.call

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.ui.theme.DPCallTheme

internal val AnswerColor = Color(0xFF087855)
internal val EndColor = Color(0xFFCD354A)

@Composable
internal fun PhoneBackdrop(content: @Composable () -> Unit) {
    DPCallTheme(darkTheme = true, dynamicColor = false) {
        Surface(color = Color(0xFF0D161D), contentColor = Color(0xFFF2F7F9)) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
                Color(0xFF193B43), Color(0xFF11242E), Color(0xFF0C141C)
            ))), contentAlignment = Alignment.Center) { content() }
        }
    }
}

@Composable
internal fun PhonePortrait(name: String?, compact: Boolean = false) {
    val size = if (compact) 90.dp else 148.dp
    val accent = MaterialTheme.colorScheme.primary
    Box(Modifier.size(size).border(1.dp, accent.copy(alpha = .14f), CircleShape),
        contentAlignment = Alignment.Center) {
        Box(Modifier.size(size * .86f).background(accent.copy(alpha = .08f), CircleShape))
        Box(Modifier.size(size * .72f).background(Brush.linearGradient(
            listOf(Color(0xFFBDF4E6), Color(0xFF70C4C3))), CircleShape), contentAlignment = Alignment.Center) {
            val letters = name.orEmpty().trim().split(Regex("\\s+")).take(2)
                .mapNotNull { it.firstOrNull()?.takeIf(Char::isLetter) }.joinToString("").uppercase()
            val ink = Color(0xFF103C42)
            if (letters.isBlank()) Icon(Icons.Default.Person, null, Modifier.size(size * .4f), tint = ink)
            else Text(letters, color = ink, fontWeight = FontWeight.Medium, fontSize = if(compact) 23.sp else 36.sp,
                maxLines = 1)
        }
    }
}

@Composable
internal fun PhoneAction(icon: ImageVector, label: String, onClick: () -> Unit,
                         enabled: Boolean = true, selected: Boolean = false, color: Color? = null,
                         large: Boolean = false, modifier: Modifier = Modifier) {
    val compact = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 680 || LocalDensity.current.fontScale > 1.2f
    val size = when {
        large && compact -> 60.dp
        large -> 76.dp
        compact -> 48.dp
        else -> 58.dp
    }
    val bg = color ?: if (selected) MaterialTheme.colorScheme.primary else Color(0xFF2A3D48)
    Column(modifier.semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
        FilledIconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(size),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = bg,
                contentColor = if (selected && color == null) MaterialTheme.colorScheme.onPrimary else Color.White)) {
            Icon(icon, label, Modifier.size(if (large) 34.dp else 26.dp))
        }
        Spacer(Modifier.height(if (compact) 4.dp else 7.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
            color = if (enabled) Color(0xFFE0EBEF) else Color(0xFF92A2AB),
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun PhoneStage(source: String, minimize: () -> Unit, controls: @Composable () -> Unit,
                        header: (@Composable () -> Unit)? = null,
                        content: @Composable ColumnScope.(Boolean) -> Unit) {
    PhoneBackdrop {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val wide = maxWidth > maxHeight && maxWidth >= 520.dp
            val short = maxHeight < 680.dp || LocalDensity.current.fontScale > 1.2f
            val identity: @Composable (Modifier) -> Unit = { modifier ->
                Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = if (short) 4.dp else 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center) { content(short) }
            }
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (header != null) header() else Box(Modifier.fillMaxWidth().height(52.dp), contentAlignment = Alignment.Center) {
                    IconButton(onClick = minimize, modifier = Modifier.align(Alignment.CenterStart).padding(start = 4.dp)) {
                        Icon(Icons.Default.KeyboardArrowDown, stringResource(R.string.minimize))
                    }
                    Text(source, color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge, letterSpacing = 1.4.sp)
                }
                if (wide) {
                    Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        identity(Modifier.weight(1f))
                        Box(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp)) { controls() }
                    }
                } else {
                    identity(Modifier.weight(1f, fill = true).fillMaxWidth())
                    Box(Modifier.widthIn(max = 440.dp).fillMaxWidth().heightIn(max = this@BoxWithConstraints.maxHeight * (if (short) .60f else .56f))
                        .verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = if (short) 4.dp else 20.dp)) {
                        controls()
                    }
                }
            }
        }
    }
}

@Composable
internal fun IncomingPage(name: String?, number: String?, sim: Boolean, minimize: () -> Unit,
                          answer: () -> Unit, reject: () -> Unit, pending: Boolean = false,
                          waiting: Boolean = false, warning: String? = null) {
    PhoneStage(if (sim) "SIM" else "DP Call", minimize, controls = {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            PhoneAction(Icons.Default.CallEnd, stringResource(if(sim) R.string.managed_reject else R.string.decline),
                reject, !pending, color = EndColor, large = true, modifier = Modifier.widthIn(max = 132.dp))
            PhoneAction(Icons.Default.Call, stringResource(if(sim) R.string.managed_answer else R.string.accept),
                answer, !pending, color = AnswerColor, large = true, modifier = Modifier.widthIn(max = 132.dp))
        }
    }) { compact ->
        PhonePortrait(name, compact)
        Spacer(Modifier.height(if(compact) 12.dp else 26.dp))
        CallerName(name, number)
        Spacer(Modifier.height(12.dp))
        Text(stringResource(when {
            pending -> R.string.managed_lifecycle_pending
            waiting -> R.string.managed_waiting_call
            else -> R.string.incoming_call
        }), color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
        if (waiting) Text(stringResource(R.string.managed_waiting_notice), style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        if (warning != null) Text(warning, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun CallerName(name: String?, number: String?) {
    Text(name ?: number ?: stringResource(R.string.managed_call_private), fontSize = 30.sp, lineHeight = 36.sp,
        fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    if (name != null && number != null) Text(number, style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
}
