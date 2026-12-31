// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.call

import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.*
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.Display
import android.view.KeyEvent
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import androidx.compose.ui.platform.ComposeView
import androidx.core.content.ContextCompat
import androidx.lifecycle.*
import androidx.savedstate.*
import com.dpsmpx.dpcall.ui.call.IncomingPage

internal val internetWindow = IncomingWindow(false, CallNotifications.CHANNEL_INCOMING)

internal fun Context.fullScreenAllowed() = Build.VERSION.SDK_INT < 34 ||
    runCatching { getSystemService(NotificationManager::class.java).canUseFullScreenIntent() }.getOrDefault(false)

internal fun Context.highPriorityCalls(channel: String) = runCatching {
    val manager = getSystemService(NotificationManager::class.java)
    manager.areNotificationsEnabled() &&
        (manager.getNotificationChannel(channel)?.importance ?: 0) >= NotificationManager.IMPORTANCE_HIGH
}.getOrDefault(false)

private fun Context.unlocked() =
    getSystemService(PowerManager::class.java)?.isInteractive == true &&
        getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == false

/** Main thread only. Android normally shows a heads-up notification while unlocked.
 * The optional window supplements it once per ring. Keyguard is always handled by Android. */
internal class IncomingWindow(private val sim: Boolean, private val channel: String) {
    private var seen: Any? = null
    private var close: (() -> Unit)? = null
    private var resumed = false

    fun foreground(visible: Boolean) {
        resumed = visible
        if (visible) close?.invoke()
    }

    fun reset() {
        close?.invoke()
        seen = null
    }

    fun show(context: Context, key: Any, name: String?, number: String? = null, waiting: Boolean = false,
             current: () -> Boolean, answer: () -> Unit, decline: () -> Unit,
             systemDialer: (() -> Unit)? = null) {
        if (seen == key) return
        reset()
        seen = key
        if (resumed) return
        try {
            if (!context.unlocked() || !context.highPriorityCalls(channel) || !context.fullScreenAllowed() ||
                context.getSystemService(NotificationManager::class.java).currentInterruptionFilter !=
                    NotificationManager.INTERRUPTION_FILTER_ALL || !current()) return
            if (!Settings.canDrawOverlays(context)) {
                // A bound system InCallService may bring its own call screen forward.
                systemDialer?.invoke()
                return
            }
            val host = if (Build.VERSION.SDK_INT >= 30) {
                val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
                context.createDisplayContext(display).createWindowContext(LayoutParams.TYPE_APPLICATION_OVERLAY, null)
            } else context
            val manager = host.getSystemService(WindowManager::class.java)
            val owners = Owners()
            val view = ComposeView(host)
            val off = object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    if (seen == key) close?.invoke()
                }
            }
            close = {
                close = null
                runCatching { context.unregisterReceiver(off) }
                runCatching { manager.removeViewImmediate(view) }
                view.disposeComposition()
                owners.lifecycle.currentState = Lifecycle.State.DESTROYED
            }
            fun act(action: () -> Unit) {
                if (seen != key || close == null) return
                // Launch the call activity from the visible user gesture. An action can
                // synchronously end this ring or replace it with a different call.
                try {
                    if (context.unlocked() && current()) action()
                } finally {
                    if (seen == key) close?.invoke()
                }
            }
            ContextCompat.registerReceiver(context, off, IntentFilter(Intent.ACTION_SCREEN_OFF),
                ContextCompat.RECEIVER_NOT_EXPORTED)
            view.setViewTreeLifecycleOwner(owners)
            view.setViewTreeSavedStateRegistryOwner(owners)
            view.setOnKeyListener { _, code, event ->
                if (code != KeyEvent.KEYCODE_BACK) false else {
                    if (event.action == KeyEvent.ACTION_UP) close?.invoke()
                    true
                }
            }
            view.setContent {
                IncomingPage(name, number, sim, minimize = { close?.invoke() },
                    answer = { act(answer) }, reject = { act(decline) }, waiting = waiting)
            }
            manager.addView(view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT,
                LayoutParams.TYPE_APPLICATION_OVERLAY, LayoutParams.FLAG_SECURE or LayoutParams.FLAG_KEEP_SCREEN_ON,
                PixelFormat.OPAQUE))
        } catch (_: RuntimeException) {
            // Access may be revoked between checking and attaching. Keep CallStyle available.
            close?.invoke()
        }
    }

    private class Owners : LifecycleOwner, SavedStateRegistryOwner {
        override val lifecycle = LifecycleRegistry(this)
        private val controller = SavedStateRegistryController.create(this)
        override val savedStateRegistry get() = controller.savedStateRegistry
        init {
            controller.performRestore(null)
            lifecycle.currentState = Lifecycle.State.RESUMED
        }
    }
}
