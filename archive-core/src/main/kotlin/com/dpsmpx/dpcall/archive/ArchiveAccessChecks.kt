// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.concurrent.CancellationException

/** Preserve authorization-before-cancellation at every existing guarded checkpoint. */
internal fun archiveCancellationCheck(guard:()->Unit,cancelled:()->Boolean,message:String):()->Unit = {
    guard()
    if(cancelled())throw CancellationException(message)
}
