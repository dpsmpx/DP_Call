// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui.home

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.telephony.ManagedCallsActivity
import com.dpsmpx.dpcall.telephony.PhoneContactsActivity

internal fun LazyListScope.homePhoneActions(context: Context, showTools: Boolean = true) {
    if (showTools) item(key = "phone-tools") {
        PhoneTools(
            onSim = { context.startActivity(Intent(context, ManagedCallsActivity::class.java)) },
            onContacts = { context.startActivity(Intent(context, PhoneContactsActivity::class.java)) }
        )
    }
}

@Composable
internal fun PhoneTools(onSim: () -> Unit, onContacts: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val padding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
        OutlinedButton(onClick = onSim, modifier = Modifier.weight(1f), contentPadding = padding) {
            Icon(Icons.Default.SimCard, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.ui_sim))
        }
        OutlinedButton(onClick = onContacts, modifier = Modifier.weight(1f), contentPadding = padding) {
            Icon(Icons.Default.Contacts, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.ui_phonebook))
        }
    }
}
