// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.ManagedAccountChoice
import java.util.UUID

@Composable
internal fun PreDialSimSelector(options: List<ManagedAccountChoice>, selected: UUID?, checked: Boolean,
                                enabled: Boolean, onRefresh: () -> Unit, onSelect: (UUID?) -> Unit) {
    Text(stringResource(R.string.predial_sim_title), style = MaterialTheme.typography.titleSmall)
    Text(stringResource(R.string.predial_sim_hint), style = MaterialTheme.typography.bodySmall)
    Text(stringResource(R.string.fallback_tariff_unknown),style=MaterialTheme.typography.bodySmall)
    OutlinedButton(onClick = onRefresh, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.predial_sim_refresh))
    }
    if (checked && options.isEmpty()) Text(stringResource(R.string.predial_sim_unavailable), style = MaterialTheme.typography.bodySmall)
    if (options.isNotEmpty() || selected != null) {
        Row {
            RadioButton(selected = selected == null, onClick = { onSelect(null) }, enabled = enabled)
            Text(stringResource(R.string.predial_sim_system), modifier = Modifier.padding(top = 12.dp))
        }
        options.forEachIndexed { index, choice ->
            Row {
                RadioButton(selected = selected == choice.token, onClick = { onSelect(choice.token) }, enabled = enabled)
                Text(stringResource(R.string.predial_sim_account, index + 1, choice.label.orEmpty()), modifier = Modifier.padding(top = 12.dp))
            }
        }
        if (selected != null && options.none { it.token == selected })
            Text(stringResource(R.string.predial_sim_stale), color = MaterialTheme.colorScheme.error)
    }
}
