// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import com.dpsmpx.dpcall.archive.ContactSimHandoff
import com.dpsmpx.dpcall.archive.ContactSimPolicy
import com.dpsmpx.dpcall.archive.PhoneContactCandidate
import com.dpsmpx.dpcall.archive.PhonePeerLink
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.data.ContactsRepository
import com.dpsmpx.dpcall.webrtc.CallState
import java.util.UUID

/** Re-read both directories; all final session and foreground checks occur after suspension. */
internal object ContactSimAuthorization {
    fun free():Boolean=CallManager.uiState.value.state==CallState.IDLE&&!ManagedCallUiBridge.occupiesCallSession()
    suspend fun allowed(context:Context,lifecycle:Lifecycle,row:PhoneContactCandidate,guard:()->Boolean):Boolean {
        val rows=PhoneContactsRepository(context).list()
        val peers=if(row.peerLink!=null)ContactsRepository(context.applicationContext).getAllStrict()
            .map{PhonePeerLink(it.code,it.createdAt)} else emptyList()
        val mode=row.peerLink?.takeIf{it.valid()}?.let{ContactRoutePreferences(context).effective(it)}
        return guard()&&ContactSimPolicy.allowed(row,rows,peers,mode,free(),RouteForeground.isAllowed(context,lifecycle))
    }
}
internal object ContactSimNavigation {
    const val EXTRA="com.dpsmpx.dpcall.CONTACT_SIM_TOKEN"
    private val handoff=ContactSimHandoff(SystemClock::elapsedRealtime)
    fun issue(row:PhoneContactCandidate)=handoff.issue(row)
    fun revoke(token:UUID)=handoff.revoke(token)
    fun take(intent:Intent,number:String):PhoneContactCandidate?{
        val token=runCatching{UUID.fromString(intent.getStringExtra(EXTRA))}.getOrNull()
        // Preserve the scoped marker on the Intent. Activity recreation or replay must
        // fail closed rather than turn a consumed contact action into ordinary dialing.
        return handoff.take(token,number)
    }
}
