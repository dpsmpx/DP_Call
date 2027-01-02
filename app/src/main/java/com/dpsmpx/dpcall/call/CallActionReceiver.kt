// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.call

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.dpsmpx.dpcall.webrtc.CallState
import java.util.UUID

// PendingIntent identity ignores extras. Never update an old call's button to target a new one.
// The counter can repeat after process death. Keep the answer credential out of the URI.
private val processId = UUID.randomUUID()
internal fun notificationCallUri(generation: Int): Uri = Uri.parse("dpcall://call/$processId/$generation")

internal enum class CallNotificationAction(val action: String) {
    DECLINE("com.dpsmpx.dpcall.action.DECLINE"),
    HANG_UP("com.dpsmpx.dpcall.action.HANGUP"),
    MUTE("com.dpsmpx.dpcall.action.MUTE"),
    UNMUTE("com.dpsmpx.dpcall.action.UNMUTE");

    companion object {
        fun resolve(intent: Intent, generation: Int, call: CallUiState): CallNotificationAction? {
            if (intent.data != notificationCallUri(generation)) return null
            val command = entries.firstOrNull { it.action == intent.action } ?: return null
            return command.takeIf {
                when (it) {
                    DECLINE -> call.state == CallState.RINGING
                    HANG_UP -> call.state.isActive && call.state != CallState.RINGING
                    MUTE -> call.state == CallState.CONNECTED && !call.isMuted
                    UNMUTE -> call.state == CallState.CONNECTED && call.isMuted
                }
            }
        }
    }
}

/** Only a live call in this process can consume a button. Repeated mute never unmutes. */
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (CallNotificationAction.resolve(intent, CallManager.generation, CallManager.uiState.value)) {
            CallNotificationAction.DECLINE -> CallManager.declineIncoming()
            CallNotificationAction.HANG_UP -> CallManager.hangup()
            CallNotificationAction.MUTE -> CallManager.setMuted(true)
            CallNotificationAction.UNMUTE -> CallManager.setMuted(false)
            null -> return
        }
    }
}
