package com.example.travelcalc.ui

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.example.travelcalc.*
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.delay

@Composable
internal fun SyncButton(sync: SyncManager) {
    var open by rememberSaveable { mutableStateOf(false) }
    var token by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    val connected by sync.connected.collectAsState()
    val status by sync.status.collectAsState()
    val auto by sync.auto.collectAsState()
    val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let {
            token = Pairing.parse(it).orEmpty()
            error = token.isEmpty()
            open = true
        }
    }
    TextButton(onClick = { open = true }) {
        Text(when {
            !connected -> "Синхронизация"
            status.startsWith("Обновлено") || status == "Ручной режим" -> status
            status == "Синхронизация…" -> status
            else -> "Проверить связь"
        }, maxLines = 1)
    }
    if (!open) return
    var show by remember { mutableStateOf(false) }
    var qr by remember { mutableStateOf<Bitmap?>(null) }
    fun close() {
        token = ""
        error = false
        open = false
    }
    LaunchedEffect(show, connected) {
        qr = null
        if (show && connected) {
            qr = runCatching {
                val bits = Pairing.matrix(requireNotNull(sync.tokenForQr()))
                val pixels = IntArray(bits.width * bits.height) {
                    if (bits[it % bits.width, it / bits.width]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
                }
                Bitmap.createBitmap(pixels, bits.width, bits.height, Bitmap.Config.ARGB_8888)
            }.getOrNull()
            if (qr == null) error = true
            delay(60_000)
            show = false
        }
    }
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = ::close,
        title = { Text("Синхронизация") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(DATA_REPO, style = MaterialTheme.typography.titleSmall)
                Text(status)
                if (connected) {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text("Автообновление", Modifier.weight(1f))
                        Switch(auto, sync::toggle)
                    }
                    Button(sync::request) { Text("Синхронизировать сейчас") }
                    Text("QR содержит токен с правом записи. Показывайте его только участникам группы.")
                    OutlinedButton({ show = !show }) { Text(if (show) "Скрыть QR" else "Показать QR на минуту") }
                    qr?.let { Image(it.asImageBitmap(), "QR для подключения", Modifier.fillMaxWidth().aspectRatio(1f)) }
                    TextButton({ show = false; sync.configure(null) }) { Text("Отключить на этом устройстве") }
                } else {
                    Text("Все поездки и архив попадут в общий репозиторий. Участники смогут менять и удалять их. История останется в GitHub.")
                    OutlinedButton({
                        scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                            .setCaptureActivity(SecureScanner::class.java).setBeepEnabled(false)
                            .setPrompt("Наведите камеру на QR TravelCalc"))
                    }) { Text("Сканировать QR") }
                    Text("Или вставьте fine-grained токен GitHub только для этого репозитория с доступом Contents: Read and write.")
                    OutlinedTextField(token, { token = it.trim(); error = false },
                        label = { Text("Токен GitHub") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation())
                    Button({
                        if (Pairing.valid(token)) {
                            sync.configure(token)
                            token = ""
                            error = false
                        } else error = true
                    }, enabled = token.isNotBlank()) { Text("Подключить и объединить") }
                }
                if (error) Text("Проверьте токен или QR TravelCalc", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton(::close) { Text("Закрыть") } },
    )
}
