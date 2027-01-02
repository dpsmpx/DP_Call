// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import java.time.Instant
import java.time.ZoneId
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

private fun statsTypeLabel(type:HistoryType)=when(type){
    HistoryType.ALL->R.string.system_history_all_kinds
    HistoryType.INCOMING->R.string.system_history_incoming
    HistoryType.OUTGOING->R.string.system_history_outgoing
    HistoryType.MISSED->R.string.system_history_missed
    HistoryType.REJECTED->R.string.system_history_rejected
    HistoryType.NOT_CONNECTED->R.string.log_not_connected
    HistoryType.BLOCKED->R.string.system_history_blocked
    HistoryType.ELSEWHERE->R.string.system_history_elsewhere
    HistoryType.OTHER->R.string.sim_audio_unknown
}
@Composable
internal fun CommunicationStatisticsDialog(rows:List<UnifiedHistoryRow>,peerRecordings:PeerRecordingIndex,
    peerUnavailable:Boolean,contactsUnavailable:Boolean,
    onTopics:suspend (CommunicationWindow)->CommunicationTopicReport,onDismiss:()->Unit){
    var period by remember{mutableStateOf(CommunicationPeriod.ALL)}
    var menu by remember{mutableStateOf(false)}
    val now=remember{Instant.now()}
    val zone=remember{ZoneId.systemDefault()}
    val locale=androidx.compose.ui.platform.LocalContext.current.resources.configuration.locales[0]
    val window=remember(rows,period,now,zone){CommunicationStats.select(rows,period,now,zone)}
    val stats=remember(window,peerRecordings){CommunicationStats.calculate(window,peerRecordings)}
    val scroll=rememberScrollState()
    var topicsOpen by remember(window){mutableStateOf(false)}
    if(topicsOpen){
        CommunicationTopicsDialog(window,period,onTopics){topicsOpen=false}
        return
    }
    DpDialog(
        bodyScrolls = true, onDismissRequest=onDismiss,title={Text(stringResource(R.string.archive_stats_title))},
        text={Column(Modifier.verticalScroll(scroll),verticalArrangement=Arrangement.spacedBy(6.dp)){
            Text(stringResource(R.string.archive_stats_notice),style=MaterialTheme.typography.bodySmall)
            if(peerUnavailable)Text(stringResource(R.string.unified_history_peer_error),color=MaterialTheme.colorScheme.error)
            if(contactsUnavailable)Text(stringResource(R.string.system_history_contacts_unavailable),style=MaterialTheme.typography.bodySmall)
            Box{
                OutlinedButton(onClick={menu=true}){
                    Text(if(period.days==0)stringResource(R.string.phone_contacts_all)else stringResource(R.string.archive_stats_period,period.days))
                }
                DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
                    CommunicationPeriod.entries.forEach{item->
                        DropdownMenuItem(text={Text(if(item.days==0)stringResource(R.string.phone_contacts_all)else stringResource(R.string.archive_stats_period,item.days))},
                            onClick={period=item;menu=false})
                    }
                }
            }
            Text(stringResource(R.string.archive_stats_total,stats.events),style=MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.archive_topics_hint),style=MaterialTheme.typography.bodySmall)
            OutlinedButton(enabled=stats.events>0,onClick={topicsOpen=true}){
                Text(stringResource(R.string.archive_topics_action))
            }
            if(stats.invalidTime>0)Text(stringResource(R.string.archive_stats_invalid_time,stats.invalidTime),color=MaterialTheme.colorScheme.error)
            if(stats.outsidePeriod>0)Text(stringResource(R.string.archive_stats_outside,stats.outsidePeriod),style=MaterialTheme.typography.bodySmall)
            for((label,value) in listOf(R.string.directory_p2p to stats.peer,R.string.unified_history_system to stats.system)){
                HorizontalDivider()
                Text(stringResource(label),style=MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.archive_stats_source,value.events,value.reportedSeconds,value.withRecordings))
                Text(stringResource(R.string.archive_stats_direction,value.incoming,value.outgoing,value.directionUnknown))
            }
            if(stats.durationSaturated)Text(stringResource(R.string.archive_stats_duration_limit),color=MaterialTheme.colorScheme.error)
            HorizontalDivider()
            Text(stringResource(R.string.archive_stats_outcomes),style=MaterialTheme.typography.titleSmall)
            for((kind,count) in stats.outcomes.toList().sortedBy{it.first.ordinal}){
                Text(stringResource(statsTypeLabel(kind))+": "+count)
            }
            Text(stringResource(R.string.archive_stats_days),style=MaterialTheme.typography.titleSmall)
            for((index,count) in stats.weekdays.withIndex()){
                Text(DayOfWeek.of(index+1).getDisplayName(TextStyle.FULL,locale)+": "+count)
            }
            Text(stringResource(R.string.archive_stats_hours,zone.id),style=MaterialTheme.typography.titleSmall)
            for((hour,count) in stats.hours.withIndex()){
                if(count>0)Text(String.format(Locale.ROOT,"%02d:00",hour)+": "+count)
            }
            HorizontalDivider()
            Text(stringResource(R.string.archive_stats_identifiers,stats.identifiers.size,stats.identifierCount),style=MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.archive_stats_hidden,stats.hiddenIdentifiers),style=MaterialTheme.typography.bodySmall)
            for(item in stats.identifiers){
                Text(stringResource(if(item.source==HistorySource.P2P)R.string.directory_p2p else R.string.unified_history_system)+": "+item.events,
                    style=MaterialTheme.typography.labelMedium)
                item.name?.let{Text(it)}
                Text(item.identifier,style=MaterialTheme.typography.bodySmall)
            }
        }},confirmButton={TextButton(onClick=onDismiss){Text(stringResource(R.string.close))}})
}
