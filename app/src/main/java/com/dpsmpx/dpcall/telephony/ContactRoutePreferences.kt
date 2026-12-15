// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.content.Context
import com.dpsmpx.dpcall.archive.ContactRoutePolicy
import com.dpsmpx.dpcall.archive.PhonePeerLink

/** Local preference only, never stores phone numbers or grants permission to place a call. */
internal class ContactRoutePreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("contact_route_preferences", Context.MODE_PRIVATE)
    fun global(): ContactRoutePolicy.Mode = ContactRoutePolicy.parseMode(prefs.getString("global", null))
        ?: ContactRoutePolicy.defaultMode
    fun setGlobal(mode: ContactRoutePolicy.Mode) { prefs.edit().putString("global", mode.name).apply();AutomaticForwardBridge.clear();SimFallbackBridge.clear() }
    fun suggestFallback(): Boolean = prefs.getBoolean("suggest_technical_fallback", true)
    fun setSuggestFallback(enabled: Boolean) { prefs.edit().putBoolean("suggest_technical_fallback", enabled).apply();AutomaticForwardBridge.clear();SimFallbackBridge.clear() }
    fun suggestReverseFallback():Boolean=prefs.getBoolean("suggest_reverse_fallback",false)
    fun setSuggestReverseFallback(enabled:Boolean){prefs.edit().putBoolean("suggest_reverse_fallback",enabled).apply();if(!enabled)SimFallbackBridge.clear()}
    fun forwardReasons()=com.dpsmpx.dpcall.archive.FallbackReasons(suggestFallback(),
        prefs.getBoolean("fallback_peer_busy",false),prefs.getBoolean("fallback_peer_rejected",false))
    fun reverseReasons()=com.dpsmpx.dpcall.archive.FallbackReasons(suggestReverseFallback(),
        prefs.getBoolean("fallback_sim_busy",false),false)
    fun autoForward():Boolean=prefs.getBoolean("auto_forward_technical",false)
    fun setAutoForward(enabled:Boolean){prefs.edit().putBoolean("auto_forward_technical",enabled).apply();AutomaticForwardBridge.clear()}
    fun autoReverse():Boolean=prefs.getBoolean("auto_reverse_technical",false)
    fun setAutoReverse(enabled:Boolean){prefs.edit().putBoolean("auto_reverse_technical",enabled).apply();SimFallbackBridge.clear()}
    fun setPeerBusy(enabled:Boolean){prefs.edit().putBoolean("fallback_peer_busy",enabled).apply()}
    fun setPeerRejected(enabled:Boolean){prefs.edit().putBoolean("fallback_peer_rejected",enabled).apply()}
    fun setSimBusy(enabled:Boolean){prefs.edit().putBoolean("fallback_sim_busy",enabled).apply();SimFallbackBridge.clear()}
    private fun key(identity: PhonePeerLink): String {
        require(identity.valid())
        return "peer_${identity.code}_${identity.createdAt}"
    }
    fun overrideFor(identity: PhonePeerLink): ContactRoutePolicy.Mode? =
        if (!identity.valid()) null else ContactRoutePolicy.parseMode(prefs.getString(key(identity), null))
    fun effective(identity: PhonePeerLink): ContactRoutePolicy.Mode = overrideFor(identity) ?: global()
    fun setOverride(identity: PhonePeerLink, mode: ContactRoutePolicy.Mode?) {
        val edit = prefs.edit()
        val k = key(identity)
        if (mode == null) edit.remove(k) else edit.putString(k, mode.name)
        edit.apply()
        AutomaticForwardBridge.clear()
        SimFallbackBridge.clear()
    }
}
