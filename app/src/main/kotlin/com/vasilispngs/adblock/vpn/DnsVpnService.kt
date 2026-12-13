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
import java.net.URI
import kotlin.concurrent.thread

class DnsVpnService : VpnService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val container by lazy { appContainer }
    private val cache = DnsCache()
    private val writeLock = Any()
    private val inFlightLock = Any()
    private val inFlight = HashMap<DnsCache.Key, InFlightGroup>()
    @Volatile
    private var tunnel: ParcelFileDescriptor? = null
    @Volatile
    private var wakeWrite: FileDescriptor? = null
    private var connecting: Job? = null

    @Volatile
    private var server = ""

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.dns_over_https), NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stop()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, notification(server.ifEmpty { null }), ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
        if (connecting?.isActive == true) {
            if (tunnel != null) publish()
        } else {
            container.tunnel.setOnline(container.network.isOnline())
            container.tunnel.update(TunnelState.Connecting)
            connecting = scope.launch {
                launch {
                    var wasOnline = container.network.isOnline()
                    container.network.online.collect { online ->
                        container.tunnel.setOnline(online)
                        if (online && !wasOnline && tunnel != null) warmUp(server)
                        wasOnline = online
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
        val serverChanged = url != server
        if (serverChanged) {
            server = url
            cache.clear()
            synchronized(inFlightLock) { inFlight.clear() }
            container.doh.cancelAll()
            container.tunnel.serverChanged()
            startForeground(NOTIFICATION_ID, notification(url), ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
        }
        val newlyEstablished = tunnel == null
        if (newlyEstablished) {
            if (!establish()) return stop()
            container.preferences.setEnabled(true)
        }
        publish()
        if ((serverChanged || newlyEstablished) && container.network.isOnline()) warmUp(url)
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
        val builder = Builder()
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
        BYPASS_DNS_V4.forEach { builder.addRoute(it, 32) }
        BYPASS_DNS_V6.forEach { builder.addRoute(it, 128) }
        val established = builder.establish() ?: return false
        val wake = try {
            Os.pipe()
        } catch (exception: Throwable) {
            val _ = runCatching { established.close() }
            throw exception
        }
        synchronized(writeLock) {
            tunnel = established
            wakeWrite = wake[1]
        }
        val doh = container.doh
        thread(name = "dns-tunnel") { forward(established, wake[0], doh) }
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
                        is InboundPacket.UdpBlocked -> writePacket(tunnel, udpUnreachablePacket(inbound))
                        is InboundPacket.UdpDns -> handleQuery(tunnel, doh, inbound.query)
                        null -> Unit
                    }
                }
            }
        } finally {
            val _ = runCatching { Os.close(wakeRead) }
        }
    }

    private fun handleQuery(tunnel: ParcelFileDescriptor, doh: DohClient, query: DnsQuery) {
        val key = cache.queryKey(query.message)
        if (key != null && key.name in LOCAL_NXDOMAIN_NAMES) {
            writePacket(tunnel, dnsResponsePacket(query, nxdomainResponse(query.message)))
            return
        }
        cache.lookup(query.message, key)?.let { hit ->
            writePacket(tunnel, dnsResponsePacket(query, hit.response))
            if (hit.refresh && key != null) resolveCoalesced(tunnel, doh, key, query.message, null)
            return
        }
        if (key == null) {
            resolveDirect(tunnel, doh, query)
        } else {
            resolveCoalesced(tunnel, doh, key, query.message, query)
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
            if (result is DohResult.Answer && url == server) cache.put(query.message, result.message)
            val message = (result as? DohResult.Answer)?.message ?: serverFailure(query.message)
            writePacket(tunnel, dnsResponsePacket(query, message))
            if (url == server) container.tunnel.report(result)
        }
    }

    private fun resolveCoalesced(
        tunnel: ParcelFileDescriptor,
        doh: DohClient,
        key: DnsCache.Key,
        sampleMessage: ByteArray,
        waiter: DnsQuery?
    ) {
        val url = server
        if (url.isEmpty()) {
            waiter?.let { writePacket(tunnel, dnsResponsePacket(it, serverFailure(it.message))) }
            return
        }
        val group = synchronized(inFlightLock) {
            val existing = inFlight[key]
            if (existing != null && existing.url == url) {
                if (waiter == null) return
                if (existing.waiters.size < MAX_COALESCED_WAITERS) {
                    existing.waiters.add(waiter)
                    return
                }
            }
            val created = InFlightGroup(url, if (waiter != null) mutableListOf(waiter) else mutableListOf())
            if (existing == null || existing.url != url) inFlight[key] = created
            created
        }
        doh.resolve(url, sampleMessage) { result ->
            val pending = synchronized(inFlightLock) {
                if (inFlight[key] === group) inFlight.remove(key)
                val snapshot = group.waiters.toList()
                group.waiters.clear()
                snapshot
            }
            if (this.tunnel !== tunnel) return@resolve
            if (result is DohResult.Answer && url == server) cache.put(sampleMessage, result.message, key)
            if (pending.size == 1) {
                val target = pending[0]
                val message = (result as? DohResult.Answer)?.message?.let { stampId(it, target.message, copy = false) }
                    ?: serverFailure(target.message)
                writePacket(tunnel, dnsResponsePacket(target, message))
            } else {
                for (target in pending) {
                    val message = (result as? DohResult.Answer)?.message?.let { stampId(it, target.message, copy = true) }
                        ?: serverFailure(target.message)
                    writePacket(tunnel, dnsResponsePacket(target, message))
                }
            }
            if (url == server && (pending.isNotEmpty() || result is DohResult.Answer)) container.tunnel.report(result)
        }
    }

    private fun stampId(response: ByteArray, query: ByteArray, copy: Boolean): ByteArray {
        val out = if (copy) response.copyOf() else response
        if (out.size >= 2 && query.size >= 2) {
            out[0] = query[0]
            out[1] = query[1]
        }
        return out
    }

    private fun warmUp(url: String) {
        if (url.isEmpty()) return
        val host = runCatching { URI(url).host }.getOrNull() ?: return
        val query = addressQuery(if (host.startsWith('[')) PROBE_HOST else host)
        container.doh.resolve(url, query) { result ->
            if (result is DohResult.Answer && url == server) {
                cache.put(query, result.message)
                container.tunnel.report(result)
            }
        }
    }

    private fun writePacket(target: ParcelFileDescriptor, bytes: ByteArray) {
        synchronized(writeLock) {
            if (tunnel !== target) return
            val _ = runCatching { Os.write(target.fileDescriptor, bytes, 0, bytes.size) }
        }
    }

    private fun stop() {
        connecting?.cancel()
        connecting = null
        container.scope.launch { container.preferences.setEnabled(false) }
        close()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun close() {
        val (current, wake) = synchronized(writeLock) {
            val active = tunnel
            val pipe = wakeWrite
            tunnel = null
            wakeWrite = null
            active to pipe
        }
        wake?.let { fd ->
            val _ = runCatching { Os.write(fd, byteArrayOf(1), 0, 1) }
            val _ = runCatching { Os.close(fd) }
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
            .setContentTitle(getString(R.string.dns_over_https_on))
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
        private const val PROBE_HOST = "example.com"
        private const val MAX_PACKET = 0xFFFF
        private const val MAX_COALESCED_WAITERS = 16
        private val LOCAL_NXDOMAIN_NAMES = setOf(
            "_dns.resolver.arpa",
            "use-application-dns.net"
        )
        private val BYPASS_DNS_V4 = arrayOf(
            "8.8.8.8",
            "8.8.4.4",
            "1.1.1.1",
            "1.0.0.1",
            "104.16.248.249",
            "104.16.249.249",
            "162.159.61.4",
            "172.64.41.4",
            "9.9.9.9",
            "149.112.112.112",
            "208.67.222.222",
            "208.67.220.220",
            "146.112.41.2",
            "223.5.5.5",
            "223.6.6.6",
            "119.29.29.29"
        )
        private val BYPASS_DNS_V6 = arrayOf(
            "2001:4860:4860::8888",
            "2001:4860:4860::8844",
            "2606:4700:4700::1111",
            "2606:4700:4700::1001",
            "2606:4700::6810:f8f9",
            "2606:4700::6810:f9f9",
            "2803:f800:53::4",
            "2a06:98c1:52::4",
            "2620:fe::fe",
            "2620:fe::9",
            "2620:119:35::35",
            "2620:119:53::53",
            "2620:119:fc::2",
            "2400:3200::1",
            "2400:3200:baba::1"
        )
    }
}

internal fun Notification.Builder.serverStatus(host: String?, failure: DohResult?, resources: Resources): Notification.Builder =
    if (host != null && failure != null) {
        val text = resources.getString(R.string.server_not_answering_host, host).withCode(failure.errorCode(), resources)
        setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))
    } else {
        setContentText(host)
    }
