package com.example.data.diagnostics

import com.example.BuildConfig
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

internal enum class ReportSendOutcome {
    SENT,
    NOT_CONFIGURED,
    NO_NETWORK,
    TIMEOUT,
    ERROR,
}

internal data class ReportSendResult(
    val outcome: ReportSendOutcome,
    val atMs: Long,
)

/**
 * Sends the diagnostics payload to the owner-operated relay over HTTPS.
 *
 * The endpoint comes from BuildConfig (placeholder by default: sending is
 * disabled until the owner configures it). One retry on transport failure or
 * server error; send failures are reported as a status, never thrown as a
 * crash and never retried endlessly.
 */
internal object DiagnosticsReportSender {
    private const val connectTimeoutSeconds = 10L
    private const val requestTimeoutSeconds = 20L
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(connectTimeoutSeconds, TimeUnit.SECONDS)
            .readTimeout(requestTimeoutSeconds, TimeUnit.SECONDS)
            .writeTimeout(requestTimeoutSeconds, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    private val _lastResult = MutableStateFlow<ReportSendResult?>(null)
    val lastResult = _lastResult.asStateFlow()

    /** Blocking send with one retry; safe to call from any thread on IO. */
    fun sendBlocking(payloadJson: String): ReportSendOutcome {
        val url = BuildConfig.DIAGNOSTICS_RELAY_URL
        if (url.isBlank()) return record(ReportSendOutcome.NOT_CONFIGURED)
        return try {
            record(execute(client, url, payloadJson))
        } catch (_: Exception) {
            // A send failure must never escalate into a crash report itself.
            record(ReportSendOutcome.ERROR)
        }
    }

    suspend fun send(payloadJson: String): ReportSendOutcome = withContext(Dispatchers.IO) {
        sendBlocking(payloadJson)
    }

    internal fun execute(client: OkHttpClient, url: String, payloadJson: String): ReportSendOutcome {
        var attempt = 0
        while (true) {
            val request = Request.Builder()
                .url(url)
                .post(payloadJson.toRequestBody(jsonMediaType))
                .build()
            try {
                client.newCall(request).execute().use { response ->
                    val code = response.code
                    if (code in 200..299) return ReportSendOutcome.SENT
                    if (code >= 500 && attempt == 0) {
                        attempt++
                        continue
                    }
                    return ReportSendOutcome.ERROR
                }
            } catch (error: IOException) {
                if (attempt == 0) {
                    attempt++
                    continue
                }
                return classify(error)
            }
        }
    }

    private fun classify(error: IOException): ReportSendOutcome = when (error) {
        is SocketTimeoutException -> ReportSendOutcome.TIMEOUT
        is UnknownHostException, is ConnectException -> ReportSendOutcome.NO_NETWORK
        else -> ReportSendOutcome.ERROR
    }

    private fun record(outcome: ReportSendOutcome): ReportSendOutcome {
        _lastResult.update { ReportSendResult(outcome, System.currentTimeMillis()) }
        return outcome
    }
}