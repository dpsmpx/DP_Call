// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.ui.components.ActionFlow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.dpsmpx.dpcall.archive.platform.ArchiveSettings

/** Presentation only; credential and recovery authority remain with the activity. */
@Composable
internal fun ArchiveUnlockPanel(
    backgroundRunning: Boolean, busy: Boolean, timeout: Int,
    passwordMode: Boolean, createPassword: Boolean, canUnlock: Boolean,
    onCancelBackground: () -> Unit, onTimeout: (Int) -> Unit,
    onPassword: (String) -> Unit, onUnlock: () -> Unit
) {
    Text(stringResource(R.string.archive_locked), style = MaterialTheme.typography.titleMedium)
    if(backgroundRunning){
        Text(stringResource(R.string.archive_asr_background_running))
        TextButton(onClick={onCancelBackground()}){Text(stringResource(R.string.archive_cancel_asr))}
    }
    Text(stringResource(R.string.archive_timeout))
    ActionFlow {
        for (choice in ArchiveSettings.OPTIONS) {
            FilterChip(selected = timeout == choice, enabled = !busy,
                onClick = { onTimeout(choice) },
                label = { Text(stringResource(R.string.archive_minutes, choice)) })
        }
    }
    if (passwordMode) {
        var password by remember { mutableStateOf("") }
        var repeated by remember { mutableStateOf("") }
        if (createPassword) Text(stringResource(R.string.archive_password_explain))
        OutlinedTextField(password, { password = it.take(256) }, Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.archive_password)) }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), enabled = !busy)
        if (createPassword) OutlinedTextField(repeated, { repeated = it.take(256) }, Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.archive_password_repeat)) }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), enabled = !busy)
        Button(enabled = !busy && password.length >= 8 && (!createPassword || password == repeated),
            onClick = { val value = password; password = ""; repeated = ""; onPassword(value) }) {
            Text(stringResource(if (createPassword) R.string.archive_create_password else R.string.archive_unlock))
        }
    } else Button(onClick = onUnlock, enabled = canUnlock, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.archive_unlock)) }
}
