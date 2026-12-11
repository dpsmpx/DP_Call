// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.content.Intent
import android.telecom.Call
import android.telecom.InCallService
import java.util.UUID

/** Intentionally not registered: role enablement requires notification,
 * emergency, account selection and real-device acceptance. */
class ManagedInCallService:InCallService() {
    private var owner:UUID?=null
    internal val adapter by lazy { ManagedTelecomAdapter(onChanged={owner?.let(ManagedCallUiBridge::publish)}) }
    override fun onCallAdded(call:Call) {
        super.onCallAdded(call)
        if(owner==null)owner=ManagedCallUiBridge.bind(adapter)
        adapter.add(call)
    }
    override fun onCallRemoved(call:Call) {
        try {adapter.remove(call)}
        finally {super.onCallRemoved(call)}
    }
    private fun release(){
        owner?.let(ManagedCallUiBridge::release)
        owner=null
        adapter.clear()
    }
    override fun onUnbind(intent:Intent?):Boolean{
        release()
        return super.onUnbind(intent)
    }
    override fun onDestroy() {
        try {release()}
        finally {super.onDestroy()}
    }
}
