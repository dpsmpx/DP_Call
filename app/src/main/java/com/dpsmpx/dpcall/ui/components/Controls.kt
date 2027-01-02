package com.dpsmpx.dpcall.ui.components

import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dpsmpx.dpcall.R

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ActionFlow(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
internal fun SectionLink(label: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun Disclosure(label: String, expanded: Boolean, onChange: (Boolean) -> Unit) {
    val state = stringResource(if (expanded) R.string.ui_expanded else R.string.ui_collapsed)
    Row(
        Modifier.fillMaxWidth().semantics { stateDescription = state }
            .clickable(role = Role.Button) { onChange(!expanded) }
            .heightIn(min = 48.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary)
        Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
    }
}

/**
 * Reserve space for the actions even in landscape or with the keyboard up.
 * A body with its own scroll state (including lazy lists) needs bounded height.
 * Pass the original window security and dismissal options through unchanged.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DpDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    properties: DialogProperties = DialogProperties(),
    bodyScrolls: Boolean = false
) {
    Dialog(onDismissRequest, DialogProperties(
        dismissOnBackPress = properties.dismissOnBackPress,
        dismissOnClickOutside = properties.dismissOnClickOutside,
        securePolicy = properties.securePolicy,
        usePlatformDefaultWidth = false,
        decorFitsSystemWindows = properties.decorFitsSystemWindows
    )) {
        BoxWithConstraints(Modifier.imePadding().padding(horizontal = 12.dp, vertical = 8.dp)
            .widthIn(max = 540.dp).fillMaxWidth()) {
            val short = maxHeight < 400.dp
            val gap = if (short) 4.dp else 12.dp
            val headingLimit = maxHeight * 0.27f
            val actionsLimit = maxHeight * 0.36f
            Surface(modifier, shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = gap)) {
                    if (title != null || icon != null) {
                        Row(
                            Modifier.fillMaxWidth().semantics { heading() }.heightIn(max = headingLimit)
                                .verticalScroll(rememberScrollState()).padding(vertical = gap / 2),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (icon != null) CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.primary, content = icon)
                            if (title != null) ProvideTextStyle(MaterialTheme.typography.titleLarge, title)
                        }
                    }
                    if (text != null) {
                        Column(Modifier.weight(1f, fill = false).fillMaxWidth()
                            .then(if (bodyScrolls) Modifier else Modifier.verticalScroll(rememberScrollState()))) {
                            ProvideTextStyle(MaterialTheme.typography.bodyMedium, text)
                        }
                    }
                    FlowRow(Modifier.fillMaxWidth().heightIn(max = actionsLimit)
                        .verticalScroll(rememberScrollState()).padding(top = gap / 2),
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End)) {
                        dismissButton?.invoke()
                        confirmButton()
                    }
                }
            }
        }
    }
}

@Composable
internal fun PageTitle(title: String, onBack: () -> Unit) {
    Surface {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(start = 4.dp, end = 16.dp)
                .heightIn(min = 56.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.ui_back)) }
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        }
    }
}
