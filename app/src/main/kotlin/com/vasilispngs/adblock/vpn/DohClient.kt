package com.vasilispngs.adblock.vpn

import android.net.http.HttpEngine
import android.net.http.HttpException
import android.net.http.UrlRequest
import android.net.http.UrlResponseInfo
import com.vasilispngs.adblock.data.ErrorCode
import com.vasilispngs.adblock.data.errorCode
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

private const val DNS_MESSAGE = "application/dns-message"
private const val HTTP_OK = 200
private const val READ_SIZE = 4096
private const val QR = 0x80
private const val REQUEST_TIMEOUT_MILLIS = 10_000L
private const val MAX_IN_FLIGHT = 64
private const val ERROR_TIMED_OUT = "ERROR_TIMED_OUT"
private const val ERROR_OVERLOADED = "ERROR_OVERLOADED"

sealed interface DohResult {
    class Answer(val message: ByteArray) : DohResult
    data class Rejected(val status: Int) : DohResult
    data object Failed : DohResult
    data class Unreachable(val code: ErrorCode) : DohResult
}

internal fun DohResult.errorCode(): ErrorCode? = when (this) {
    is DohResult.Answer -> null
    is DohResult.Rejected -> ErrorCode.Http(status)
    DohResult.Failed -> ErrorCode.Http(HTTP_OK)
    is DohResult.Unreachable -> code
}

internal fun dnsAnswer(query: ByteArray, response: ByteArray): DohResult =
    if (response.size >= 12 && response[0] == query[0] && response[1] == query[1] && response[2].toInt() and QR != 0) {
        DohResult.Answer(response)
    } else {
        DohResult.Failed
    }

class DohClient(
    private val engine: HttpEngine,
    private val timeoutMillis: Long = REQUEST_TIMEOUT_MILLIS,
    private val maxInFlight: Int = MAX_IN_FLIGHT
) {
    private val executor = Executors.newSingleThreadScheduledExecutor()
    private val active = Collections.newSetFromMap(ConcurrentHashMap<ActiveRequest, Boolean>())
    private val inFlight = AtomicInteger(0)

    fun resolve(url: String, query: ByteArray, onResult: (DohResult) -> Unit) {
        if (inFlight.incrementAndGet() > maxInFlight) {
            inFlight.decrementAndGet()
            onResult(DohResult.Unreachable(ErrorCode.Named(ERROR_OVERLOADED)))
            return
        }
        var tracked: ActiveRequest? = null
        val exchange = Exchange(query, onResult) {
            tracked?.let(active::remove)
            inFlight.decrementAndGet()
        }
        val request = try {
            buildRequest(url, query, exchange)
        } catch (exception: Throwable) {
            inFlight.decrementAndGet()
            throw exception
        }
        val entry = ActiveRequest(request, exchange)
        tracked = entry
        active.add(entry)
        scheduleTimeout(request, exchange)
        request.start()
    }

    suspend fun resolve(url: String, query: ByteArray): DohResult = suspendCancellableCoroutine { continuation ->
        val exchange = Exchange(query, { if (continuation.isActive) continuation.resume(it) }) {}
        val request = buildRequest(url, query, exchange)
        continuation.invokeOnCancellation { exchange.abort(request) }
        scheduleTimeout(request, exchange)
        request.start()
    }

    fun cancelAll() {
        val snapshot = active.toList()
        snapshot.forEach { it.exchange.abort(it.request) }
    }

    private fun buildRequest(url: String, query: ByteArray, exchange: Exchange): UrlRequest =
        engine.newUrlRequestBuilder(dohRequest(url, query), executor, exchange)
            .addHeader("Accept", DNS_MESSAGE)
            .build()

    private fun scheduleTimeout(request: UrlRequest, exchange: Exchange) {
        exchange.timeout = executor.schedule(
            { exchange.expire(request) },
            timeoutMillis,
            TimeUnit.MILLISECONDS
        )
    }

    private class ActiveRequest(val request: UrlRequest, val exchange: Exchange)

    private class Exchange(
        private val query: ByteArray,
        private val onResult: (DohResult) -> Unit,
        private val onRelease: () -> Unit
    ) : UrlRequest.Callback {
        private var first: ByteArray? = null
        private var body: ByteArrayOutputStream? = null
        private val buffer = ByteBuffer.allocateDirect(READ_SIZE)
        private val done = AtomicBoolean()
        private var result: DohResult = DohResult.Failed

        @Volatile
        var timeout: ScheduledFuture<*>? = null

        fun expire(request: UrlRequest) {
            val timedOut = DohResult.Unreachable(ErrorCode.Named(ERROR_TIMED_OUT))
            result = timedOut
            request.cancel()
            finish(timedOut)
        }

        fun abort(request: UrlRequest) {
            timeout?.cancel(false)
            if (done.compareAndSet(false, true)) {
                onRelease()
                request.cancel()
            }
        }

        private fun finish(outcome: DohResult) {
            timeout?.cancel(false)
            if (done.compareAndSet(false, true)) {
                onRelease()
                onResult(outcome)
            }
        }

        override fun onRedirectReceived(request: UrlRequest, info: UrlResponseInfo, newLocationUrl: String) {
            if (dohUrl(newLocationUrl) != null) {
                request.followRedirect()
            } else {
                result = DohResult.Rejected(info.httpStatusCode)
                request.cancel()
            }
        }

        override fun onResponseStarted(request: UrlRequest, info: UrlResponseInfo) {
            if (info.httpStatusCode == HTTP_OK) {
                request.read(buffer)
            } else {
                result = DohResult.Rejected(info.httpStatusCode)
                request.cancel()
            }
        }

        override fun onReadCompleted(request: UrlRequest, info: UrlResponseInfo, byteBuffer: ByteBuffer) {
            byteBuffer.flip()
            val chunk = ByteArray(byteBuffer.remaining()).also(byteBuffer::get)
            byteBuffer.clear()
            val totalSize = when {
                body != null -> {
                    body!!.write(chunk)
                    body!!.size()
                }
                first == null -> {
                    first = chunk
                    chunk.size
                }
                else -> {
                    val out = ByteArrayOutputStream(first!!.size + chunk.size)
                    out.write(first!!)
                    out.write(chunk)
                    first = null
                    body = out
                    out.size()
                }
            }
            if (totalSize > MAX_DNS_MESSAGE) request.cancel() else request.read(byteBuffer)
        }

        override fun onSucceeded(request: UrlRequest, info: UrlResponseInfo) =
            finish(dnsAnswer(query, body?.toByteArray() ?: first ?: ByteArray(0)))

        override fun onFailed(request: UrlRequest, info: UrlResponseInfo?, error: HttpException) =
            finish(DohResult.Unreachable(error.errorCode()))

        override fun onCanceled(request: UrlRequest, info: UrlResponseInfo?) = finish(result)
    }
}
