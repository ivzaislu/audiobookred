package com.example.data.diagnostics

import java.net.InetAddress
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.*
import org.junit.After
import org.junit.Before
import org.junit.Test

class DiagnosticsReportSenderTest {
    private lateinit var server: MockWebServer
    private lateinit var client: OkHttpClient

    @Before fun setUp() {
        server = MockWebServer()
        server.start()
        client = OkHttpClient.Builder()
            .connectTimeout(1, TimeUnit.SECONDS)
            .readTimeout(1, TimeUnit.SECONDS)
            .writeTimeout(1, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    @After fun tearDown() {
        server.shutdown()
    }

    private fun url(): String = server.url("/report").toString()

    @Test fun successOn200WithoutRetry() {
        server.enqueue(MockResponse().setResponseCode(200))
        assertEquals(ReportSendOutcome.SENT, DiagnosticsReportSender.execute(client, url(), "{}"))
        assertEquals(1, server.requestCount)
    }

    @Test fun serverErrorIsRetriedOnceThenSucceeds() {
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(MockResponse().setResponseCode(200))
        assertEquals(ReportSendOutcome.SENT, DiagnosticsReportSender.execute(client, url(), "{}"))
        assertEquals(2, server.requestCount)
    }

    @Test fun serverErrorStopsAfterSingleRetry() {
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(MockResponse().setResponseCode(502))
        assertEquals(ReportSendOutcome.ERROR, DiagnosticsReportSender.execute(client, url(), "{}"))
        assertEquals(2, server.requestCount)
    }

    @Test fun clientErrorIsNotRetried() {
        server.enqueue(MockResponse().setResponseCode(429))
        assertEquals(ReportSendOutcome.ERROR, DiagnosticsReportSender.execute(client, url(), "{}"))
        assertEquals(1, server.requestCount)
    }

    @Test fun closedServerReportsNoNetworkAfterRetry() {
        val deadUrl = server.url("/report").toString()
        server.shutdown()
        assertEquals(ReportSendOutcome.NO_NETWORK, DiagnosticsReportSender.execute(client, deadUrl, "{}"))
    }

    @Test fun stalledResponseReportsTimeoutAfterRetry() {
        server.shutdown()
        val stalling = MockWebServer()
        // Literal IPv4 on both bind and connect: the default start()/url() pair
        // resolves "localhost" via DNS, and a dual-stack resolver can hand the
        // server one address family and the client another, turning the expected
        // read timeout into a connect failure (NO_NETWORK) on some runners.
        stalling.start(InetAddress.getByName("127.0.0.1"), 0)
        stalling.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        try {
            assertEquals(
                ReportSendOutcome.TIMEOUT,
                DiagnosticsReportSender.execute(client, "http://127.0.0.1:${stalling.port}/report", "{}"),
            )
            assertEquals(2, stalling.requestCount)
        } finally {
            stalling.shutdown()
        }
    }

    @Test fun payloadIsPostedAsJson() {
        server.enqueue(MockResponse().setResponseCode(200))
        DiagnosticsReportSender.execute(client, url(), """{"report":"x"}""")
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/report", request.path)
        assertEquals("application/json; charset=utf-8", request.getHeader("Content-Type"))
        assertEquals("""{"report":"x"}""", request.body.readUtf8())
    }
}