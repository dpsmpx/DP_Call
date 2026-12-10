// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.telecom.Call
import android.telecom.InCallService

/** Platform lifecycle foundation. Intentionally NOT declared in AndroidManifest
 * until incoming/outgoing UI, notification, role-loss and device tests are ready.
 * This class does not yet make DP Call eligible to be the default dialer. */
class ManagedInCallService:InCallService() {
    internal val adapter by lazy { ManagedTelecomAdapter() }
    override fun onCallAdded(call:Call) {
        super.onCallAdded(call)
        adapter.add(call)
    }
    override fun onCallRemoved(call:Call) {
        try {adapter.remove(call)}
        finally {super.onCallRemoved(call)}
    }
    override fun onDestroy() {
        try {adapter.clear()}
        finally {super.onDestroy()}
    }
}
