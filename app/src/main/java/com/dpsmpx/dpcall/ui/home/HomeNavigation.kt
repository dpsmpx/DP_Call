// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui.home

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.HomeLayout
import com.dpsmpx.dpcall.archive.HomeTab

/** Dial entry and all semantic destinations survive presentation changes. */
@Composable
internal fun HomeNavigation(
    layout:HomeLayout,tab:Int,contactCount:Int,unseenMissed:Int,
    onSelect:(Int)->Unit,onDial:()->Unit,
    onAdd:(()->Unit)?=null,phoneDirectory:Boolean=false
){
    val visible=layout.visibleTabs()
    val hidden=layout.hiddenTabs()
    var expanded by remember(layout,tab){mutableStateOf(false)}
    Surface(color=MaterialTheme.colorScheme.surface,tonalElevation=2.dp){
        Row(
            Modifier.fillMaxWidth().then(if(layout.bottomNavigation)Modifier.navigationBarsPadding() else Modifier)
                .padding(horizontal=8.dp,vertical=4.dp),
            verticalAlignment=Alignment.CenterVertically
        ){
            if(hidden.isEmpty()){
                TabRow(selectedTabIndex=layout.indexOf(tab),modifier=Modifier.weight(1f),containerColor=Color.Transparent){
                    visible.forEach{entry->
                        Tab(selected = tab == entry.id, onClick = { onSelect(entry.id) }) {
                            Box(Modifier.heightIn(min = 48.dp).padding(horizontal = 4.dp),
                                contentAlignment = Alignment.Center) {
                                ProvideTextStyle(MaterialTheme.typography.labelLarge) {
                                    HomeSectionLabel(entry, contactCount, unseenMissed)
                                }
                            }
                        }
                    }
                }
            }else{
                // No misleading TabRow indicator when the active destination is hidden.
                visible.singleOrNull()?.let{entry->
                    FilterChip(selected=entry.id==tab,onClick={onSelect(entry.id)},
                        label={HomeSectionLabel(entry,contactCount,unseenMissed)},modifier=Modifier.weight(1f))
                    Spacer(Modifier.width(4.dp))
                }
                Box(Modifier.weight(1f)){
                    OutlinedButton(onClick={expanded=true},modifier=Modifier.fillMaxWidth(),
                        contentPadding=PaddingValues(horizontal=8.dp,vertical=6.dp)){
                        val active=hidden.firstOrNull{it.id==tab}
                        if(active!=null){
                            Column(Modifier.weight(1f)){
                                HomeSectionLabel(active,contactCount,unseenMissed)
                                if(active!=HomeTab.RECENT&&HomeTab.RECENT in hidden&&unseenMissed>0)
                                    Text(stringResource(R.string.home_layout_sections_missed,unseenMissed),
                                        color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.labelSmall,
                                        maxLines=1,overflow=TextOverflow.Ellipsis)
                            }
                        }else{
                            val missed=HomeTab.RECENT in hidden&&unseenMissed>0
                            Text(if(missed)stringResource(R.string.home_layout_sections_missed,unseenMissed)
                                else stringResource(R.string.home_layout_sections),
                                color=if(missed)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                                modifier=Modifier.weight(1f),maxLines=2,overflow=TextOverflow.Ellipsis)
                        }
                        Icon(Icons.Default.ArrowDropDown,contentDescription=stringResource(R.string.home_layout_sections))
                    }
                    DropdownMenu(expanded=expanded,onDismissRequest={expanded=false}){
                        hidden.forEach{entry->
                            DropdownMenuItem(text={HomeSectionLabel(entry,contactCount,unseenMissed)},
                                onClick={expanded=false;onSelect(entry.id)},
                                trailingIcon={if(tab==entry.id)Text(stringResource(R.string.home_layout_current_section),
                                    style=MaterialTheme.typography.labelSmall)})
                        }
                    }
                }
            }
            // Keep both shortcuts outside the list, including when navigation moves to the top.
            if (layout.showAddContact && onAdd != null) {
                val wide = LocalConfiguration.current.screenWidthDp >= 520 * LocalDensity.current.fontScale
                if (wide && !phoneDirectory) {
                    TextButton(onClick = onAdd) {
                        Icon(Icons.Default.PersonAdd, null)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.contact))
                    }
                } else {
                    IconButton(onClick = onAdd) {
                        if (phoneDirectory) Icon(Icons.Default.Contacts, stringResource(R.string.phone_contacts_title))
                        else Icon(Icons.Default.PersonAdd, stringResource(R.string.add_contact))
                    }
                }
            }
            Spacer(Modifier.width(4.dp))
            FilledIconButton(onClick=onDial,modifier=Modifier.size(48.dp)){
                Icon(Icons.Default.Dialpad,contentDescription=stringResource(R.string.sim_dial_title))
            }
        }
    }
}

@Composable
private fun HomeSectionLabel(entry:HomeTab,contactCount:Int,unseenMissed:Int){
    when{
        entry==HomeTab.CONTACTS->Text(if(contactCount==0)stringResource(R.string.contacts)
            else stringResource(R.string.contacts_count,contactCount),maxLines=2,overflow=TextOverflow.Ellipsis)
        unseenMissed>0->Text(stringResource(R.string.call_log_missed_count,unseenMissed),
            color=MaterialTheme.colorScheme.error,maxLines=2,overflow=TextOverflow.Ellipsis)
        else->Text(stringResource(R.string.call_log),maxLines=2,overflow=TextOverflow.Ellipsis)
    }
}
