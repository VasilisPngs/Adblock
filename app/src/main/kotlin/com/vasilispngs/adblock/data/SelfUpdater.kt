package com.vasilispngs.adblock.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import com.vasilispngs.adblock.MainActivity
import com.vasilispngs.adblock.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URISyntaxException
import java.net.URL
import java.net.URLConnection
import java.security.MessageDigest

internal const val UPDATED_MARKER = "self-update"

private class Release(val url: String, val digest: String)

private sealed interface ReleaseCheck {
    data class Found(val release: Release?) : ReleaseCheck
    data object Unchanged : ReleaseCheck
}

class SelfUpdater(
    private val context: Context,
    private val scope: CoroutineScope,
    private val open: (URL) -> URLConnection,
    private val now: () -> Long = System::currentTimeMillis,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val lock = Any()
    private val state = MutableStateFlow<SelfUpdate>(SelfUpdate.Idle)
    private val pendingConfirmation = MutableStateFlow<Intent?>(null)
    private val apk = File(context.cacheDir, APK_NAME)
    private val installed by lazy { File(context.applicationInfo.sourceDir).inputStream().use(::sha256) }
    @Volatile
    private var release: Release? = null
    @Volatile
    private var etag: String? = null
    @Volatile
    private var nextCheckAt = 0L
    @Volatile
    private var cleaned = false
    private var work: Job? = null
    private var confirmationFail: Pair<Intent, () -> Unit>? = null

    val status: StateFlow<SelfUpdate> = state.asStateFlow()
    val confirmation: StateFlow<Intent?> = pendingConfirmation.asStateFlow()

    fun check() {
        synchronized(lock) {
            if (work?.isActive == true || state.value == SelfUpdate.Downloading || state.value == SelfUpdate.Installing) return
            if (now() < nextCheckAt) return
            work = scope.launch {
                val result = try {
                    checkRelease()
                } catch (_: IOException) {
                    ReleaseCheck.Unchanged
                } catch (_: JSONException) {
                    ReleaseCheck.Unchanged
                }
                if (result is ReleaseCheck.Found) {
                    synchronized(lock) {
                        release = result.release
                        if (state.value != SelfUpdate.Downloading && state.value != SelfUpdate.Installing) {
                            state.value = if (result.release == null) SelfUpdate.Idle else SelfUpdate.Available
                        }
                    }
                }
            }
        }
    }

    fun update() {
        synchronized(lock) {
            if (release == null) return
            if (state.value != SelfUpdate.Available && state.value != SelfUpdate.Failed) return
            val retrying = state.value == SelfUpdate.Failed
            val checking = work
            state.value = SelfUpdate.Downloading
            work = scope.launch {
                checking?.join()
                if (retrying) {
                    val refreshed = try {
                        checkRelease()
                    } catch (_: IOException) {
                        currentCoroutineContext().ensureActive()
                        ReleaseCheck.Unchanged
                    } catch (_: JSONException) {
                        ReleaseCheck.Unchanged
                    }
                    if (refreshed is ReleaseCheck.Found) {
                        synchronized(lock) { release = refreshed.release }
                    }
                }
                val newer = release
                if (newer == null) {
                    state.value = SelfUpdate.Idle
                    return@launch
                }
                if (download(newer)) install(newer)
            }
        }
    }

    fun confirmationShown(intent: Intent) {
        pendingConfirmation.compareAndSet(intent, null)
    }

    fun confirmationFailed(intent: Intent) {
        pendingConfirmation.compareAndSet(intent, null)
        val abort = synchronized(lock) {
            if (confirmationFail?.first === intent) {
                confirmationFail?.second.also { confirmationFail = null }
            } else {
                null
            }
        }
        abort?.invoke()
    }

    private suspend fun checkRelease(): ReleaseCheck = withContext(ioDispatcher) {
        if (!cleaned) {
            cleaned = true
            apk.delete()
            if (context.packageManager.packageInstaller.mySessions.isEmpty()) {
                File(context.noBackupFilesDir, UPDATED_MARKER).delete()
            }
        }
        currentCoroutineContext().ensureActive()
        val headers = etag?.let { GITHUB_HEADERS + (IF_NONE_MATCH to it) } ?: GITHUB_HEADERS
        val connection = open(URI(RELEASE_URL).toURL()) as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MILLIS
        connection.readTimeout = TIMEOUT_MILLIS
        headers.forEach(connection::setRequestProperty)
        val onCancel = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause is CancellationException) connection.disconnect()
        }
        try {
            when (val code = connection.responseCode) {
                HttpURLConnection.HTTP_NOT_MODIFIED -> {
                    nextCheckAt = nextCheckUntil(connection)
                    ReleaseCheck.Unchanged
                }
                HttpURLConnection.HTTP_OK -> {
                    val body = connection.inputStream.use { it.reader().readText() }
                    val assets = JSONObject(body).getJSONArray("assets")
                    val asset = (0 until assets.length()).map(assets::getJSONObject).firstOrNull { it.getString("name") == APK_NAME }
                        ?: throw IOException("No $APK_NAME in the release")
                    val digest = if (asset.isNull("digest")) "" else asset.getString("digest")
                    if (!digest.startsWith("sha256:")) throw IOException("Missing digest for $APK_NAME")
                    val downloadUrl = asset.getString("browser_download_url")
                    if (!isHttpsUrl(downloadUrl)) throw IOException("Insecure download URL")
                    val newer = Release(downloadUrl, digest).takeIf { it.digest != installed }
                    connection.getHeaderField(ETAG)?.let { etag = it }
                    nextCheckAt = nextCheckUntil(connection)
                    ReleaseCheck.Found(newer)
                }
                else -> {
                    rateLimitUntil(connection)?.let { nextCheckAt = it }
                    throw IOException("HTTP $code")
                }
            }
        } catch (exception: IOException) {
            currentCoroutineContext().ensureActive()
            throw exception
        } finally {
            onCancel?.dispose()
            connection.disconnect()
        }
    }

    private suspend fun download(release: Release): Boolean {
        state.value = SelfUpdate.Downloading
        val downloaded = try {
            withContext(ioDispatcher) {
                fetch(release.url) { input ->
                    apk.outputStream().use { output ->
                        sha256(input) { buffer, read -> output.write(buffer, 0, read) }
                    }
                } == release.digest
            }
        } catch (exception: CancellationException) {
            apk.delete()
            throw exception
        } catch (_: IOException) {
            apk.delete()
            currentCoroutineContext().ensureActive()
            state.value = SelfUpdate.Failed
            return false
        }
        if (!downloaded) {
            apk.delete()
            state.value = SelfUpdate.Failed
        }
        return downloaded
    }

    private suspend fun install(release: Release) {
        state.value = SelfUpdate.Installing
        val marker = File(context.noBackupFilesDir, UPDATED_MARKER)
        val failure = try {
            withContext(ioDispatcher) {
                marker.writeText(release.digest)
                commit()
            }
        } catch (exception: CancellationException) {
            marker.delete()
            apk.delete()
            throw exception
        } catch (_: Exception) {
            SelfUpdate.Failed
        }
        if (failure != null) {
            marker.delete()
            state.value = failure
        }
        apk.delete()
    }

    internal suspend fun commit(
        requireUserAction: Int = PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED
    ): SelfUpdate.Failed? {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setSize(apk.length())
            setRequireUserAction(requireUserAction)
        }
        val id = try {
            installer.createSession(params)
        } catch (_: Exception) {
            return SelfUpdate.Failed
        }
        val action = "${context.packageName}.SELF_UPDATE_$id"
        val result = CompletableDeferred<Intent>()
        var prompted = false
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context, intent: Intent) {
                if (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE) == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    prompted = true
                    val confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                    if (confirm == null) {
                        val _ = runCatching { installer.abandonSession(id) }
                        result.complete(Intent().putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE))
                    } else {
                        synchronized(lock) {
                            confirmationFail = confirm to {
                                val _ = runCatching { installer.abandonSession(id) }
                                result.complete(Intent().putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE))
                            }
                        }
                        pendingConfirmation.value = confirm
                    }
                } else {
                    result.complete(intent)
                }
            }
        }
        context.registerReceiver(receiver, IntentFilter(action), Context.RECEIVER_NOT_EXPORTED)
        val status = try {
            installer.openSession(id).use { session ->
                apk.inputStream().use { input ->
                    session.openWrite(APK_NAME, 0, apk.length()).use { output ->
                        input.copyTo(output)
                        session.fsync(output)
                    }
                }
                session.commit(
                    PendingIntent.getBroadcast(
                        context,
                        id,
                        Intent(action).setPackage(context.packageName),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                    ).intentSender
                )
            }
            result.await()
        } catch (exception: CancellationException) {
            val _ = runCatching { installer.abandonSession(id) }
            throw exception
        } catch (_: Exception) {
            val _ = runCatching { installer.abandonSession(id) }
            return SelfUpdate.Failed
        } finally {
            synchronized(lock) { confirmationFail = null }
            pendingConfirmation.value = null
            val _ = runCatching { context.unregisterReceiver(receiver) }
        }
        val code = status.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        return when {
            code == PackageInstaller.STATUS_SUCCESS -> null
            code == PackageInstaller.STATUS_FAILURE_ABORTED && !prompted &&
                requireUserAction == PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED ->
                commit(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
            else -> SelfUpdate.Failed
        }
    }

    private fun nextCheckUntil(connection: HttpURLConnection): Long =
        rateLimitUntil(connection) ?: (now() + maxAgeMillis(connection.getHeaderField(CACHE_CONTROL)))

    private fun rateLimitUntil(connection: HttpURLConnection): Long? {
        val current = now()
        connection.getHeaderField(RETRY_AFTER)?.trim()?.toLongOrNull()?.takeIf { it > 0 }?.let {
            return current + it * MILLIS_PER_SECOND
        }
        if (connection.getHeaderField(RATE_LIMIT_REMAINING)?.trim() == "0") {
            connection.getHeaderField(RATE_LIMIT_RESET)?.trim()?.toLongOrNull()?.let { reset ->
                return maxOf(current, reset * MILLIS_PER_SECOND)
            }
        }
        return null
    }

    private fun maxAgeMillis(cacheControl: String?): Long =
        cacheControl?.let { MAX_AGE_PATTERN.find(it)?.groupValues?.get(1)?.toLongOrNull() }
            ?.times(MILLIS_PER_SECOND)
            ?: 0L

    private suspend fun <T> fetch(url: String, read: (InputStream) -> T): T {
        if (!isHttpsUrl(url)) throw IOException("Insecure download URL")
        val target = try {
            URI(url).toURL()
        } catch (exception: IllegalArgumentException) {
            throw IOException(exception)
        } catch (exception: URISyntaxException) {
            throw IOException(exception)
        }
        currentCoroutineContext().ensureActive()
        val connection = open(target) as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MILLIS
        connection.readTimeout = TIMEOUT_MILLIS
        val onCancel = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause is CancellationException) connection.disconnect()
        }
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${connection.responseCode}")
            return connection.inputStream.use(read)
        } catch (exception: IOException) {
            currentCoroutineContext().ensureActive()
            throw exception
        } finally {
            onCancel?.dispose()
            connection.disconnect()
        }
    }

    private fun isHttpsUrl(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        return uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrEmpty()
    }

    private companion object {
        const val TIMEOUT_MILLIS = 30_000
        const val MILLIS_PER_SECOND = 1_000L
        const val APK_NAME = "Adblock.apk"
        const val RELEASE_URL = "https://api.github.com/repos/VasilisPngs/Adblock/releases/tags/Adblock"
        const val ETAG = "ETag"
        const val IF_NONE_MATCH = "If-None-Match"
        const val CACHE_CONTROL = "Cache-Control"
        const val RETRY_AFTER = "Retry-After"
        const val RATE_LIMIT_REMAINING = "X-RateLimit-Remaining"
        const val RATE_LIMIT_RESET = "X-RateLimit-Reset"
        val GITHUB_HEADERS = mapOf("Accept" to "application/vnd.github+json", "X-GitHub-Api-Version" to "2026-03-10")
        val MAX_AGE_PATTERN = Regex("(?:^|[,\\s])max-age=(\\d+)", RegexOption.IGNORE_CASE)
    }
}

internal fun sha256(input: InputStream, onRead: (ByteArray, Int) -> Unit = { _, _ -> }): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(BUFFER_SIZE)
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        digest.update(buffer, 0, read)
        onRead(buffer, read)
    }
    return "sha256:" + digest.digest().toHexString()
}

internal fun Context.consumeSelfUpdate(): Boolean {
    val marker = File(noBackupFilesDir, UPDATED_MARKER)
    if (!marker.isFile) return false
    val expected = runCatching { marker.readText() }.getOrNull()
    marker.delete()
    if (expected.isNullOrEmpty()) return false
    val installed = runCatching { File(applicationInfo.sourceDir).inputStream().use(::sha256) }.getOrNull()
    return installed == expected
}

internal fun Context.notifyUpdated() {
    val notifications = getSystemService(NotificationManager::class.java)
    notifications.createNotificationChannel(
        NotificationChannel(UPDATES_CHANNEL, getString(R.string.updates), NotificationManager.IMPORTANCE_LOW)
    )
    notifications.notify(
        UPDATED_ID,
        Notification.Builder(this, UPDATES_CHANNEL)
            .setSmallIcon(R.drawable.ic_shield)
            .setContentTitle(getString(R.string.app_updated))
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .setAutoCancel(true)
            .build()
    )
}

private const val BUFFER_SIZE = 64 * 1024
private const val UPDATES_CHANNEL = "updates"
private const val UPDATED_ID = 2
