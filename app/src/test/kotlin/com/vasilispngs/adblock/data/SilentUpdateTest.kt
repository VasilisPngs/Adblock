package com.vasilispngs.adblock.data

import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageInstaller
import android.os.Looper
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowPackageInstaller
import org.robolectric.util.ReflectionHelpers
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [SilentUpdateTest.Installer::class, SilentUpdateTest.Session::class])
class SilentUpdateTest {
    private val context = RuntimeEnvironment.getApplication()

    @After
    fun reset() {
        Installer.requested.clear()
        Installer.failure = null
        Session.statuses.clear()
        File(context.noBackupFilesDir, UPDATED_MARKER).delete()
    }

    @Test
    fun `asks the user when the system refuses to update without asking`() = runTest {
        Session.statuses += listOf(status(PackageInstaller.STATUS_FAILURE_ABORTED, "INSTALL_FAILED_ABORTED: Permission denied"))
        Session.statuses += listOf(status(PackageInstaller.STATUS_SUCCESS))

        assertNull(commit())
        assertEquals(
            listOf(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED, PackageInstaller.SessionParams.USER_ACTION_REQUIRED),
            Installer.requested
        )
    }

    @Test
    fun `does not ask again after the user cancels`() = runTest {
        Session.statuses += listOf(
            status(PackageInstaller.STATUS_PENDING_USER_ACTION).putExtra(Intent.EXTRA_INTENT, Intent(CONFIRM)),
            status(PackageInstaller.STATUS_FAILURE_ABORTED, "INSTALL_FAILED_ABORTED: User rejected permissions")
        )

        assertEquals(SelfUpdate.Failed, commit())
        assertEquals(listOf(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED), Installer.requested)
    }

    @Test
    fun `reports failure when the system refuses to open a session`() = runTest {
        Installer.failure = SecurityException("Denied")

        assertEquals(SelfUpdate.Failed, commit())
    }

    @Test
    fun `fails without hanging when pending user action omits confirmation intent`() = runTest {
        Session.statuses += listOf(status(PackageInstaller.STATUS_PENDING_USER_ACTION))

        assertEquals(SelfUpdate.Failed, commit())
        assertEquals(listOf(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED), Installer.requested)
    }

    @Test
    fun `fails without hanging when launching confirmation fails`() = runTest {
        Session.statuses += listOf(
            status(PackageInstaller.STATUS_PENDING_USER_ACTION).putExtra(Intent.EXTRA_INTENT, Intent(CONFIRM))
        )
        File(context.cacheDir, "Adblock.apk").writeText("apk")
        val updater = SelfUpdater(context, backgroundScope, { url -> url.openConnection() })
        val result = async { updater.commit() }
        while (updater.confirmation.value == null) {
            shadowOf(Looper.getMainLooper()).idle()
            yield()
        }
        val confirm = checkNotNull(updater.confirmation.value)
        updater.confirmationShown(confirm)
        updater.confirmationFailed(confirm)
        while (!result.isCompleted) {
            shadowOf(Looper.getMainLooper()).idle()
            yield()
        }

        assertEquals(SelfUpdate.Failed, result.await())
        assertNull(updater.confirmation.value)
    }

    @Test
    fun `confirms a self-update only when the installed APK matches the expected digest`() {
        val source = File(context.cacheDir, "installed.apk").apply { writeText("installed-apk") }
        context.applicationInfo.sourceDir = source.path
        val marker = File(context.noBackupFilesDir, UPDATED_MARKER)

        marker.writeText("sha256:stale")
        assertFalse(context.consumeSelfUpdate())
        assertFalse(marker.exists())

        marker.writeText(source.inputStream().use(::sha256))
        assertTrue(context.consumeSelfUpdate())
        assertFalse(marker.exists())
    }

    @Test
    fun `rechecks with etag after max-age and detects a newer release`() = runTest {
        val source = File(context.cacheDir, "installed.apk").apply { writeText("installed-apk") }
        context.applicationInfo.sourceDir = source.path
        val installedDigest = source.inputStream().use(::sha256)
        val dispatcher = StandardTestDispatcher(testScheduler)
        var now = 100_000L
        val seenTags = mutableListOf<String?>()
        val responses = ArrayDeque(
            listOf(
                FakeResponse(
                    code = HttpURLConnection.HTTP_OK,
                    headers = mapOf("ETag" to "\"v1\"", "Cache-Control" to "public, max-age=60, s-maxage=60"),
                    body = releaseBody(installedDigest)
                ),
                FakeResponse(
                    code = HttpURLConnection.HTTP_NOT_MODIFIED,
                    headers = mapOf("ETag" to "W/\"v1\"", "Cache-Control" to "public, max-age=60, s-maxage=60")
                ),
                FakeResponse(
                    code = HttpURLConnection.HTTP_OK,
                    headers = mapOf("ETag" to "\"v2\"", "Cache-Control" to "public, max-age=60, s-maxage=60"),
                    body = releaseBody("sha256:newer")
                )
            )
        )
        val updater = SelfUpdater(
            context = context,
            scope = this,
            open = { url -> FakeConnection(url, responses.removeFirst()) { seenTags += it["If-None-Match"] } },
            now = { now },
            ioDispatcher = dispatcher
        )

        updater.check()
        testScheduler.advanceUntilIdle()
        assertEquals(SelfUpdate.Idle, updater.status.value)
        assertEquals(listOf<String?>(null), seenTags)

        now += 30_000L
        updater.check()
        testScheduler.advanceUntilIdle()
        assertEquals(1, seenTags.size)

        now += 30_000L
        updater.check()
        testScheduler.advanceUntilIdle()
        assertEquals(SelfUpdate.Idle, updater.status.value)
        assertEquals(listOf(null, "\"v1\""), seenTags)

        now += 60_000L
        updater.check()
        testScheduler.advanceUntilIdle()
        assertEquals(SelfUpdate.Available, updater.status.value)
        assertEquals(listOf(null, "\"v1\"", "\"v1\""), seenTags)
    }

    @Test
    fun `keeps available update on network error and respects rate-limit backoff`() = runTest {
        val source = File(context.cacheDir, "installed.apk").apply { writeText("installed-apk") }
        context.applicationInfo.sourceDir = source.path
        val dispatcher = StandardTestDispatcher(testScheduler)
        var now = 1_000_000L
        var calls = 0
        val updater = SelfUpdater(
            context = context,
            scope = this,
            open = { url ->
                calls++
                when (calls) {
                    1 -> FakeConnection(
                        url,
                        FakeResponse(
                            code = HttpURLConnection.HTTP_OK,
                            headers = mapOf("ETag" to "\"v2\"", "Cache-Control" to "public, max-age=60"),
                            body = releaseBody("sha256:newer")
                        )
                    )
                    2 -> throw IOException("offline")
                    3 -> FakeConnection(
                        url,
                        FakeResponse(
                            code = HttpURLConnection.HTTP_FORBIDDEN,
                            headers = mapOf("X-RateLimit-Remaining" to "0", "X-RateLimit-Reset" to "1500")
                        )
                    )
                    4 -> FakeConnection(
                        url,
                        FakeResponse(
                            code = HttpURLConnection.HTTP_FORBIDDEN,
                            headers = mapOf("Retry-After" to "120")
                        )
                    )
                    else -> FakeConnection(
                        url,
                        FakeResponse(code = HttpURLConnection.HTTP_NOT_MODIFIED)
                    )
                }
            },
            now = { now },
            ioDispatcher = dispatcher
        )

        updater.check()
        testScheduler.advanceUntilIdle()
        assertEquals(SelfUpdate.Available, updater.status.value)

        now += 60_000L
        updater.check()
        testScheduler.advanceUntilIdle()
        assertEquals(SelfUpdate.Available, updater.status.value)
        assertEquals(2, calls)

        updater.check()
        testScheduler.advanceUntilIdle()
        assertEquals(SelfUpdate.Available, updater.status.value)
        assertEquals(3, calls)

        now = 1_499_000L
        updater.check()
        testScheduler.advanceUntilIdle()
        assertEquals(3, calls)

        now = 1_500_000L
        updater.check()
        testScheduler.advanceUntilIdle()
        assertEquals(4, calls)

        now = 1_619_000L
        updater.check()
        testScheduler.advanceUntilIdle()
        assertEquals(4, calls)

        now = 1_620_000L
        updater.check()
        testScheduler.advanceUntilIdle()
        assertEquals(5, calls)
        assertEquals(SelfUpdate.Available, updater.status.value)
    }

    @Test
    fun `ignores releases with non-https download URLs`() = runTest {
        val source = File(context.cacheDir, "installed.apk").apply { writeText("installed-apk") }
        context.applicationInfo.sourceDir = source.path
        val dispatcher = StandardTestDispatcher(testScheduler)
        val updater = SelfUpdater(
            context = context,
            scope = this,
            open = { url ->
                FakeConnection(
                    url,
                    FakeResponse(
                        code = HttpURLConnection.HTTP_OK,
                        body = """{"assets":[{"name":"Adblock.apk","browser_download_url":"http://example.invalid/Adblock.apk","digest":"sha256:newer"}]}"""
                    )
                )
            },
            now = { 0L },
            ioDispatcher = dispatcher
        )

        updater.check()
        testScheduler.advanceUntilIdle()
        assertEquals(SelfUpdate.Idle, updater.status.value)
    }

    @Test
    fun `refreshes release metadata when retrying after rolling tag update`() = runTest {
        val source = File(context.cacheDir, "installed.apk").apply { writeText("installed-apk") }
        context.applicationInfo.sourceDir = source.path
        val v3Bytes = "release-v3-apk"
        val v3Digest = v3Bytes.byteInputStream().use(::sha256)
        val dispatcher = StandardTestDispatcher(testScheduler)
        val responses = ArrayDeque(
            listOf(
                FakeResponse(
                    code = HttpURLConnection.HTTP_OK,
                    headers = mapOf("ETag" to "\"v2\"", "Cache-Control" to "public, max-age=60"),
                    body = releaseBody("sha256:stale-v2")
                ),
                FakeResponse(code = HttpURLConnection.HTTP_OK, body = v3Bytes),
                FakeResponse(
                    code = HttpURLConnection.HTTP_OK,
                    headers = mapOf("ETag" to "\"v3\"", "Cache-Control" to "public, max-age=60"),
                    body = releaseBody(v3Digest)
                ),
                FakeResponse(code = HttpURLConnection.HTTP_OK, body = v3Bytes)
            )
        )
        Session.statuses += listOf(status(PackageInstaller.STATUS_SUCCESS))
        val updater = SelfUpdater(
            context = context,
            scope = this,
            open = { url -> FakeConnection(url, responses.removeFirst()) },
            now = { 0L },
            ioDispatcher = dispatcher
        )

        updater.check()
        testScheduler.advanceUntilIdle()
        assertEquals(SelfUpdate.Available, updater.status.value)

        updater.update()
        testScheduler.advanceUntilIdle()
        assertEquals(SelfUpdate.Failed, updater.status.value)

        updater.update()
        testScheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()
        testScheduler.advanceUntilIdle()
        assertEquals(SelfUpdate.Installing, updater.status.value)
        assertTrue(responses.isEmpty())
    }

    private suspend fun TestScope.commit(): SelfUpdate.Failed? {
        File(context.cacheDir, "Adblock.apk").writeText("apk")
        val updater = SelfUpdater(context, backgroundScope, { url -> url.openConnection() })
        val result = async { updater.commit() }
        while (!result.isCompleted) {
            shadowOf(Looper.getMainLooper()).idle()
            yield()
        }
        return result.await()
    }

    private fun releaseBody(digest: String) =
        """{"assets":[{"name":"Adblock.apk","browser_download_url":"https://example.invalid/Adblock.apk","digest":"$digest"}]}"""

    private fun status(code: Int, message: String? = null) =
        Intent().putExtra(PackageInstaller.EXTRA_STATUS, code).putExtra(PackageInstaller.EXTRA_STATUS_MESSAGE, message)

    private class FakeResponse(
        val code: Int,
        val headers: Map<String, String> = emptyMap(),
        val body: String = ""
    )

    private class FakeConnection(
        url: URL,
        private val response: FakeResponse,
        private val onRequest: (Map<String, String>) -> Unit = {}
    ) : HttpURLConnection(url) {
        private val requestHeaders = mutableMapOf<String, String>()
        private var reported = false

        override fun setRequestProperty(key: String?, value: String?) {
            if (key != null && value != null) requestHeaders[key] = value
        }

        override fun getResponseCode(): Int {
            if (!reported) {
                reported = true
                onRequest(requestHeaders)
            }
            return response.code
        }

        override fun getHeaderField(name: String?): String? =
            response.headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

        override fun getInputStream(): InputStream = response.body.byteInputStream()

        override fun connect() = Unit

        override fun disconnect() = Unit

        override fun usingProxy(): Boolean = false
    }

    @Implements(PackageInstaller::class)
    class Installer : ShadowPackageInstaller() {
        @Implementation
        override fun createSession(params: PackageInstaller.SessionParams): Int {
            failure?.let { throw it }
            requested += ReflectionHelpers.getField<Int>(params, "requireUserAction")
            return super.createSession(params)
        }

        companion object {
            val requested = mutableListOf<Int>()
            var failure: RuntimeException? = null
        }
    }

    @Implements(PackageInstaller.Session::class)
    class Session : ShadowPackageInstaller.ShadowSession() {
        @Implementation
        override fun commit(statusReceiver: IntentSender) {
            statuses.removeFirst().forEach { statusReceiver.sendIntent(RuntimeEnvironment.getApplication(), 0, it, null, null) }
        }

        companion object {
            val statuses = ArrayDeque<List<Intent>>()
        }
    }

    private companion object {
        const val CONFIRM = "android.content.pm.action.CONFIRM_INSTALL"
    }
}
