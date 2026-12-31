// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import android.content.Context
import android.text.format.Formatter
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** Messages never expose local paths, signed download URLs or server responses. */
internal fun Context.modelError(error: Throwable, fallback: Int): String = when (error) {
    is ModelSpaceException -> getString(R.string.model_space_error,
        Formatter.formatShortFileSize(this, error.required), Formatter.formatShortFileSize(this, error.available))
    is ModelResponseException -> error.status?.let { getString(R.string.model_http_error, it) }
        ?: getString(R.string.model_response_error)
    is ModelIntegrityException -> getString(R.string.model_integrity_error)
    is ExistingModelException -> getString(R.string.model_existing_error)
    is SSLException -> getString(R.string.model_tls_error)
    is SocketException, is UnknownHostException, is SocketTimeoutException, is ModelInterruptedException,
    is java.io.EOFException, is java.net.ProtocolException -> getString(R.string.model_network_error)
    else -> getString(fallback)
}
