// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.ScreeningDatasetCatalog

@Composable
internal fun ScreeningCatalogAction(enabled: Boolean, onDownload: (ScreeningDatasetCatalog.Entry) -> Unit) {
    var pending by remember { mutableStateOf<ScreeningDatasetCatalog.Entry?>(null) }
    val entries = ScreeningDatasetCatalog.approved
    if (entries.isEmpty()) {
        Text(stringResource(R.string.dataset_catalog_empty),style=MaterialTheme.typography.bodySmall)
    } else {
        Text(stringResource(R.string.dataset_catalog_title),style=MaterialTheme.typography.titleSmall)
        for (entry in entries) {
            OutlinedButton(enabled=enabled,onClick={pending=entry},modifier=Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.dataset_catalog_item,entry.source,entry.version,entry.license))
            }
        }
    }
    pending?.let { entry ->
        DpDialog(onDismissRequest={pending=null},
            title={Text(stringResource(R.string.dataset_catalog_title))},
            text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text(stringResource(R.string.dataset_catalog_confirm,entry.bytes))
                Text(entry.url,style=MaterialTheme.typography.bodySmall)
                Text(entry.sha256,style=MaterialTheme.typography.bodySmall)
            }},
            confirmButton={TextButton(enabled=enabled,onClick={pending=null;onDownload(entry)}) {
                Text(stringResource(R.string.dataset_catalog_download))
            }},
            dismissButton={TextButton(onClick={pending=null}){Text(stringResource(R.string.cancel))}})
    }
}
