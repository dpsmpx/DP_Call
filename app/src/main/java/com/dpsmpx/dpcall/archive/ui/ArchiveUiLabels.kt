// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.tasks.CallTaskKind

internal fun archiveTaskKindLabel(kind: CallTaskKind): Int = when(kind) {
    CallTaskKind.TASK -> R.string.archive_task_kind_task
    CallTaskKind.PROMISE -> R.string.archive_task_kind_promise
    CallTaskKind.AGREEMENT -> R.string.archive_task_kind_agreement
    CallTaskKind.OPEN_QUESTION -> R.string.archive_task_kind_question
}

internal fun archiveFormatTime(ms: Int): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return "%d:%02d".format(java.util.Locale.ROOT,seconds/60,seconds%60)
}
