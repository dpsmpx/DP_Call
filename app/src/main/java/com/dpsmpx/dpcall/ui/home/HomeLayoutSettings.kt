// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui.home

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.HomeLayout
import com.dpsmpx.dpcall.archive.HomeTab
import com.dpsmpx.dpcall.archive.HomeBlock
import com.dpsmpx.dpcall.data.AppSettings
import com.dpsmpx.dpcall.telephony.ManagedCallsActivity
import com.dpsmpx.dpcall.telephony.PhoneContactsActivity

@Composable
internal fun HomeLayoutSettings(settings:AppSettings){
    val layout by settings.homeLayout.collectAsStateWithLifecycle()
    val context=LocalContext.current
    var expanded by remember{mutableStateOf(false)}
    TextButton(onClick={expanded=!expanded},modifier=Modifier.fillMaxWidth()){
        Text(stringResource(R.string.home_layout_title))
    }
    if(!expanded)return
    Text(stringResource(R.string.home_layout_start_hint),style=MaterialTheme.typography.bodySmall)
    Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
        FilterChip(selected=layout.start==HomeTab.RECENT,
            onClick={settings.updateHomeLayout{it.copy(start=HomeTab.RECENT)}},
            label={Text(stringResource(R.string.call_log))})
        FilterChip(selected=layout.start==HomeTab.CONTACTS,
            onClick={settings.updateHomeLayout{it.copy(start=HomeTab.CONTACTS)}},
            label={Text(stringResource(R.string.contacts))})
    }
    LayoutOption(stringResource(R.string.home_layout_recent_first),layout.recentFirst){
        value->settings.updateHomeLayout{it.copy(recentFirst=value)}
    }
    Text(stringResource(R.string.home_layout_tab_visibility_hint),style=MaterialTheme.typography.bodySmall)
    LayoutOption(stringResource(R.string.home_layout_show_recent_tab),layout.showRecentTab){value->
        settings.updateHomeLayout{it.setTabVisible(HomeTab.RECENT,value)}
    }
    LayoutOption(stringResource(R.string.home_layout_show_contacts_tab),layout.showContactsTab){value->
        settings.updateHomeLayout{it.setTabVisible(HomeTab.CONTACTS,value)}
    }
    LayoutOption(stringResource(R.string.home_layout_compact),layout.compact){
        value->settings.updateHomeLayout{it.copy(compact=value)}
    }
    LayoutOption(stringResource(R.string.home_layout_own_code),layout.showOwnCode){
        value->settings.updateHomeLayout{it.copy(showOwnCode=value)}
    }
    LayoutOption(stringResource(R.string.home_layout_phone_tools),layout.showPhoneTools){
        value->settings.updateHomeLayout{it.copy(showPhoneTools=value)}
    }
    LayoutOption(stringResource(R.string.home_layout_bottom_navigation),layout.bottomNavigation){
        value->settings.updateHomeLayout{it.copy(bottomNavigation=value)}
    }
    LayoutOption(stringResource(R.string.home_layout_add_contact),layout.showAddContact){
        value->settings.updateHomeLayout{it.copy(showAddContact=value)}
    }
    HomeBlockOrderSettings(layout,onMove={block,delta->
        settings.updateHomeLayout{it.moveBlock(block,delta)}
    })
    TextButton(onClick={context.startActivity(Intent(context,ManagedCallsActivity::class.java))}){
        Text(stringResource(R.string.managed_calls_title))
    }
    TextButton(onClick={context.startActivity(Intent(context,PhoneContactsActivity::class.java))}){
        Text(stringResource(R.string.phone_contacts_title))
    }
    TextButton(enabled=layout!=HomeLayout(),onClick={settings.updateHomeLayout{HomeLayout()}}){
        Text(stringResource(R.string.home_layout_reset))
    }
}
@Composable
private fun LayoutOption(title:String,checked:Boolean,onChange:(Boolean)->Unit){
    Row(Modifier.fillMaxWidth().toggleable(value=checked,role=Role.Switch,onValueChange=onChange)
        .padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically){
        Text(title,Modifier.weight(1f))
        Switch(checked=checked,onCheckedChange=null)
    }
}

@Composable
private fun HomeBlockOrderSettings(layout:HomeLayout,onMove:(HomeBlock,Int)->Unit){
    Text(stringResource(R.string.home_layout_block_order),style=MaterialTheme.typography.titleSmall)
    Text(stringResource(R.string.home_layout_block_order_hint),style=MaterialTheme.typography.bodySmall)
    val blocks=layout.blockOrder.blocks
    blocks.forEachIndexed{index,block->
        val title=stringResource(when(block){
            HomeBlock.PHONE_TOOLS->R.string.home_layout_block_tools
            HomeBlock.OWN_CODE->R.string.home_layout_block_code
            HomeBlock.DIRECTORY->R.string.home_layout_block_directory
        })
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){
                Text(title)
                if(block !in layout.visibleBlocks())Text(stringResource(R.string.home_layout_block_hidden),
                    style=MaterialTheme.typography.bodySmall)
            }
            TextButton(enabled=index>0,onClick={onMove(block,-1)}){
                Text(stringResource(R.string.home_layout_move_up))
            }
            TextButton(enabled=index<blocks.lastIndex,onClick={onMove(block,1)}){
                Text(stringResource(R.string.home_layout_move_down))
            }
        }
    }
}
