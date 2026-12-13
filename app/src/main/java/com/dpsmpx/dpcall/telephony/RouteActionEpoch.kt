// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.dpsmpx.dpcall.archive.RouteActionEpoch

/** Main-thread epoch, invalidated synchronously on pause and disposal. */
@Composable
internal fun rememberRouteEpoch(lifecycle: Lifecycle): RouteActionEpoch {
    val epoch = remember(lifecycle) { RouteActionEpoch() }
    DisposableEffect(lifecycle,epoch) {
        val observer = LifecycleEventObserver { _, event ->
            if(event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP ||
                event == Lifecycle.Event.ON_DESTROY) epoch.invalidate()
        }
        lifecycle.addObserver(observer)
        onDispose { epoch.invalidate(); lifecycle.removeObserver(observer) }
    }
    return epoch
}
