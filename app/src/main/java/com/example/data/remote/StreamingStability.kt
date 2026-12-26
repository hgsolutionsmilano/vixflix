package com.example.data.remote

import android.os.Build
import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.runtime.Immutable
import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.example.BuildConfig
import java.io.FileNotFoundException
import java.io.IOException
import java.net.ConnectException
import java.net.MalformedURLException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import javax.net.ssl.SSLException
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * Policy centralizzata di retry/backoff per la risoluzione VixSrc e il playback HLS.
 * Distingue errori transitori (408/429/5xx, timeout, reset) da errori permanenti
 * o token scaduti (400/401/403/404/410, SSL, parser) per evitare attese inutili e loop.
 */
object StreamingRetryPolicy {
    const val DEFAULT_RESOLVER_MAX_ATTEMPTS = 3
    const val DEFAULT_BASE_DELAY_MS = 400L
    const val DEFAULT_MAX_DELAY_MS = 4_000L
    const val MAX_RETRY_AFTER_MS = 5_000L

    fun isTransientHttpStatus(code: Int): Boolean =
        code == 408 || code == 429 || code in 500..599

    fun isExpiredStreamHttpStatus(code: Int): Boolean =
        code == 403 || code == 410

    fun isPermanentHttpStatus(code: Int): Boolean =
        code in 400..499 && code != 408 && code != 429

    fun isRetryableIoException(io: IOException): Boolean {
        return when (io) {
            is SSLException,
            is FileNotFoundException,
            is MalformedURLException -> false
            is UnknownHostException -> false
            is SocketTimeoutException,
            is ConnectException -> true
            else -> true
        }
    }

    /**
     * Calcola un ritardo progressivo (backoff esponenziale) con jitter opzionale e cap massimo.
     * Rispetta eventuali header `Retry-After` numerici in secondi, limitati a [MAX_RETRY_AFTER_MS].
     */
    fun computeRetryDelayMs(
        attempt: Int,
        retryAfterHeader: String? = null,
        baseDelayMs: Long = DEFAULT_BASE_DELAY_MS,
        maxDelayMs: Long = DEFAULT_MAX_DELAY_MS,
        jitterFraction: Double = 0.0
    ): Long {
        val retryAfterSeconds = retryAfterHeader?.trim()?.toLongOrNull()
        if (retryAfterSeconds != null && retryAfterSeconds > 0L) {
            return (retryAfterSeconds * 1_000L).coerceAtMost(MAX_RETRY_AFTER_MS)
        }
        val exponent = (attempt - 1).coerceAtLeast(0).toDouble()
        val rawDelay = baseDelayMs.toDouble() * 2.2.pow(exponent)
        val clampedJitter = jitterFraction.coerceIn(-0.25, 0.25)
        val jittered = rawDelay * (1.0 + clampedJitter)
        return jittered.roundToLong().coerceIn(baseDelayMs, maxDelayMs)
    }
}

/**
 * Policy ExoPlayer per flussi HLS che fallisce rapidamente su HTTP 400/401/403/404/410
 * e errori di parsing/SSL (consentendo il rinnovo immediato del link scaduto),
 * applicando retry progressivo controllato su errori HTTP transitori e drop temporanei di rete.
 */
@OptIn(UnstableApi::class)
class VixHlsLoadErrorHandlingPolicy(
    private val manifestMaxRetries: Int = 3,
    private val segmentMaxRetries: Int = 4,
    private val baseDelayMs: Long = 500L,
    private val maxDelayMs: Long = 4_000L
) : DefaultLoadErrorHandlingPolicy() {

    override fun getMinimumLoadableRetryCount(dataType: Int): Int {
        return when (dataType) {
            C.DATA_TYPE_MANIFEST -> manifestMaxRetries
            C.DATA_TYPE_MEDIA, C.DATA_TYPE_MEDIA_INITIALIZATION -> segmentMaxRetries
            else -> min(manifestMaxRetries, 3)
        }
    }

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val ex = loadErrorInfo.exception
        if (ex is ParserException || ex is FileNotFoundException || ex is SSLException) {
            return C.TIME_UNSET
        }
        val httpCode = findHttpStatusCode(ex)
        if (httpCode != null) {
            if (!StreamingRetryPolicy.isTransientHttpStatus(httpCode)) {
                return C.TIME_UNSET
            }
            val retryAfter = findRetryAfterHeader(ex)
            return StreamingRetryPolicy.computeRetryDelayMs(
                attempt = loadErrorInfo.errorCount,
                retryAfterHeader = retryAfter,
                baseDelayMs = baseDelayMs,
                maxDelayMs = maxDelayMs
            )
        }
        if (ex is UnknownHostException) {
            return if (loadErrorInfo.errorCount <= 1) baseDelayMs else C.TIME_UNSET
        }
        if (!StreamingRetryPolicy.isRetryableIoException(ex)) {
            return C.TIME_UNSET
        }
        return StreamingRetryPolicy.computeRetryDelayMs(
            attempt = loadErrorInfo.errorCount,
            baseDelayMs = baseDelayMs,
            maxDelayMs = maxDelayMs
        )
    }

    private fun findHttpStatusCode(throwable: Throwable?): Int? {
        var current = throwable
        var depth = 0
        while (current != null && depth < 6) {
            if (current is HttpDataSource.InvalidResponseCodeException) {
                return current.responseCode
            }
            current = current.cause
            depth++
        }
        return null
    }

    private fun findRetryAfterHeader(throwable: Throwable?): String? {
        var current = throwable
        var depth = 0
        while (current != null && depth < 6) {
            if (current is HttpDataSource.InvalidResponseCodeException) {
                val values = current.headerFields["Retry-After"]
                    ?: current.headerFields["retry-after"]
                return values?.firstOrNull()
            }
            current = current.cause
            depth++
        }
        return null
    }
}

/**
 * Classificazione strutturata di un errore di riproduzione per decidere il recupero automatico.
 */
@Immutable
data class StreamingErrorClassification(
    val category: String,
    val httpStatusCode: Int? = null,
    val isExpiredOrAuth: Boolean = false,
    val isTransientNetwork: Boolean = false,
    val isOfflineOrUnreachable: Boolean = false,
    val isPermanent: Boolean = false
)

/**
 * Azione controllata di recupero determinata da [StreamingRecoveryController].
 */
sealed interface StreamingRecoveryAction {
    data object RenewStream : StreamingRecoveryAction
    data class RetryPlayback(val delayMs: Long, val attempt: Int) : StreamingRecoveryAction
    data object AwaitNetwork : StreamingRecoveryAction
    data object ShowError : StreamingRecoveryAction
}

fun classifyPlaybackError(error: Throwable?): StreamingErrorClassification {
    if (error == null) {
        return StreamingErrorClassification(category = "UNKNOWN", isPermanent = true)
    }
    var httpCode: Int? = null
    var hasTimeout = false
    var hasUnknownHost = false
    var hasConnectError = false
    var hasHttpIo = false
    var hasParserError = false
    var hasSslError = false

    var current: Throwable? = error
    var depth = 0
    while (current != null && depth < 8) {
        when (current) {
            is HttpDataSource.InvalidResponseCodeException -> {
                if (httpCode == null) httpCode = current.responseCode
            }
            is SocketTimeoutException -> hasTimeout = true
            is UnknownHostException -> hasUnknownHost = true
            is ConnectException -> hasConnectError = true
            is SSLException -> hasSslError = true
            is HttpDataSource.HttpDataSourceException -> hasHttpIo = true
            is ParserException -> hasParserError = true
        }
        current = current.cause
        depth++
    }

    if (httpCode != null) {
        return when {
            StreamingRetryPolicy.isExpiredStreamHttpStatus(httpCode) ->
                StreamingErrorClassification(
                    category = "HTTP_$httpCode",
                    httpStatusCode = httpCode,
                    isExpiredOrAuth = true
                )
            StreamingRetryPolicy.isTransientHttpStatus(httpCode) ->
                StreamingErrorClassification(
                    category = "HTTP_$httpCode",
                    httpStatusCode = httpCode,
                    isTransientNetwork = true
                )
            else ->
                StreamingErrorClassification(
                    category = "HTTP_$httpCode",
                    httpStatusCode = httpCode,
                    isPermanent = true
                )
        }
    }

    if (hasSslError) {
        return StreamingErrorClassification(category = "SSL_ERROR", isPermanent = true)
    }
    if (hasParserError) {
        return StreamingErrorClassification(category = "MANIFEST_PARSE_ERROR", isPermanent = true)
    }
    if (hasUnknownHost) {
        return StreamingErrorClassification(
            category = "DNS_UNREACHABLE",
            isTransientNetwork = true,
            isOfflineOrUnreachable = true
        )
    }
    if (hasTimeout) {
        return StreamingErrorClassification(
            category = "NETWORK_TIMEOUT",
            isTransientNetwork = true
        )
    }
    if (hasConnectError || hasHttpIo) {
        return StreamingErrorClassification(
            category = "NETWORK_IO_ERROR",
            isTransientNetwork = true,
            isOfflineOrUnreachable = hasConnectError
        )
    }

    if (error is PlaybackException) {
        val codeName = error.errorCodeName
        val isCodecOrFormat = error.errorCode in 3000..4999
        return StreamingErrorClassification(
            category = codeName,
            isPermanent = isCodecOrFormat,
            isTransientNetwork = error.errorCode in 2000..2002
        )
    }

    return StreamingErrorClassification(category = error.javaClass.simpleName, isPermanent = true)
}

/**
 * Macchina a stati leggera e priva di loop infiniti che regola i tentativi automatici
 * di recupero video (rinnovo URL scaduto, retry rete transitorio, ripresa al ritorno di rete).
 */
class StreamingRecoveryController(
    private val maxUrlRenewals: Int = 1,
    private val maxTransientRetries: Int = 2,
    private val baseRetryDelayMs: Long = 1_200L
) {
    var urlRenewalsUsed: Int = 0
        private set
    var transientRetriesUsed: Int = 0
        private set
    var awaitingNetworkRecovery: Boolean = false
        private set
    var networkRecoveriesUsed: Int = 0
        private set

    fun decide(
        error: Throwable?,
        fromCache: Boolean,
        canRenewUrl: Boolean,
        isNetworkConnected: Boolean
    ): StreamingRecoveryAction {
        val classification = classifyPlaybackError(error)

        if (classification.isPermanent && !fromCache) {
            awaitingNetworkRecovery = false
            return StreamingRecoveryAction.ShowError
        }

        // URL scaduto (403/410) o stream servito da cache: rinnovo singolo immediato
        if ((classification.isExpiredOrAuth || fromCache) &&
            canRenewUrl &&
            urlRenewalsUsed < maxUrlRenewals &&
            isNetworkConnected
        ) {
            urlRenewalsUsed++
            awaitingNetworkRecovery = false
            return StreamingRecoveryAction.RenewStream
        }

        // Assenza rete: non consumare retry inutili finché non ritorna la connettività
        if ((!isNetworkConnected || classification.isOfflineOrUnreachable) &&
            !classification.isPermanent
        ) {
            if (!isNetworkConnected && networkRecoveriesUsed < 1) {
                awaitingNetworkRecovery = true
                return StreamingRecoveryAction.AwaitNetwork
            }
            if (classification.isTransientNetwork && transientRetriesUsed < maxTransientRetries) {
                transientRetriesUsed++
                awaitingNetworkRecovery = true
                val delayMs = StreamingRetryPolicy.computeRetryDelayMs(
                    attempt = transientRetriesUsed,
                    baseDelayMs = baseRetryDelayMs,
                    maxDelayMs = 3_500L
                )
                return StreamingRecoveryAction.RetryPlayback(delayMs = delayMs, attempt = transientRetriesUsed)
            }
            awaitingNetworkRecovery = true
            return StreamingRecoveryAction.ShowError
        }

        // Errore di rete transitorio con connettività presente: retry controllato con backoff
        if (classification.isTransientNetwork && transientRetriesUsed < maxTransientRetries) {
            transientRetriesUsed++
            awaitingNetworkRecovery = false
            val delayMs = StreamingRetryPolicy.computeRetryDelayMs(
                attempt = transientRetriesUsed,
                baseDelayMs = baseRetryDelayMs,
                maxDelayMs = 3_500L
            )
            return StreamingRecoveryAction.RetryPlayback(delayMs = delayMs, attempt = transientRetriesUsed)
        }

        awaitingNetworkRecovery = false
        return StreamingRecoveryAction.ShowError
    }

    /**
     * Chiamato dal `NetworkCallback` quando la rete torna disponibile.
     * Restituisce true una sola volta se era in attesa di ripristino connettività ed è in foreground.
     */
    fun consumeNetworkRecovery(isAppInBackground: Boolean): Boolean {
        if (!awaitingNetworkRecovery || isAppInBackground || networkRecoveriesUsed >= 1) {
            return false
        }
        awaitingNetworkRecovery = false
        networkRecoveriesUsed++
        return true
    }

    /**
     * Azzera i contatori di errore transitorio solo quando lo stream ha effettivamente ripreso
     * la riproduzione stabile (`STATE_READY` con successo).
     */
    fun onPlaybackRecovered() {
        transientRetriesUsed = 0
        awaitingNetworkRecovery = false
    }

    fun resetForNewSession() {
        urlRenewalsUsed = 0
        transientRetriesUsed = 0
        awaitingNetworkRecovery = false
        networkRecoveriesUsed = 0
    }
}

/**
 * Snapshot immutabile e sanitizzato della telemetria di una sessione di riproduzione.
 * Non contiene mai token, cookie, credenziali o parametri query sensibili.
 */
@Immutable
data class PlaybackTelemetrySnapshot(
    val sessionId: String,
    val protocol: String,
    val sanitizedUrl: String,
    val appVersion: String,
    val deviceLabel: String,
    val sdkInt: Int,
    val startupTimeMs: Long?,
    val timeToFirstFrameMs: Long?,
    val bufferingCount: Int,
    val totalBufferingDurationMs: Long,
    val maxBufferingDurationMs: Long,
    val retryCount: Int,
    val renewalCount: Int,
    val recoverySuccessCount: Int,
    val lastErrorCategory: String?,
    val lastPlayerStateAtError: String?
)

/**
 * Tracker thread-safe per misurare latenza d'avvio, tempo al primo frame,
 * eventi di rebuffering, errori, tentativi di retry ed esito dei recuperi.
 */
class PlaybackTelemetryTracker(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val appVersion: String = BuildConfig.VERSION_NAME,
    private val deviceLabel: String = "${Build.MANUFACTURER.orEmpty()} ${Build.MODEL.orEmpty()}".trim().ifBlank { "Android" },
    private val sdkInt: Int = Build.VERSION.SDK_INT,
    private val logger: (isError: Boolean, message: String) -> Unit = { isError, msg ->
        runCatching {
            if (isError) Log.w(TAG, msg) else Log.d(TAG, msg)
        }
    }
) {
    companion object {
        private const val TAG = "VixPlaybackTelemetry"
    }

    private val lock = Any()
    private var sessionId: String = ""
    private var protocol: String = "HLS"
    private var sanitizedUrl: String = ""
    private var sessionStartedAtMs: Long = 0L
    private var startupTimeMs: Long? = null
    private var timeToFirstFrameMs: Long? = null
    private var bufferingStartedAtMs: Long? = null
    private var bufferingCount: Int = 0
    private var totalBufferingDurationMs: Long = 0L
    private var maxBufferingDurationMs: Long = 0L
    private var retryCount: Int = 0
    private var renewalCount: Int = 0
    private var recoveryPending: Boolean = false
    private var recoverySuccessCount: Int = 0
    private var lastErrorCategory: String? = null
    private var lastPlayerStateAtError: String? = null

    fun startSession(
        sessionId: String,
        streamUrl: String?,
        protocol: String = "HLS"
    ) {
        synchronized(lock) {
            this.sessionId = sessionId
            this.protocol = protocol.uppercase(Locale.US)
            this.sanitizedUrl = VixSrcDiagnostics.sanitizeUrl(streamUrl.orEmpty())
            this.sessionStartedAtMs = clockMs()
            this.startupTimeMs = null
            this.timeToFirstFrameMs = null
            this.bufferingStartedAtMs = null
            this.bufferingCount = 0
            this.totalBufferingDurationMs = 0L
            this.maxBufferingDurationMs = 0L
            this.retryCount = 0
            this.renewalCount = 0
            this.recoveryPending = false
            this.recoverySuccessCount = 0
            this.lastErrorCategory = null
            this.lastPlayerStateAtError = null
        }
        emit(false, "session_start")
    }

    fun onBufferingStarted() {
        synchronized(lock) {
            if (startupTimeMs == null) return
            if (bufferingStartedAtMs == null) {
                bufferingStartedAtMs = clockMs()
                bufferingCount++
            }
        }
    }

    fun onReady() {
        var shouldLogStartup = false
        var shouldLogRecovery = false
        val now = clockMs()
        synchronized(lock) {
            if (sessionStartedAtMs > 0L && startupTimeMs == null) {
                startupTimeMs = (now - sessionStartedAtMs).coerceAtLeast(0L)
                shouldLogStartup = true
            }
            finishBufferingLocked(now)
            if (recoveryPending) {
                recoveryPending = false
                recoverySuccessCount++
                shouldLogRecovery = true
            }
        }
        if (shouldLogStartup) emit(false, "stream_ready")
        if (shouldLogRecovery) emit(false, "recovery_success")
    }

    fun onFirstFrameRendered() {
        var shouldLog = false
        val now = clockMs()
        synchronized(lock) {
            if (sessionStartedAtMs > 0L && timeToFirstFrameMs == null) {
                timeToFirstFrameMs = (now - sessionStartedAtMs).coerceAtLeast(0L)
                shouldLog = true
            }
        }
        if (shouldLog) emit(false, "first_frame")
    }

    fun onError(
        category: String,
        playerState: Int,
        action: StreamingRecoveryAction
    ) {
        val stateName = when (playerState) {
            Player.STATE_IDLE -> "IDLE"
            Player.STATE_BUFFERING -> "BUFFERING"
            Player.STATE_READY -> "READY"
            Player.STATE_ENDED -> "ENDED"
            else -> "UNKNOWN"
        }
        val now = clockMs()
        synchronized(lock) {
            finishBufferingLocked(now)
            lastErrorCategory = category
            lastPlayerStateAtError = stateName
            when (action) {
                StreamingRecoveryAction.RenewStream -> {
                    renewalCount++
                    recoveryPending = true
                }
                is StreamingRecoveryAction.RetryPlayback -> {
                    retryCount++
                    recoveryPending = true
                }
                StreamingRecoveryAction.AwaitNetwork -> {
                    recoveryPending = true
                }
                StreamingRecoveryAction.ShowError -> {
                    recoveryPending = false
                }
            }
        }
        emit(true, "error_action=${action.javaClass.simpleName}")
    }

    fun onNetworkRecoveryTriggered() {
        synchronized(lock) {
            retryCount++
            recoveryPending = true
        }
        emit(false, "network_recovery_triggered")
    }

    fun onSessionEnded() {
        val now = clockMs()
        synchronized(lock) {
            finishBufferingLocked(now)
        }
        emit(false, "session_summary")
    }

    fun snapshot(): PlaybackTelemetrySnapshot = synchronized(lock) {
        PlaybackTelemetrySnapshot(
            sessionId = sessionId,
            protocol = protocol,
            sanitizedUrl = sanitizedUrl,
            appVersion = appVersion,
            deviceLabel = deviceLabel,
            sdkInt = sdkInt,
            startupTimeMs = startupTimeMs,
            timeToFirstFrameMs = timeToFirstFrameMs,
            bufferingCount = bufferingCount,
            totalBufferingDurationMs = totalBufferingDurationMs,
            maxBufferingDurationMs = maxBufferingDurationMs,
            retryCount = retryCount,
            renewalCount = renewalCount,
            recoverySuccessCount = recoverySuccessCount,
            lastErrorCategory = lastErrorCategory,
            lastPlayerStateAtError = lastPlayerStateAtError
        )
    }

    private fun finishBufferingLocked(nowMs: Long) {
        val started = bufferingStartedAtMs ?: return
        val duration = (nowMs - started).coerceAtLeast(0L)
        totalBufferingDurationMs += duration
        if (duration > maxBufferingDurationMs) {
            maxBufferingDurationMs = duration
        }
        bufferingStartedAtMs = null
    }

    private fun emit(isError: Boolean, event: String) {
        val snap = snapshot()
        val msg = buildString {
            append("[event=").append(event)
            append(" session=").append(snap.sessionId)
            append(" proto=").append(snap.protocol)
            append(" app=").append(snap.appVersion)
            append(" dev=").append(snap.deviceLabel)
            append(" sdk=").append(snap.sdkInt)
            snap.startupTimeMs?.let { append(" startupMs=").append(it) }
            snap.timeToFirstFrameMs?.let { append(" ttffMs=").append(it) }
            append(" rebuffers=").append(snap.bufferingCount)
            append(" rebufferTotalMs=").append(snap.totalBufferingDurationMs)
            append(" rebufferMaxMs=").append(snap.maxBufferingDurationMs)
            append(" retries=").append(snap.retryCount)
            append(" renewals=").append(snap.renewalCount)
            append(" recovered=").append(snap.recoverySuccessCount)
            snap.lastErrorCategory?.let { append(" err=").append(it) }
            snap.lastPlayerStateAtError?.let { append(" state=").append(it) }
            if (snap.sanitizedUrl.isNotBlank()) {
                append(" url=").append(snap.sanitizedUrl)
            }
            append(']')
        }
        logger(isError, msg)
    }
}
