// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.dpsmpx.dpcall.archive.HistoryContactScope
import com.dpsmpx.dpcall.archive.HistoryScopeHandoff

/** Only a short-lived random token crosses the non-exported activity boundary. */
internal object HistoryNavigation{
    private const val EXTRA="com.dpsmpx.dpcall.HISTORY_TOKEN"
    private val handoff=HistoryScopeHandoff(SystemClock::elapsedRealtime)
    fun open(context:Context,peer:String?,numbers:List<String>):Boolean{
        val scope=HistoryContactScope.create(peer,numbers)?:return false
        val token=handoff.issue(scope)
        return try{
            context.startActivity(Intent(context,ArchiveActivity::class.java).putExtra(EXTRA,token))
            true
        }catch(_:RuntimeException){handoff.revoke(token);false}
    }
    fun consume(intent:Intent):HistoryContactScope?{
        val token=runCatching{intent.getStringExtra(EXTRA)}.getOrNull()
        intent.removeExtra(EXTRA)
        return handoff.take(token)
    }
}
