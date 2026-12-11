// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.call

import com.dpsmpx.dpcall.R

internal fun LocalRecordingPhase.label():Int?=when(this){
    LocalRecordingPhase.IDLE->null
    LocalRecordingPhase.WAITING->R.string.recording_local_waiting
    LocalRecordingPhase.AUTH_REQUIRED->R.string.recording_local_auth
    LocalRecordingPhase.PREPARING->R.string.recording_local_preparing
    LocalRecordingPhase.ACTIVE->R.string.recording_local_active
    LocalRecordingPhase.STOPPING->R.string.recording_local_stopping
    LocalRecordingPhase.SAVED->R.string.recording_local_saved
    LocalRecordingPhase.PARTIAL->R.string.recording_local_partial
    LocalRecordingPhase.FAILED->R.string.recording_local_failed
    LocalRecordingPhase.CANCELLED->R.string.recording_local_cancelled
}
