// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog.Calls
import androidx.core.content.ContextCompat
import com.dpsmpx.dpcall.archive.*

internal data class SystemCallLogScan(val entries:List<SystemCallEntry>,val truncated:Boolean,val skipped:Int)

/** Explicit foreground read only. No account IDs, cached names, writes or
 * background collection. Source may include non-SIM system-managed calls. */
internal object SystemCallLogSource{
    fun allowed(context:Context)=ExperimentalDialer.isHeld(context)&&
        ContextCompat.checkSelfPermission(context,Manifest.permission.READ_CALL_LOG)==PackageManager.PERMISSION_GRANTED
    fun scan(context:Context,guard:()->Unit):SystemCallLogScan{
        guard()
        if(!allowed(context))throw SecurityException("Call log access unavailable")
        val columns=arrayOf(Calls._ID,Calls.DATE,Calls.DURATION,Calls.TYPE,Calls.NUMBER,Calls.NUMBER_PRESENTATION)
        val uri=Calls.CONTENT_URI.buildUpon().appendQueryParameter(Calls.LIMIT_PARAM_KEY,
            (SystemCallHistory.MAX_SCAN+1).toString()).build()
        val rows=ArrayList<SystemCallEntry>()
        var seen=0;var skipped=0;var truncated=false
        val cursor=context.contentResolver.query(uri,columns,null,null,"${Calls.DATE} DESC, ${Calls._ID} DESC")
            ?:throw java.io.IOException("Call log unavailable")
        cursor.use{c->
            while(c.moveToNext()){
                guard()
                if(seen++>=SystemCallHistory.MAX_SCAN){truncated=true;break}
                if((0..3).any{c.isNull(it)}||c.getLong(0)<0||c.getLong(1)<=0||c.getLong(2)<0){skipped++;continue}
                val kind=when(c.getInt(3)){
                    Calls.INCOMING_TYPE->SystemCallKind.INCOMING
                    Calls.OUTGOING_TYPE->SystemCallKind.OUTGOING
                    Calls.MISSED_TYPE->SystemCallKind.MISSED
                    Calls.REJECTED_TYPE->SystemCallKind.REJECTED
                    Calls.BLOCKED_TYPE->SystemCallKind.BLOCKED
                    Calls.ANSWERED_EXTERNALLY_TYPE->SystemCallKind.ANSWERED_ELSEWHERE
                    else->SystemCallKind.OTHER
                }
                val number=ManagedCallPrivacy.visibleNumber(c.getString(4),
                    !c.isNull(5)&&c.getInt(5)==Calls.PRESENTATION_ALLOWED)
                rows.add(SystemCallEntry(c.getLong(0),c.getLong(1),c.getLong(2),kind,number))
            }
        }
        guard()
        if(!allowed(context))throw SecurityException("Call log access lost")
        val unique=SystemCallHistory.uniqueScan(rows)
        return SystemCallLogScan(unique,truncated,skipped+rows.size-unique.size)
    }
}
