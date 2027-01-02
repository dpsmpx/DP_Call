// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui.home

import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeTopBar(onArchive: () -> Unit, onInvite: () -> Unit, onSettings: () -> Unit) {
    val compact = LocalConfiguration.current.screenWidthDp < 380 * LocalDensity.current.fontScale
    TopAppBar(
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!compact) {
                    Icon(Icons.Default.GraphicEq, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(6.dp))
                }
                Text("DP Call", fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        },
        actions = {
            if (compact) FilledTonalIconButton(onClick = onArchive) {
                Icon(Icons.AutoMirrored.Filled.LibraryBooks, stringResource(R.string.archive_open))
            } else FilledTonalButton(onClick = onArchive, contentPadding = PaddingValues(horizontal = 12.dp)) {
                Icon(Icons.AutoMirrored.Filled.LibraryBooks, stringResource(R.string.archive_open), Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.phone_archive))
            }
            IconButton(onClick = onInvite) { Icon(Icons.Default.GroupAdd, stringResource(R.string.invite)) }
            IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, stringResource(R.string.settings)) }
        }
    )
}
