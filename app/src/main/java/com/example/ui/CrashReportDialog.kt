package com.example.ui

import android.widget.Toast
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.example.BuildConfig
import com.example.data.diagnostics.AppDiagnostics
import com.example.data.diagnostics.ReportSendOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Human-readable status of the last report send, shared by the prompt and the settings row. */
internal fun reportSendOutcomeMessage(outcome: ReportSendOutcome): String = when (outcome) {
    ReportSendOutcome.SENT -> "Отчёт отправлен"
    ReportSendOutcome.NOT_CONFIGURED -> "Сервис отправки отчётов не настроен"
    ReportSendOutcome.NO_NETWORK -> "Не удалось отправить: нет сети"
    ReportSendOutcome.TIMEOUT -> "Не удалось отправить: истекло время ожидания"
    ReportSendOutcome.ERROR -> "Не удалось отправить отчёт"
}

internal fun relayConfigured(): Boolean = BuildConfig.DIAGNOSTICS_RELAY_URL.isNotBlank()

/**
 * One-time explicit consent for sending a crash report. Shown on the next
 * launch when the previous run crashed; any decision consumes the marker so
 * the dialog never repeats for the same crash.
 */
@Composable
internal fun CrashReportPrompt() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        pending = withContext(Dispatchers.IO) {
            runCatching {
                if (!relayConfigured()) {
                    // No relay configured: nothing can be sent, so silently drop
                    // the prompt. The crash text stays locally shareable.
                    AppDiagnostics.resolveCrashPrompt(send = false)
                    false
                } else {
                    AppDiagnostics.pendingCrashPrompt()
                }
            }.getOrDefault(false)
        }
    }
    if (!pending) return

    AlertDialog(
        onDismissRequest = {
            if (!sending) scope.launch { AppDiagnostics.resolveCrashPrompt(send = false); pending = false }
        },
        title = { Text("Отправить отчёт о сбое?") },
        text = {
            Text(
                "Недавно приложение аварийно завершилось. Отчёт содержит только " +
                    "технические данные: класс ошибки и стек вызовов без аргументов, " +
                    "версию сборки и время. URLs, названия книг и содержимое ответов " +
                    "в отчёт не попадают. Отчёт отправляется только по этому нажатию.",
            )
        },
        confirmButton = {
            TextButton(enabled = !sending && relayConfigured(), onClick = {
                sending = true
                scope.launch {
                    val outcome = runCatching { AppDiagnostics.resolveCrashPrompt(send = true) }
                        .getOrNull()
                    sending = false
                    pending = false
                    Toast.makeText(
                        context,
                        outcome?.let(::reportSendOutcomeMessage)
                            ?: "Не удалось отправить отчёт",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }) { Text(if (sending) "Отправка…" else "Отправить") }
        },
        dismissButton = {
            TextButton(enabled = !sending, onClick = {
                scope.launch {
                    runCatching { AppDiagnostics.resolveCrashPrompt(send = false) }
                    pending = false
                }
            }) { Text("Не отправлять") }
        },
    )
}