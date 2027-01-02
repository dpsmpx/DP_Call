// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui.home

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.data.*
import com.dpsmpx.dpcall.ui.components.ActionFlow
import com.dpsmpx.dpcall.ui.components.DpDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val secureBackupDialog = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn)

@Composable
fun BackupSection() {
    val recovery by IdentityRepository.recoveryRequired.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var askExportPassword by remember { mutableStateOf(false) }
    var exportPassword by remember { mutableStateOf<CharArray?>(null) }
    var restoreFile by remember { mutableStateOf<ByteArray?>(null) }
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) { onDispose { exportPassword?.fill(0.toChar()) } }

    val createFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val password = exportPassword
        exportPassword = null
        if (uri == null) {
            password?.fill(0.toChar())
        } else if (password == null) {
            error = R.string.backup_interrupted
        } else {
            working = true
            scope.launch {
                try {
                    BackupManager.export(context, uri, password)
                    Toast.makeText(context, R.string.backup_saved, Toast.LENGTH_LONG).show()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = when (e) {
                        is BackupReadbackException -> R.string.backup_unverified
                        is BackupLimitException -> R.string.backup_limit
                        else -> R.string.backup_save_failed
                    }
                } finally {
                    working = false
                }
            }
        }
    }
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            working = true
            scope.launch {
                try {
                    restoreFile = BackupManager.read(context, uri)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = if (e is BackupFormatException) R.string.backup_not_a_backup else R.string.backup_read_failed
                } finally {
                    working = false
                }
            }
        }
    }

    Text(stringResource(if (recovery) R.string.backup_identity_unavailable else R.string.backup_title),
        style = MaterialTheme.typography.titleSmall)
    Text(stringResource(if (recovery) R.string.backup_recovery_hint else R.string.backup_desc),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error)
    Spacer(Modifier.height(6.dp))
    val enabled = !working && exportPassword == null && restoreFile == null
    ActionFlow {
        FilledTonalButton(enabled = enabled, onClick = {
            error = 0
            if (recovery) {
                working = true
                scope.launch {
                    try {
                        BackupManager.retryUnlock(context)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = when (e) {
                            is BackupCallException -> R.string.backup_busy
                            is BackupRestartException -> R.string.backup_reconnect
                            else -> R.string.backup_unlock_failed
                        }
                    } finally {
                        working = false
                    }
                }
            } else askExportPassword = true
        }) {
            Text(stringResource(if (recovery) R.string.backup_retry else R.string.backup_save))
        }
        TextButton(enabled = enabled, onClick = {
            error = 0
            try {
                openFile.launch(arrayOf("*/*"))
            } catch (_: RuntimeException) {
                error = R.string.backup_read_failed
            }
        }) { Text(stringResource(R.string.backup_restore)) }
    }
    if (working) LinearProgressIndicator(Modifier.fillMaxWidth())

    if (askExportPassword) {
        ExportPasswordDialog(
            onConfirm = { password ->
                askExportPassword = false
                exportPassword = password.toCharArray()
                try {
                    createFile.launch(BackupCodec.FILE_NAME)
                } catch (_: RuntimeException) {
                    exportPassword?.fill(0.toChar())
                    exportPassword = null
                    error = R.string.backup_save_failed
                }
            },
            onDismiss = { askExportPassword = false }
        )
    }
    restoreFile?.let { file -> RestoreDialog(file = file, onDone = { restoreFile = null }) }
}

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, label: String, error: String? = null) {
    OutlinedTextField(
        value = value, onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun ExportPasswordDialog(onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    val tooShort = password.isNotEmpty() && password.length < BackupCodec.MIN_PASSWORD_LENGTH
    val mismatch = repeat.isNotEmpty() && repeat != password
    DpDialog(
        properties = secureBackupDialog,
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.backup_save_title)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.backup_save_text),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                PasswordField(
                    password, { password = it }, stringResource(R.string.password),
                    error = if (tooShort) stringResource(R.string.backup_password_short, BackupCodec.MIN_PASSWORD_LENGTH) else null
                )
                PasswordField(
                    repeat, { repeat = it }, stringResource(R.string.backup_password_repeat),
                    error = if (mismatch) stringResource(R.string.backup_password_mismatch) else null
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(password) },
                enabled = password.length >= BackupCodec.MIN_PASSWORD_LENGTH && repeat == password
            ) { Text(stringResource(R.string.backup_choose_file)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable
internal fun RestoreDialog(file: ByteArray, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var password by remember(file) { mutableStateOf("") }
    var review by remember(file) { mutableStateOf<BackupReview?>(null) }
    var error by remember(file) { mutableIntStateOf(0) }
    var working by remember(file) { mutableStateOf(false) }
    DisposableEffect(file) { onDispose { review?.close() } }

    val preview = review
    if (preview != null) {
        BackupPreviewDialog(preview, working, error, onDone) { replace ->
            if (working) return@BackupPreviewDialog
            working = true
            error = 0
            scope.launch {
                try {
                    BackupManager.restore(context, preview, replace)
                    val message = if (replace) R.string.backup_restored else R.string.backup_contacts_added
                    Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                    onDone()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: BackupRestartException) {
                    Toast.makeText(context, R.string.backup_restart, Toast.LENGTH_LONG).show()
                    onDone()
                } catch (e: Exception) {
                    error = when (e) {
                        is BackupCallException -> R.string.backup_busy
                        is BackupChangedException -> R.string.backup_changed
                        is BackupPartialException -> R.string.backup_partial
                        else -> R.string.backup_restore_failed
                    }
                } finally {
                    working = false
                }
            }
        }
        return
    }

    DpDialog(
        properties = secureBackupDialog,
        onDismissRequest = { if (!working) onDone() },
        title = { Text(stringResource(R.string.backup_restore_title)) },
        text = {
            Text(stringResource(R.string.backup_restore_text))
            Spacer(Modifier.height(12.dp))
            if (working) {
                Text(stringResource(R.string.backup_checking))
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else {
                PasswordField(password, { password = it; error = 0 }, stringResource(R.string.password),
                    if (error != 0) stringResource(error) else null)
            }
        },
        confirmButton = {
            Button(enabled = !working && password.isNotEmpty(), onClick = {
                if (working) return@Button
                working = true
                val chars = password.toCharArray()
                password = ""
                scope.launch {
                    try {
                        review = BackupManager.inspect(context, file, chars)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = when (e) {
                            is BackupPasswordException -> R.string.backup_wrong_password
                            is BackupFormatException -> R.string.backup_not_a_backup
                            is BackupChangedException -> R.string.backup_changed
                            else -> R.string.backup_read_failed
                        }
                    } finally {
                        working = false
                    }
                }
            }) { Text(stringResource(R.string.backup_verify)) }
        },
        dismissButton = { TextButton(onClick = onDone, enabled = !working) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable
internal fun BackupPreviewDialog(
    review: BackupReview,
    working: Boolean,
    error: Int,
    onDismiss: () -> Unit,
    onConfirm: (Boolean) -> Unit
) {
    var replace by remember(review) { mutableStateOf(false) }
    val newCount = review.additions(replace).size
    val enabled = !working && error != R.string.backup_changed && error != R.string.backup_partial
    fun short(code: String) = if (code.length < 13) "—" else code.take(6) + "…" + code.takeLast(6)
    DpDialog(
        properties = secureBackupDialog,
        onDismissRequest = { if (!working) onDismiss() },
        title = { Text(stringResource(R.string.backup_preview)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (review.differs) {
                    Text(stringResource(R.string.backup_current_code, short(review.currentCode)))
                    Text(stringResource(R.string.backup_file_code, short(review.backupCode)))
                } else Text(stringResource(R.string.backup_same_code))
                HorizontalDivider()
                Text(if (newCount > 0) stringResource(R.string.backup_new_count, newCount)
                    else stringResource(R.string.backup_no_changes), style = MaterialTheme.typography.titleSmall)
                if (review.alreadyPresent > 0) {
                    Text(stringResource(R.string.backup_existing_count, review.alreadyPresent))
                    Text(stringResource(R.string.backup_keep), style = MaterialTheme.typography.bodySmall)
                }
                if (review.skipped(replace) > 0) Text(stringResource(R.string.backup_skip_count, review.skipped(replace)))
                if (review.shortenedNames > 0) Text(stringResource(R.string.backup_shortened, review.shortenedNames))
                if (review.canReplace) {
                    Row(Modifier.fillMaxWidth().toggleable(replace, enabled, Role.Checkbox) { replace = it }
                        .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = replace, onCheckedChange = null, enabled = enabled)
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(if (review.differs) R.string.backup_replace_choice else R.string.backup_repair_choice))
                    }
                    if (replace && review.differs) Text(stringResource(R.string.backup_change_warning), color = MaterialTheme.colorScheme.error)
                }
                if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error)
                if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            if (review.canApply(replace)) {
                Button(enabled = enabled, onClick = { onConfirm(replace) }) {
                    Text(stringResource(when {
                        !replace -> R.string.backup_contacts_only
                        review.differs -> R.string.backup_restore_confirm
                        else -> R.string.backup_repair
                    }))
                }
            }
        },
        dismissButton = { TextButton(enabled = !working, onClick = onDismiss) { Text(stringResource(R.string.close)) } }
    )
}
