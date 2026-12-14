// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui.home

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.HomeLayout
import com.dpsmpx.dpcall.archive.HomeTab

/** The dial entry is never dependent on contact/history loading or scroll position. */
@Composable
internal fun HomeNavigation(
    layout:HomeLayout,tab:Int,contactCount:Int,unseenMissed:Int,
    onSelect:(Int)->Unit,onDial:()->Unit
){
    Surface(color=MaterialTheme.colorScheme.surface,tonalElevation=2.dp){
        Row(
            Modifier.fillMaxWidth().then(if(layout.bottomNavigation)Modifier.navigationBarsPadding() else Modifier)
                .padding(horizontal=8.dp,vertical=4.dp),
            verticalAlignment=Alignment.CenterVertically
        ){
            TabRow(selectedTabIndex=layout.indexOf(tab),modifier=Modifier.weight(1f),containerColor=Color.Transparent){
                layout.tabs().forEach{entry->
                    Tab(selected=tab==entry.id,onClick={onSelect(entry.id)},text={
                        if(entry==HomeTab.CONTACTS){
                            Text(if(contactCount==0)stringResource(R.string.contacts)
                                else stringResource(R.string.contacts_count,contactCount))
                        }else if(unseenMissed>0&&tab!=HomeTab.RECENT.id){
                            Text(stringResource(R.string.call_log_missed_count,unseenMissed),
                                color=MaterialTheme.colorScheme.error)
                        }else Text(stringResource(R.string.call_log))
                    })
                }
            }
            Spacer(Modifier.width(8.dp))
            FilledTonalIconButton(onClick=onDial,modifier=Modifier.size(48.dp)){
                Icon(Icons.Default.Call,contentDescription=stringResource(R.string.sim_dial_title))
            }
        }
    }
}
