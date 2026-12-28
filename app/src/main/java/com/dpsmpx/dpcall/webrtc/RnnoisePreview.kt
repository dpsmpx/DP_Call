// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.webrtc

import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job

/** A separate action, never a saved call profile. Only verified bytes reach JNI. */
internal class RnnoisePreview(private val job: Job) {
    private fun cancelled() = !job.isActive
    private external fun processChecked(weights: ByteArray, samples: ShortArray): Boolean

    companion object {
        val supported by lazy {
            try {
                System.loadLibrary("dpcall_rnnoise")
                true
            } catch (_: UnsatisfiedLinkError) {
                false
            }
        }

        suspend fun apply(model: RnnoiseWeights, samples: ShortArray) {
            require(samples.size == PREVIEW_SAMPLES)
            val job = currentCoroutineContext().job
            job.ensureActive()
            val verified = model.verified()
            job.ensureActive()
            val done = RnnoisePreview(job).processChecked(verified, samples)
            job.ensureActive()
            check(done)
        }
    }
}
