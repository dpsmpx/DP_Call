// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** Unknown queue is not an empty queue. No exception contents or private paths in UI. */
sealed interface AsrRecoveryState{
    data class Ready(val queue:PendingAsrQueue?,val deferred:Boolean):AsrRecoveryState
    data object Unavailable:AsrRecoveryState
}
