// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.dpsmpx.dpcall.archive.HistoryLaunchRequest
import com.dpsmpx.dpcall.archive.HistoryTokenHandoff
import com.dpsmpx.dpcall.archive.HistorySource

/** Only a short-lived random token crosses the non-exported activity boundary. */
internal object HistoryNavigation{
    private const val EXTRA="com.dpsmpx.dpcall.HISTORY_TOKEN"
    private val handoff=HistoryTokenHandoff<HistoryLaunchRequest>(SystemClock::elapsedRealtime)
    fun open(context:Context,peer:String?,numbers:List<String>):Boolean{
        val request=HistoryLaunchRequest.contact(peer,numbers)?:return false
        return launch(context,request)
    }
    fun openAll(context:Context,source:HistorySource=HistorySource.ALL):Boolean=
        launch(context,HistoryLaunchRequest.all(source))

    private fun launch(context:Context,request:HistoryLaunchRequest):Boolean{
        val token=handoff.issue(request)
        return try{
            context.startActivity(Intent(context,ArchiveActivity::class.java).putExtra(EXTRA,token))
            true
        }catch(_:RuntimeException){handoff.revoke(token);false}
    }
    fun consume(intent:Intent):HistoryLaunchRequest?{
        val token=runCatching{intent.getStringExtra(EXTRA)}.getOrNull()
        intent.removeExtra(EXTRA)
        return handoff.take(token)
    }
}
