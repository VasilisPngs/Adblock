package com.vasilispngs.adblock.vpn

import android.net.http.HttpEngine
import android.net.http.HttpException
import android.net.http.NetworkException
import android.net.http.UrlRequest
import android.net.http.UrlResponseInfo
import com.vasilispngs.adblock.data.ErrorCode
import com.vasilispngs.adblock.data.errorCode
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

private const val DNS_MESSAGE = "application/dns-message"
private const val HTTP_OK = 200
private const val READ_SIZE = 4096
private const val MAX_POOLED_BUFFERS = 16
private const val QR = 0x80
private const val REQUEST_TIMEOUT_MILLIS = 5_000L
private const val MAX_IN_FLIGHT = 128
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
    private val timeoutMillis: Long = REQUEST_TIMEOUT_MILLIS,
    private val maxInFlight: Int = MAX_IN_FLIGHT,
    private val engine: () -> HttpEngine
) {
    constructor(
        engine: HttpEngine,
        timeoutMillis: Long = REQUEST_TIMEOUT_MILLIS,
        maxInFlight: Int = MAX_IN_FLIGHT
    ) : this(timeoutMillis, maxInFlight, { engine })

    private val executor = Executors.newSingleThreadScheduledExecutor()
    private val active = Collections.newSetFromMap(ConcurrentHashMap<Call, Boolean>())
    private val inFlight = AtomicInteger(0)
    private val bufferPool = ConcurrentLinkedQueue<ByteBuffer>()
    private val pooledBuffers = AtomicInteger(0)

    fun resolve(url: String, query: ByteArray, onResult: (DohResult) -> Unit) {
        if (inFlight.incrementAndGet() > maxInFlight) {
            inFlight.decrementAndGet()
            onResult(DohResult.Unreachable(ErrorCode.Named(ERROR_OVERLOADED)))
            return
        }
        val call = Call(url, query, onResult) { tracked ->
            active.remove(tracked)
            inFlight.decrementAndGet()
        }
        active.add(call)
        call.launch()
    }

    suspend fun resolve(url: String, query: ByteArray): DohResult = suspendCancellableCoroutine { continuation ->
        val call = Call(url, query, { if (continuation.isActive) continuation.resume(it) }) {}
        continuation.invokeOnCancellation { call.abort() }
        call.launch()
    }

    fun cancelAll() {
        val snapshot = active.toList()
        snapshot.forEach(Call::abort)
    }

    private fun buildRequest(requestUrl: String, callback: UrlRequest.Callback): UrlRequest =
        engine().newUrlRequestBuilder(requestUrl, executor, callback)
            .addHeader("Accept", DNS_MESSAGE)
            .setPriority(UrlRequest.REQUEST_PRIORITY_HIGHEST)
            .build()

    private fun acquireBuffer(): ByteBuffer {
        val reused = bufferPool.poll()
        if (reused != null) {
            pooledBuffers.decrementAndGet()
            reused.clear()
            return reused
        }
        return ByteBuffer.allocateDirect(READ_SIZE)
    }

    private fun releaseBuffer(buffer: ByteBuffer) {
        if (pooledBuffers.incrementAndGet() <= MAX_POOLED_BUFFERS) {
            buffer.clear()
            bufferPool.offer(buffer)
        } else {
            pooledBuffers.decrementAndGet()
        }
    }

    private inner class Call(
        url: String,
        private val query: ByteArray,
        private val onResult: (DohResult) -> Unit,
        private val onRelease: (Call) -> Unit
    ) {
        private val wire = zeroId(query)
        private val requestUrl = dohRequest(url, wire)
        private val lock = Any()
        private var currentAttempt: Attempt? = null
        private var currentRequest: UrlRequest? = null
        private var timeout: ScheduledFuture<*>? = null
        private var retried = false
        private var finished = false

        fun start() {
            val attempt = Attempt(this)
            val request = buildRequest(requestUrl, attempt)
            synchronized(lock) {
                if (finished) return
                currentAttempt = attempt
                currentRequest = request
                request.start()
                timeout = executor.schedule({ expire(attempt) }, timeoutMillis, TimeUnit.MILLISECONDS)
            }
        }

        fun launch() {
            try {
                executor.execute {
                    if (synchronized(lock) { finished }) return@execute
                    try {
                        start()
                    } catch (exception: Exception) {
                        if (cancelCall()) onResult(DohResult.Unreachable(exception.errorCode()))
                    }
                }
            } catch (exception: Exception) {
                if (cancelCall()) onResult(DohResult.Unreachable(exception.errorCode()))
            }
        }

        fun abort() {
            val _ = cancelCall()
        }

        private fun cancelCall(): Boolean {
            val toCancel = synchronized(lock) {
                if (finished) return false
                finished = true
                timeout?.cancel(false)
                timeout = null
                currentAttempt = null
                val request = currentRequest
                currentRequest = null
                request
            }
            onRelease(this)
            toCancel?.cancel()
            return true
        }

        fun complete(attempt: Attempt, outcome: DohResult) {
            synchronized(lock) {
                if (finished || currentAttempt !== attempt) return
                finished = true
                timeout?.cancel(false)
                timeout = null
                currentAttempt = null
                currentRequest = null
            }
            onRelease(this)
            onResult(outcome)
        }

        fun fail(attempt: Attempt, error: HttpException) {
            val retry = synchronized(lock) {
                if (finished || currentAttempt !== attempt) return
                if (!retried && error is NetworkException && error.isImmediatelyRetryable) {
                    retried = true
                    timeout?.cancel(false)
                    timeout = null
                    currentAttempt = null
                    currentRequest = null
                    true
                } else {
                    finished = true
                    timeout?.cancel(false)
                    timeout = null
                    currentAttempt = null
                    currentRequest = null
                    false
                }
            }
            if (retry) {
                try {
                    start()
                } catch (throwable: Throwable) {
                    synchronized(lock) {
                        if (finished) return
                        finished = true
                        currentAttempt = null
                        currentRequest = null
                    }
                    onRelease(this)
                    onResult(DohResult.Unreachable(throwable.errorCode()))
                }
            } else {
                onRelease(this)
                onResult(DohResult.Unreachable(error.errorCode()))
            }
        }

        fun answer(raw: ByteArray): DohResult {
            val outcome = dnsAnswer(wire, raw)
            if (outcome is DohResult.Answer && query.size >= 2) {
                outcome.message[0] = query[0]
                outcome.message[1] = query[1]
            }
            return outcome
        }

        private fun expire(attempt: Attempt) {
            val toCancel = synchronized(lock) {
                if (finished || currentAttempt !== attempt) return
                finished = true
                timeout = null
                currentAttempt = null
                val request = currentRequest
                currentRequest = null
                request
            }
            onRelease(this)
            toCancel?.cancel()
            onResult(DohResult.Unreachable(ErrorCode.Named(ERROR_TIMED_OUT)))
        }
    }

    private inner class Attempt(private val call: Call) : UrlRequest.Callback {
        private var first: ByteArray? = null
        private var body: ByteArrayOutputStream? = null
        private var buffer: ByteBuffer? = null
        private var cancelResult: DohResult = DohResult.Failed

        private fun recycleBuffer() {
            buffer?.let {
                buffer = null
                releaseBuffer(it)
            }
        }

        override fun onRedirectReceived(request: UrlRequest, info: UrlResponseInfo, newLocationUrl: String) {
            if (dohUrl(newLocationUrl) != null) {
                request.followRedirect()
            } else {
                cancelResult = DohResult.Rejected(info.httpStatusCode)
                request.cancel()
            }
        }

        override fun onResponseStarted(request: UrlRequest, info: UrlResponseInfo) {
            if (info.httpStatusCode == HTTP_OK) {
                val readBuffer = acquireBuffer()
                buffer = readBuffer
                request.read(readBuffer)
            } else {
                cancelResult = DohResult.Rejected(info.httpStatusCode)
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

        override fun onSucceeded(request: UrlRequest, info: UrlResponseInfo) {
            recycleBuffer()
            call.complete(this, call.answer(body?.toByteArray() ?: first ?: ByteArray(0)))
        }

        override fun onFailed(request: UrlRequest, info: UrlResponseInfo?, error: HttpException) {
            recycleBuffer()
            call.fail(this, error)
        }

        override fun onCanceled(request: UrlRequest, info: UrlResponseInfo?) {
            recycleBuffer()
            call.complete(this, cancelResult)
        }
    }
}

private fun zeroId(query: ByteArray): ByteArray =
    if (query.size >= 2 && (query[0] != 0.toByte() || query[1] != 0.toByte())) {
        query.copyOf().apply {
            this[0] = 0
            this[1] = 0
        }
    } else {
        query
    }
