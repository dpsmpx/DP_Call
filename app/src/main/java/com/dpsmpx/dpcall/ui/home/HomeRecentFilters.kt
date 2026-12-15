// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui.home

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.PeerHistoryOutcome
import com.dpsmpx.dpcall.archive.RecentHistoryFilter

@Composable
internal fun HomeRecentFilters(
    filter:RecentHistoryFilter,shown:Int,total:Int,onQuery:(String)->Unit,
    onDirection:(RecentHistoryFilter.Direction)->Unit,onOutcome:(PeerHistoryOutcome?)->Unit,onReset:()->Unit
){
    var directions by remember{mutableStateOf(false)}
    var outcomes by remember{mutableStateOf(false)}
    Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
        OutlinedTextField(filter.query,onQuery,singleLine=true,modifier=Modifier.fillMaxWidth(),
            label={Text(stringResource(R.string.home_history_search))})
        Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
            Box(Modifier.weight(1f)){
                OutlinedButton(onClick={directions=true},modifier=Modifier.fillMaxWidth()){
                    Text(stringResource(directionLabel(filter.direction)))
                }
                DropdownMenu(expanded=directions,onDismissRequest={directions=false}){
                    RecentHistoryFilter.Direction.entries.forEach{direction->
                        DropdownMenuItem(text={Text(stringResource(directionLabel(direction)))},
                            onClick={directions=false;onDirection(direction)})
                    }
                }
            }
            Box(Modifier.weight(1f)){
                OutlinedButton(onClick={outcomes=true},modifier=Modifier.fillMaxWidth()){
                    Text(stringResource(outcomeLabel(filter.outcome)))
                }
                DropdownMenu(expanded=outcomes,onDismissRequest={outcomes=false}){
                    (listOf<PeerHistoryOutcome?>(null)+PeerHistoryOutcome.entries).forEach{outcome->
                        DropdownMenuItem(text={Text(stringResource(outcomeLabel(outcome)))},
                            onClick={outcomes=false;onOutcome(outcome)})
                    }
                }
            }
        }
        Text(stringResource(R.string.home_history_count,shown,total),style=MaterialTheme.typography.bodySmall)
        if(filter.active)TextButton(onClick=onReset){Text(stringResource(R.string.home_history_reset))}
    }
}

private fun directionLabel(direction:RecentHistoryFilter.Direction):Int=when(direction){
    RecentHistoryFilter.Direction.ALL->R.string.home_history_direction_all
    RecentHistoryFilter.Direction.INCOMING->R.string.home_history_direction_in
    RecentHistoryFilter.Direction.OUTGOING->R.string.home_history_direction_out
}

private fun outcomeLabel(outcome:PeerHistoryOutcome?):Int=when(outcome){
    null->R.string.home_history_outcome_all
    PeerHistoryOutcome.ANSWERED->R.string.home_history_answered
    PeerHistoryOutcome.MISSED->R.string.home_history_missed
    PeerHistoryOutcome.DECLINED->R.string.home_history_declined
    PeerHistoryOutcome.NOT_CONNECTED->R.string.home_history_not_connected
}
