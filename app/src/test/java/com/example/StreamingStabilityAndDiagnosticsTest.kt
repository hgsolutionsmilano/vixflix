package com.example

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.example.data.local.StreamingBufferPreset
import com.example.data.remote.PlaybackTelemetryTracker
import com.example.data.remote.StreamingRecoveryAction
import com.example.data.remote.StreamingRecoveryController
import com.example.data.remote.StreamingRetryPolicy
import com.example.data.remote.VixHlsLoadErrorHandlingPolicy
import com.example.data.remote.VixSrcOkHttpInterceptor
import com.example.ui.screens.toExoLoadControl
import java.io.FileNotFoundException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VixFlixApplication::class)
class StreamingStabilityAndDiagnosticsTest {

    @Test
    fun retryPolicy_classifiesHttpAndIoErrorsAccurately_andComputesProgressiveBackoff() {
        assertTrue(StreamingRetryPolicy.isTransientHttpStatus(408))
        assertTrue(StreamingRetryPolicy.isTransientHttpStatus(429))
        assertTrue(StreamingRetryPolicy.isTransientHttpStatus(500))
        assertTrue(StreamingRetryPolicy.isTransientHttpStatus(503))
        assertFalse(StreamingRetryPolicy.isTransientHttpStatus(403))
        assertFalse(StreamingRetryPolicy.isTransientHttpStatus(404))
        assertFalse(StreamingRetryPolicy.isTransientHttpStatus(410))

        assertTrue(StreamingRetryPolicy.isExpiredStreamHttpStatus(403))
        assertTrue(StreamingRetryPolicy.isExpiredStreamHttpStatus(410))
        assertFalse(StreamingRetryPolicy.isExpiredStreamHttpStatus(502))

        assertTrue(StreamingRetryPolicy.isPermanentHttpStatus(400))
        assertTrue(StreamingRetryPolicy.isPermanentHttpStatus(401))
        assertTrue(StreamingRetryPolicy.isPermanentHttpStatus(404))
        assertFalse(StreamingRetryPolicy.isPermanentHttpStatus(429))

        assertTrue(StreamingRetryPolicy.isRetryableIoException(SocketTimeoutException("timeout")))
        assertTrue(StreamingRetryPolicy.isRetryableIoException(ConnectException("refused")))
        assertFalse(StreamingRetryPolicy.isRetryableIoException(SSLHandshakeException("cert")))
        assertFalse(StreamingRetryPolicy.isRetryableIoException(FileNotFoundException("missing")))
        assertFalse(StreamingRetryPolicy.isRetryableIoException(UnknownHostException("dns")))

        val d1 = StreamingRetryPolicy.computeRetryDelayMs(attempt = 1, baseDelayMs = 400L, maxDelayMs = 4_000L)
        val d2 = StreamingRetryPolicy.computeRetryDelayMs(attempt = 2, baseDelayMs = 400L, maxDelayMs = 4_000L)
        val d3 = StreamingRetryPolicy.computeRetryDelayMs(attempt = 3, baseDelayMs = 400L, maxDelayMs = 4_000L)
        val d4 = StreamingRetryPolicy.computeRetryDelayMs(attempt = 6, baseDelayMs = 400L, maxDelayMs = 4_000L)
        assertTrue("Backoff must grow progressively: d1=$d1 d2=$d2 d3=$d3", d1 < d2 && d2 < d3)
        assertEquals(4_000L, d4)

        val retryAfterCapped = StreamingRetryPolicy.computeRetryDelayMs(attempt = 1, retryAfterHeader = "30")
        assertEquals(StreamingRetryPolicy.MAX_RETRY_AFTER_MS, retryAfterCapped)
    }

    @OptIn(UnstableApi::class)
    @Test
    fun hlsLoadErrorPolicy_failsFastOnExpiredOrPermanentErrors_andRetriesTransientWithBackoff() {
        val policy = VixHlsLoadErrorHandlingPolicy(
            manifestMaxRetries = 3,
            segmentMaxRetries = 4,
            baseDelayMs = 500L,
            maxDelayMs = 4_000L
        )
        assertEquals(3, policy.getMinimumLoadableRetryCount(C.DATA_TYPE_MANIFEST))
        assertEquals(4, policy.getMinimumLoadableRetryCount(C.DATA_TYPE_MEDIA))

        // Errori permanenti o token scaduti: fail fast per consentire rinnovo immediato URL
        for (code in listOf(400, 401, 403, 404, 410)) {
            val ex = httpStatusException(code)
            val delay = policy.getRetryDelayMsFor(loadErrorInfo(ex, errorCount = 1))
            assertEquals("HTTP $code must not delay-retry inside ExoPlayer", C.TIME_UNSET, delay)
        }
        assertEquals(
            C.TIME_UNSET,
            policy.getRetryDelayMsFor(loadErrorInfo(ParserException.createForMalformedManifest("bad", null), 1))
        )
        assertEquals(
            C.TIME_UNSET,
            policy.getRetryDelayMsFor(loadErrorInfo(SSLHandshakeException("ssl"), 1))
        )

        // Errori transitori: retry progressivo controllato
        val delay503Attempt1 = policy.getRetryDelayMsFor(loadErrorInfo(httpStatusException(503), errorCount = 1))
        val delay503Attempt2 = policy.getRetryDelayMsFor(loadErrorInfo(httpStatusException(503), errorCount = 2))
        assertTrue(delay503Attempt1 in 500L..4_000L)
        assertTrue(delay503Attempt2 > delay503Attempt1)

        val delayTimeout = policy.getRetryDelayMsFor(loadErrorInfo(IOException(SocketTimeoutException("read timeout")), errorCount = 1))
        assertTrue(delayTimeout in 500L..4_000L)

        // Retry-After rispettato (con cap)
        val delay429 = policy.getRetryDelayMsFor(
            loadErrorInfo(httpStatusException(429, mapOf("Retry-After" to listOf("2"))), errorCount = 1)
        )
        assertEquals(2_000L, delay429)
    }

    @Test
    fun recoveryController_renewsOnce_boundsTransientRetries_handlesOffline_andPreventsLoops() {
        val controller = StreamingRecoveryController(
            maxUrlRenewals = 1,
            maxTransientRetries = 2,
            baseRetryDelayMs = 1_000L
        )

        // 1. Token scaduto (HTTP 403): rinnova 1 sola volta, poi mostra errore (niente loop!)
        val error403 = playbackExceptionWithCause(httpStatusException(403))
        assertEquals(
            StreamingRecoveryAction.RenewStream,
            controller.decide(error403, fromCache = false, canRenewUrl = true, isNetworkConnected = true)
        )
        assertEquals(
            StreamingRecoveryAction.ShowError,
            controller.decide(error403, fromCache = false, canRenewUrl = true, isNetworkConnected = true)
        )

        // 2. Errore permanente (404 / SSL / codec): mai retry automatico
        controller.resetForNewSession()
        val error404 = playbackExceptionWithCause(httpStatusException(404))
        assertEquals(
            StreamingRecoveryAction.ShowError,
            controller.decide(error404, fromCache = false, canRenewUrl = true, isNetworkConnected = true)
        )

        // 3. Errori rete transitori: max 2 retry progressivi poi stop
        controller.resetForNewSession()
        val timeoutErr = playbackExceptionWithCause(SocketTimeoutException("slow"))
        val r1 = controller.decide(timeoutErr, fromCache = false, canRenewUrl = true, isNetworkConnected = true)
        val r2 = controller.decide(timeoutErr, fromCache = false, canRenewUrl = true, isNetworkConnected = true)
        val r3 = controller.decide(timeoutErr, fromCache = false, canRenewUrl = true, isNetworkConnected = true)
        assertTrue(r1 is StreamingRecoveryAction.RetryPlayback && r1.attempt == 1)
        assertTrue(r2 is StreamingRecoveryAction.RetryPlayback && r2.attempt == 2 && r2.delayMs > (r1 as StreamingRecoveryAction.RetryPlayback).delayMs)
        assertEquals(StreamingRecoveryAction.ShowError, r3)

        // 4. Offline: attende ritorno rete e riparte UNA sola volta solo in foreground
        controller.resetForNewSession()
        assertEquals(
            StreamingRecoveryAction.AwaitNetwork,
            controller.decide(timeoutErr, fromCache = false, canRenewUrl = true, isNetworkConnected = false)
        )
        assertFalse("Must not trigger network recovery in background", controller.consumeNetworkRecovery(isAppInBackground = true))
        assertTrue("Must trigger network recovery once in foreground", controller.consumeNetworkRecovery(isAppInBackground = false))
        assertFalse("Must not re-trigger consumed network recovery", controller.consumeNetworkRecovery(isAppInBackground = false))
    }

    @Test
    fun telemetryTracker_recordsStartupTtffRebuffersRecovery_andRedactsSensitiveQueryParams() {
        var nowMs = 1_000L
        val logs = mutableListOf<String>()
        val tracker = PlaybackTelemetryTracker(
            clockMs = { nowMs },
            appVersion = "1.0.1",
            deviceLabel = "Amazon AFTMM",
            sdkInt = 28,
            logger = { _, msg -> logs.add(msg) }
        )

        val sensitiveUrl = "https://cdn.vixsrc.to/playlist/123?token=SECRET_TOKEN_XYZ&sig=TOP_SECRET&key=MY_KEY&lang=it"
        tracker.startSession(sessionId = "movie_123_t1", streamUrl = sensitiveUrl, protocol = "HLS")

        nowMs = 1_850L
        tracker.onReady()
        nowMs = 2_120L
        tracker.onFirstFrameRendered()

        // Simula uno stall di rebuffering da 600ms
        nowMs = 5_000L
        tracker.onBufferingStarted()
        nowMs = 5_600L
        tracker.onReady()

        // Simula errore transitorio seguito da recupero riuscito
        nowMs = 9_000L
        tracker.onError("NETWORK_TIMEOUT", Player.STATE_BUFFERING, StreamingRecoveryAction.RetryPlayback(1_200L, 1))
        nowMs = 10_500L
        tracker.onReady()
        tracker.onSessionEnded()

        val snap = tracker.snapshot()
        assertEquals(850L, snap.startupTimeMs)
        assertEquals(1_120L, snap.timeToFirstFrameMs)
        assertEquals(1, snap.bufferingCount)
        assertEquals(600L, snap.totalBufferingDurationMs)
        assertEquals(600L, snap.maxBufferingDurationMs)
        assertEquals(1, snap.retryCount)
        assertEquals(1, snap.recoverySuccessCount)
        assertEquals("NETWORK_TIMEOUT", snap.lastErrorCategory)
        assertEquals("BUFFERING", snap.lastPlayerStateAtError)
        assertTrue(snap.sanitizedUrl.contains("lang=it"))
        assertFalse(snap.sanitizedUrl.contains("SECRET_TOKEN_XYZ"))
        assertFalse(snap.sanitizedUrl.contains("TOP_SECRET"))
        assertFalse(snap.sanitizedUrl.contains("MY_KEY"))
        assertTrue(logs.none { it.contains("SECRET_TOKEN_XYZ") || it.contains("TOP_SECRET") || it.contains("MY_KEY") })
    }

    @Test
    fun okHttpInterceptor_normalizesManifestMimeAndRewritesAesKeyUri_withoutCorruptingNonKeyPlaylists() {
        val interceptor = VixSrcOkHttpInterceptor()

        // 1. Playlist con #EXT-X-KEY relativa: riscrive URI post-redirect
        val keyManifest = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-KEY:METHOD=AES-128,URI="/keys/enc.key"
            #EXTINF:6.0,
            segment1.ts
        """.trimIndent()
        val keyChain = fakeChain(
            url = "https://edge-2.cdn.example/playlist/master.m3u8",
            contentType = "text/plain",
            body = keyManifest
        )
        val keyResponse = interceptor.intercept(keyChain)
        val keyBody = keyResponse.body?.string().orEmpty()
        assertEquals("application/vnd.apple.mpegurl", keyResponse.header("Content-Type"))
        assertTrue(keyBody.contains("""URI="https://edge-2.cdn.example/keys/enc.key""""))

        // 2. Playlist senza #EXT-X-KEY servita come text/plain: normalizza solo Content-Type preservando il body
        val plainManifest = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1200000\n720p.m3u8\n"
        val plainChain = fakeChain(
            url = "https://edge-2.cdn.example/playlist/index.m3u8",
            contentType = "text/plain",
            body = plainManifest
        )
        val plainResponse = interceptor.intercept(plainChain)
        assertEquals("application/vnd.apple.mpegurl", plainResponse.header("Content-Type"))
        assertEquals(plainManifest, plainResponse.body?.string())
    }

    @OptIn(UnstableApi::class)
    @Test
    fun bufferPresets_createLoadControlForStandardAndLowRamDevices() {
        StreamingBufferPreset.entries.forEach { preset ->
            assertNotNull(preset.toExoLoadControl(isLowRamDevice = false))
            assertNotNull(preset.toExoLoadControl(isLowRamDevice = true))
        }
    }

    private fun httpStatusException(
        code: Int,
        headers: Map<String, List<String>> = emptyMap()
    ): HttpDataSource.InvalidResponseCodeException {
        return HttpDataSource.InvalidResponseCodeException(
            code,
            "HTTP $code",
            IOException("HTTP $code"),
            headers,
            DataSpec(Uri.parse("https://cdn.example/playlist/master.m3u8")),
            ByteArray(0)
        )
    }

    private fun playbackExceptionWithCause(cause: Throwable): PlaybackException {
        return PlaybackException(
            "Playback failed",
            cause,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
        )
    }

    @OptIn(UnstableApi::class)
    private fun loadErrorInfo(error: IOException, errorCount: Int): LoadErrorHandlingPolicy.LoadErrorInfo {
        val dataSpec = DataSpec(Uri.parse("https://cdn.example/playlist/seg_1.ts"))
        val loadEvent = LoadEventInfo(1L, dataSpec, 0L)
        val mediaLoad = MediaLoadData(C.DATA_TYPE_MEDIA)
        return LoadErrorHandlingPolicy.LoadErrorInfo(loadEvent, mediaLoad, error, errorCount)
    }

    private fun fakeChain(url: String, contentType: String, body: String): Interceptor.Chain {
        val request = Request.Builder().url(url).build()
        return object : Interceptor.Chain {
            override fun request(): Request = request
            override fun proceed(request: Request): Response {
                return Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", contentType)
                    .body(body.toResponseBody(contentType.toMediaType()))
                    .build()
            }
            override fun connection() = null
            override fun call() = error("unused")
            override fun connectTimeoutMillis() = 5_000
            override fun withConnectTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
            override fun readTimeoutMillis() = 5_000
            override fun withReadTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
            override fun writeTimeoutMillis() = 5_000
            override fun withWriteTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
        }
    }
}
