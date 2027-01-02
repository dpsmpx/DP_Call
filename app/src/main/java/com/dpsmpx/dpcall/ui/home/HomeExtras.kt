package com.dpsmpx.dpcall.ui.home

import com.dpsmpx.dpcall.ui.components.ActionFlow
import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.ui.res.stringResource
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.tor.TorBridges
import androidx.compose.material3.RadioButton
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dpsmpx.dpcall.tor.TorProxy
import androidx.compose.material3.Switch
import android.graphics.Bitmap
import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.call.RelaySignaling
import com.dpsmpx.dpcall.data.AppSettings
import com.dpsmpx.dpcall.data.CallLogEntry
import com.dpsmpx.dpcall.data.CallOutcome
import com.dpsmpx.dpcall.data.TurnConfig
import com.dpsmpx.dpcall.signaling.relay.RelayPool
import com.dpsmpx.dpcall.ui.components.Avatar
import com.dpsmpx.dpcall.ui.components.shareText
import com.dpsmpx.dpcall.update.UpdateChecker
import com.dpsmpx.dpcall.util.CodeValidator
import com.dpsmpx.dpcall.domain.Contact
import com.dpsmpx.dpcall.util.Diagnostics
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ------------------------------------------------------------------ QR-коды

private fun qrBitmap(text: String, size: Int = 720): Bitmap? = try {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 2))
    val pixels = IntArray(size * size) { i ->
        if (matrix.get(i % size, i / size)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
    }
    Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
} catch (e: Exception) {
    null
}

/** QR со своим кодом — чтобы собеседник отсканировал его при встрече. */
@Composable
fun QrDialog(code: String, onScan: () -> Unit, onDismiss: () -> Unit) {
    QrCodeDialog(
        content = code,
        title = stringResource(R.string.your_code),
        hint = stringResource(R.string.qr_hint),
        onDismiss = onDismiss,
        // Встретились лично — обычно сканируют друг друга: второй код под рукой.
        action = {
            Button(onClick = onScan) {
                Icon(Icons.Default.QrCodeScanner, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.scan_their_code))
            }
        }
    )
}

/**
 * Отсканированный или присланный код: знакомому контакту — сразу позвонить, новому коду —
 * позвонить или сохранить. Ничего не происходит без нажатия: код мог прийти из чужого
 * приложения через «Поделиться».
 */
@Composable
fun FoundCodeDialog(
    code: String,
    contact: Contact?,
    own: Boolean,
    onCall: (Contact) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit
) {
    val short = code.take(5) + " … " + code.takeLast(5)
    DpDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when {
                    own -> stringResource(R.string.found_own_title)
                    contact != null -> contact.name
                    else -> stringResource(R.string.found_new_title)
                }
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(short, style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace))
                Text(
                    when {
                        own -> stringResource(R.string.found_own_text)
                        contact != null -> stringResource(R.string.found_known_text)
                        else -> stringResource(R.string.found_new_text)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            if (!own) {
                Button(onClick = { onCall(contact ?: Contact(code = code, name = code.take(5))) }) {
                    Icon(Icons.Default.Call, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.call_action))
                }
            } else {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
            }
        },
        dismissButton = if (own) null else {
            {
                ActionFlow {
                    if (contact == null) TextButton(onClick = onSave) { Text(stringResource(R.string.found_save)) }
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
                }
            }
        }
    )
}

/**
 * Приглашение установить DP Call: QR со ссылкой на скачивание — для того, кто рядом
 * (камера телефона откроет ссылку), и кнопка отправки ссылки — для всех остальных.
 */
@Composable
fun InviteDialog(onShareLink: () -> Unit, onDismiss: () -> Unit) {
    QrCodeDialog(
        content = UpdateChecker.DIRECT_DOWNLOAD,
        title = stringResource(R.string.invite_title),
        hint = stringResource(R.string.invite_qr_hint),
        onDismiss = onDismiss,
        action = {
            Button(onClick = onShareLink) {
                Icon(Icons.Default.Share, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.invite_send_link))
            }
        }
    )
}

@Composable
private fun QrCodeDialog(
    content: String,
    title: String,
    hint: String,
    onDismiss: () -> Unit,
    action: (@Composable () -> Unit)? = null
) {
    val bitmap = remember(content) { qrBitmap(content) }
    DpDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = stringResource(R.string.qr_code),
                        modifier = Modifier
                            .size(260.dp)
                            .background(Color.White, RoundedCornerShape(16.dp))
                            .padding(8.dp)
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    hint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        },
        confirmButton = action ?: { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
        dismissButton = if (action != null) {
            { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } }
        } else {
            null
        }
    )
}

/** Возвращает функцию запуска сканера; [onCode] получает распознанный код собеседника. */
@Composable
fun rememberQrScanner(onCode: (String) -> Unit): () -> Unit {
    val prompt = stringResource(R.string.qr_scan_prompt)
    val launcher = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let(onCode)
    }
    return {
        launcher.launch(
            ScanOptions()
                .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                .setPrompt(prompt)
                .setBeepEnabled(false)
                .setOrientationLocked(true)
        )
    }
}

