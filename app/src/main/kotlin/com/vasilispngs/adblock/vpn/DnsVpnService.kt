package com.vasilispngs.adblock.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Resources
import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import androidx.core.net.toUri
import com.vasilispngs.adblock.MainActivity
import com.vasilispngs.adblock.R
import com.vasilispngs.adblock.appContainer
import com.vasilispngs.adblock.ui.withCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.FileDescriptor
import kotlin.concurrent.thread

class DnsVpnService : VpnService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val container by lazy { appContainer }
    private val cache = DnsCache(clockNanos = SystemClock::elapsedRealtimeNanos)
    private val writeLock = Any()
    private val inFlightLock = Any()
    private val inFlight = HashMap<DnsCache.Key, InFlightGroup>()
    @Volatile
    private var tunnel: ParcelFileDescriptor? = null
    @Volatile
    private var wakeWrite: FileDescriptor? = null
    private var forwardThread: Thread? = null
    private var connecting: Job? = null
    private var lastStartId = 0

    @Volatile
    private var server = ""

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.protection), NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        if (intent?.action == ACTION_STOP) {
            stop()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, notification(server.ifEmpty { null }), ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
        if (connecting?.isActive == true) {
            if (tunnel != null) publish()
        } else {
            var previousNetwork = container.network.currentNetworkState()
            container.tunnel.setOnline(previousNetwork.online)
            container.tunnel.update(TunnelState.Connecting)
            connecting = scope.launch {
                launch {
                    container.network.networkState.collect { current ->
                        val previous = previousNetwork
                        previousNetwork = current
                        container.tunnel.setOnline(current.online)
                        if (previous.online && !current.online) {
                            failInFlight(tunnel)
                            container.doh.cancelAll()
                            cache.clear()
                        } else if (current.online) {
                            val networkChanged = current.network != previous.network
                            if (networkChanged) cache.clear()
                            if ((!previous.online || networkChanged) && tunnel != null && container.tunnel.serverFailure.value != null) {
                                val url = server
                                if (url.isNotEmpty()) {
                                    container.doh.resolve(url, dohProbeQuery(url)) { result ->
                                        if (tunnel != null && url == server) container.tunnel.report(result, immediate = true)
                                    }
                                }
                            }
                        }
                    }
                }
                launch {
                    container.tunnel.serverFailure.collect {
                        if (tunnel != null) getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(server))
                    }
                }
                container.preferences.url.map(::dohUrl).collect { connect(it) }
            }
        }
        return START_STICKY
    }

    override fun onRevoke() = mainExecutor.execute(::stop)

    override fun onDestroy() {
        scope.cancel()
        close()
        super.onDestroy()
    }

    private suspend fun connect(url: String?) {
        if (url == null) return stop()
        if (url != server) {
            server = url
            cache.clear()
            failInFlight(tunnel)
            container.doh.cancelAll()
            container.tunnel.serverChanged()
            startForeground(NOTIFICATION_ID, notification(url), ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
        }
        if (tunnel == null) {
            if (!establish()) return stop()
            container.preferences.setEnabled(true)
        }
        publish()
    }

    private fun publish() {
        container.tunnel.update(
            when {
                isLockdownEnabled -> TunnelState.Lockdown
                isAlwaysOn -> TunnelState.AlwaysOn
                else -> TunnelState.On
            }
        )
    }

    private fun establish(): Boolean {
        val established = Builder()
            .setSession(getString(R.string.app_name))
            .setMtu(TUNNEL_MTU)
            .addAddress(TUNNEL_ADDRESS, 32)
            .addDnsServer(DNS_ADDRESS)
            .addRoute(DNS_ADDRESS, 32)
            .addAddress(TUNNEL_ADDRESS_V6, 128)
            .addDnsServer(DNS_ADDRESS_V6)
            .addRoute(DNS_ADDRESS_V6, 128)
            .addDisallowedApplication(packageName)
            .setMetered(false)
            .setBlocking(false)
            .setConfigureIntent(openApp())
            .establish() ?: return false
        val wake = try {
            Os.pipe()
        } catch (exception: Throwable) {
            val _ = runCatching { established.close() }
            throw exception
        }
        val doh = container.doh
        val worker = thread(start = false, name = "dns-tunnel") { forward(established, wake[0], doh) }
        synchronized(writeLock) {
            tunnel = established
            wakeWrite = wake[1]
            forwardThread = worker
        }
        worker.start()
        return true
    }

    private fun forward(tunnel: ParcelFileDescriptor, wakeRead: FileDescriptor, doh: DohClient) {
        val packet = ByteArray(MAX_PACKET)
        val pollFds = arrayOf(
            StructPollfd().apply {
                fd = tunnel.fileDescriptor
                events = OsConstants.POLLIN.toShort()
            },
            StructPollfd().apply {
                fd = wakeRead
                events = OsConstants.POLLIN.toShort()
            }
        )
        try {
            while (this.tunnel === tunnel) {
                pollFds[0].revents = 0
                pollFds[1].revents = 0
                try {
                    Os.poll(pollFds, -1)
                } catch (exception: ErrnoException) {
                    if (exception.errno == OsConstants.EINTR) continue else break
                }
                if (pollFds[1].revents.toInt() != 0) break
                val tunEvents = pollFds[0].revents.toInt()
                if ((tunEvents and (OsConstants.POLLERR or OsConstants.POLLHUP or OsConstants.POLLNVAL)) != 0) break
                if ((tunEvents and OsConstants.POLLIN) == 0) continue

                while (this.tunnel === tunnel) {
                    val length = try {
                        Os.read(tunnel.fileDescriptor, packet, 0, packet.size)
                    } catch (exception: ErrnoException) {
                        if (exception.errno == OsConstants.EAGAIN) break
                        if (exception.errno == OsConstants.EINTR) continue
                        return
                    }
                    if (length <= 0) break
                    when (val inbound = parseInboundPacket(packet, length)) {
                        is InboundPacket.TcpSyn -> writePacket(tunnel, tcpResetPacket(inbound))
                        is InboundPacket.UdpDns -> handleQuery(tunnel, doh, inbound.query)
                        null -> Unit
                    }
                }
            }
        } finally {
            val _ = runCatching { Os.close(wakeRead) }
            if (this.tunnel === tunnel) {
                mainExecutor.execute {
                    if (this.tunnel === tunnel) {
                        connecting?.cancel()
                        connecting = null
                        close()
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopServiceSelf()
                    }
                }
            }
        }
    }

    private fun handleQuery(tunnel: ParcelFileDescriptor, doh: DohClient, query: DnsQuery) {
        val key = cache.queryKey(query.message)
        cache.get(query.message, key)?.let { cached ->
            writePacket(tunnel, dnsResponsePacket(query, cached))
            return
        }
        if (key == null) {
            resolveDirect(tunnel, doh, query)
        } else {
            resolveCoalesced(tunnel, doh, key, query)
        }
    }

    private fun resolveDirect(tunnel: ParcelFileDescriptor, doh: DohClient, query: DnsQuery) {
        val url = server
        if (url.isEmpty()) {
            writePacket(tunnel, dnsResponsePacket(query, serverFailure(query.message)))
            return
        }
        doh.resolve(url, query.message) { result ->
            if (this.tunnel !== tunnel) return@resolve
            val message = (result as? DohResult.Answer)?.message ?: serverFailure(query.message)
            writePacket(tunnel, dnsResponsePacket(query, message))
            if (url == server) container.tunnel.report(result)
        }
    }

    private fun resolveCoalesced(
        tunnel: ParcelFileDescriptor,
        doh: DohClient,
        key: DnsCache.Key,
        query: DnsQuery
    ) {
        val url = server
        if (url.isEmpty()) {
            writePacket(tunnel, dnsResponsePacket(query, serverFailure(query.message)))
            return
        }
        val group = synchronized(inFlightLock) {
            val existing = inFlight[key]
            if (existing != null && existing.url == url && existing.waiters.size < MAX_COALESCED_WAITERS) {
                existing.waiters.add(query)
                return
            }
            val created = InFlightGroup(url, mutableListOf(query))
            if (existing == null || existing.url != url) inFlight[key] = created
            created
        }
        doh.resolve(url, query.message) { result ->
            val pending = synchronized(inFlightLock) {
                if (inFlight[key] === group) inFlight.remove(key)
                val snapshot = group.waiters.toList()
                group.waiters.clear()
                snapshot
            }
            if (this.tunnel !== tunnel) return@resolve
            if (result is DohResult.Answer && url == server) cache.put(query.message, result.message, key)
            for (target in pending) {
                val message = (result as? DohResult.Answer)?.message?.let { stampId(it, target.message) }
                    ?: serverFailure(target.message)
                writePacket(tunnel, dnsResponsePacket(target, message))
            }
            if (url == server) container.tunnel.report(result)
        }
    }

    private fun stampId(response: ByteArray, query: ByteArray): ByteArray {
        if (response.size >= 2 && query.size >= 2) {
            response[0] = query[0]
            response[1] = query[1]
        }
        return response
    }

    private fun failInFlight(active: ParcelFileDescriptor?) {
        val pending = synchronized(inFlightLock) {
            if (inFlight.isEmpty()) return
            buildList {
                for (group in inFlight.values) {
                    val _ = addAll(group.waiters)
                    group.waiters.clear()
                }
                inFlight.clear()
            }
        }
        if (active == null) return
        for (target in pending) {
            writePacket(active, dnsResponsePacket(target, serverFailure(target.message)))
        }
    }

    private fun writePacket(target: ParcelFileDescriptor, bytes: ByteArray) {
        synchronized(writeLock) {
            while (tunnel === target) {
                try {
                    Os.write(target.fileDescriptor, bytes, 0, bytes.size)
                    return
                } catch (exception: ErrnoException) {
                    if (exception.errno != OsConstants.EINTR) return
                } catch (_: Exception) {
                    return
                }
            }
        }
    }

    private fun stop() {
        connecting?.cancel()
        connecting = null
        container.scope.launch(Dispatchers.Main.immediate) { container.preferences.setEnabled(false) }
        close()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopServiceSelf()
    }

    private fun stopServiceSelf() {
        if (lastStartId != 0) stopSelf(lastStartId) else stopSelf()
    }

    private fun close() {
        var current: ParcelFileDescriptor? = null
        var wake: FileDescriptor? = null
        var worker: Thread? = null
        synchronized(writeLock) {
            current = tunnel
            wake = wakeWrite
            worker = forwardThread
            tunnel = null
            wakeWrite = null
            forwardThread = null
            server = ""
        }
        wake?.let { fd ->
            val _ = runCatching { Os.write(fd, byteArrayOf(1), 0, 1) }
            val _ = runCatching { Os.close(fd) }
        }
        worker?.takeIf { it !== Thread.currentThread() }?.let { thread ->
            val _ = runCatching { thread.join(CLOSE_JOIN_MILLIS) }
        }
        val _ = runCatching { current?.close() }
        synchronized(inFlightLock) { inFlight.clear() }
        container.doh.cancelAll()
        cache.clear()
        container.tunnel.update(TunnelState.Off)
    }

    private fun notification(url: String?): Notification =
        Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_shield)
            .setContentTitle(getString(R.string.protection_on))
            .serverStatus(url?.toUri()?.host, container.tunnel.serverFailure.value, resources)
            .setContentIntent(openApp())
            .setOngoing(true)
            .build()

    private fun openApp(): PendingIntent =
        PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    private class InFlightGroup(val url: String, val waiters: MutableList<DnsQuery>)

    companion object {
        internal const val ACTION_STOP = "com.vasilispngs.adblock.STOP"
        private const val CHANNEL_ID = "dns"
        private const val NOTIFICATION_ID = 1
        private const val TUNNEL_ADDRESS = "198.18.0.1"
        private const val DNS_ADDRESS = "198.18.0.53"
        private const val TUNNEL_ADDRESS_V6 = "fd00:198:18::1"
        private const val DNS_ADDRESS_V6 = "fd00:198:18::53"
        private const val MAX_PACKET = 0xFFFF
        private const val MAX_COALESCED_WAITERS = 16
        private const val CLOSE_JOIN_MILLIS = 500L
    }
}

private fun Notification.Builder.serverStatus(host: String?, failure: DohResult?, resources: Resources): Notification.Builder =
    if (host != null && failure != null) {
        val text = resources.getString(R.string.server_not_answering_host, host).withCode(failure.errorCode(), resources)
        setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))
    } else {
        setContentText(host)
    }
