package com.vasilispngs.adblock.vpn

private const val IPV4 = 4
private const val IPV6 = 6
private const val ICMPV4 = 1
private const val TCP = 6
private const val UDP = 17
private const val ICMPV6 = 58
private const val IPV6_HOP_BY_HOP = 0
private const val IPV6_ROUTING = 43
private const val IPV6_DESTINATION_OPTIONS = 60
private const val IPV6_MAX_EXTENSION_HEADERS = 8
private const val DNS_PORT = 53
private const val IPV4_HEADER = 20
private const val IPV6_HEADER = 40
private const val UDP_HEADER = 8
private const val TCP_HEADER = 20
private const val ICMP_HEADER = 8
private const val ICMPV4_DEST_UNREACHABLE = 3
private const val ICMPV4_PORT_UNREACHABLE = 3
private const val ICMPV6_DEST_UNREACHABLE = 1
private const val ICMPV6_PORT_UNREACHABLE = 4
private const val IPV6_ICMP_MAX_QUOTE = 512
private const val DNS_HEADER = 12
private const val TTL = 64
private const val FRAGMENT_MASK = 0x3FFF
private const val TCP_SYN = 0x02
private const val TCP_RST = 0x04
private const val TCP_ACK = 0x10
private const val TCP_RST_ACK = 0x14
private const val TYPE_A = 1
private const val CLASS_IN = 1
private const val RECURSION_DESIRED = 0x0100
internal const val TUNNEL_MTU = 4096
internal const val MAX_DNS_LABEL = 63
internal const val MAX_DNS_NAME = 255
internal const val MAX_DNS_MESSAGE = 0xFFFF - IPV4_HEADER - UDP_HEADER

internal sealed interface InboundPacket {
    class UdpDns(val query: DnsQuery) : InboundPacket
    class TcpSyn(
        val version: Int,
        val source: ByteArray,
        val destination: ByteArray,
        val sourcePort: Int,
        val destinationPort: Int,
        val sequence: Int,
        val acknowledgement: Int = 0,
        val hasAck: Boolean = false
    ) : InboundPacket
    class UdpBlocked(
        val version: Int,
        val source: ByteArray,
        val destination: ByteArray,
        val originalPacket: ByteArray
    ) : InboundPacket
}

internal class DnsQuery(
    val version: Int,
    val source: ByteArray,
    val destination: ByteArray,
    val sourcePort: Int,
    val message: ByteArray
)

internal fun parseDnsQuery(packet: ByteArray, length: Int): DnsQuery? =
    (parseInboundPacket(packet, length) as? InboundPacket.UdpDns)?.query

internal fun parseInboundPacket(packet: ByteArray, length: Int): InboundPacket? {
    if (length < IPV4_HEADER) return null
    return when (packet[0].toInt() ushr 4) {
        IPV4 -> parseIpv4(packet, length)
        IPV6 -> parseIpv6(packet, length)
        else -> null
    }
}

private fun parseIpv4(packet: ByteArray, length: Int): InboundPacket? {
    val headerLength = (packet[0].toInt() and 0x0F) * 4
    val totalLength = packet.u16(2)
    if (headerLength < IPV4_HEADER || totalLength > length || totalLength < headerLength) return null
    if (packet.u16(6) and FRAGMENT_MASK != 0) return null
    val protocol = packet[9].toInt() and 0xFF
    val source = packet.copyOfRange(12, 16)
    val destination = packet.copyOfRange(16, 20)
    return parseTransport(IPV4, protocol, source, destination, packet, headerLength, totalLength - headerLength, totalLength)
}

private fun parseIpv6(packet: ByteArray, length: Int): InboundPacket? {
    if (length < IPV6_HEADER) return null
    val payloadLength = packet.u16(4)
    val end = IPV6_HEADER + payloadLength
    if (end > length) return null
    var protocol = packet[6].toInt() and 0xFF
    var offset = IPV6_HEADER
    var extensions = 0
    while (protocol == IPV6_HOP_BY_HOP || protocol == IPV6_ROUTING || protocol == IPV6_DESTINATION_OPTIONS) {
        if (extensions++ >= IPV6_MAX_EXTENSION_HEADERS || offset + 2 > end) return null
        val next = packet[offset].toInt() and 0xFF
        val extLength = ((packet[offset + 1].toInt() and 0xFF) + 1) * 8
        if (offset + extLength > end) return null
        protocol = next
        offset += extLength
    }
    val source = packet.copyOfRange(8, 24)
    val destination = packet.copyOfRange(24, 40)
    return parseTransport(IPV6, protocol, source, destination, packet, offset, end - offset, end)
}

private fun parseTransport(
    version: Int,
    protocol: Int,
    source: ByteArray,
    destination: ByteArray,
    packet: ByteArray,
    offset: Int,
    payloadLength: Int,
    packetEnd: Int
): InboundPacket? = when (protocol) {
    UDP -> {
        if (payloadLength < UDP_HEADER) return null
        val destinationPort = packet.u16(offset + 2)
        val udpLength = packet.u16(offset + 4)
        if (udpLength < UDP_HEADER || udpLength > payloadLength) return null
        if (destinationPort == DNS_PORT) {
            if (udpLength < UDP_HEADER + DNS_HEADER) return null
            InboundPacket.UdpDns(
                DnsQuery(
                    version = version,
                    source = source,
                    destination = destination,
                    sourcePort = packet.u16(offset),
                    message = packet.copyOfRange(offset + UDP_HEADER, offset + udpLength)
                )
            )
        } else {
            InboundPacket.UdpBlocked(
                version = version,
                source = source,
                destination = destination,
                originalPacket = packet.copyOfRange(0, packetEnd)
            )
        }
    }
    TCP -> {
        if (payloadLength < TCP_HEADER) return null
        val flags = packet[offset + 13].toInt() and 0xFF
        if ((flags and TCP_RST) != 0) return null
        val hasAck = (flags and TCP_ACK) != 0
        if (!hasAck && (flags and TCP_SYN) == 0) return null
        InboundPacket.TcpSyn(
            version = version,
            source = source,
            destination = destination,
            sourcePort = packet.u16(offset),
            destinationPort = packet.u16(offset + 2),
            sequence = packet.s32(offset + 4),
            acknowledgement = packet.s32(offset + 8),
            hasAck = hasAck
        )
    }
    else -> null
}

internal fun dnsResponsePacket(query: DnsQuery, message: ByteArray, mtu: Int = TUNNEL_MTU): ByteArray {
    val ipHeader = if (query.version == IPV6) IPV6_HEADER else IPV4_HEADER
    val maxPayload = (mtu - ipHeader - UDP_HEADER).coerceAtLeast(DNS_HEADER)
    val payload = if (message.size > maxPayload) truncatedResponse(query.message, maxPayload) else message
    val udpLength = UDP_HEADER + payload.size
    val packet = ByteArray(ipHeader + udpLength)
    writeIpHeader(packet, query.version, UDP, query.destination, query.source, udpLength)
    packet.put16(ipHeader, DNS_PORT)
    packet.put16(ipHeader + 2, query.sourcePort)
    packet.put16(ipHeader + 4, udpLength)
    payload.copyInto(packet, ipHeader + UDP_HEADER)
    val checksum = transportChecksum(query.version, UDP, query.destination, query.source, packet, ipHeader, udpLength)
    packet.put16(ipHeader + 6, if (checksum == 0) 0xFFFF else checksum)
    return packet
}

internal fun tcpResetPacket(syn: InboundPacket.TcpSyn): ByteArray {
    val ipHeader = if (syn.version == IPV6) IPV6_HEADER else IPV4_HEADER
    val packet = ByteArray(ipHeader + TCP_HEADER)
    writeIpHeader(packet, syn.version, TCP, syn.destination, syn.source, TCP_HEADER)
    packet.put16(ipHeader, syn.destinationPort)
    packet.put16(ipHeader + 2, syn.sourcePort)
    if (syn.hasAck) {
        packet.put32(ipHeader + 4, syn.acknowledgement)
        packet.put32(ipHeader + 8, 0)
        packet[ipHeader + 13] = TCP_RST.toByte()
    } else {
        packet.put32(ipHeader + 4, 0)
        packet.put32(ipHeader + 8, syn.sequence + 1)
        packet[ipHeader + 13] = TCP_RST_ACK.toByte()
    }
    packet[ipHeader + 12] = ((TCP_HEADER / 4) shl 4).toByte()
    packet.put16(ipHeader + 14, 0)
    val checksum = transportChecksum(syn.version, TCP, syn.destination, syn.source, packet, ipHeader, TCP_HEADER)
    packet.put16(ipHeader + 16, checksum)
    return packet
}

internal fun udpUnreachablePacket(blocked: InboundPacket.UdpBlocked): ByteArray {
    if (blocked.version == IPV6) {
        val quoted = minOf(blocked.originalPacket.size, IPV6_ICMP_MAX_QUOTE)
        val icmpLength = ICMP_HEADER + quoted
        val packet = ByteArray(IPV6_HEADER + icmpLength)
        writeIpHeader(packet, IPV6, ICMPV6, blocked.destination, blocked.source, icmpLength)
        packet[IPV6_HEADER] = ICMPV6_DEST_UNREACHABLE.toByte()
        packet[IPV6_HEADER + 1] = ICMPV6_PORT_UNREACHABLE.toByte()
        blocked.originalPacket.copyInto(packet, IPV6_HEADER + ICMP_HEADER, 0, quoted)
        val checksum = transportChecksum(IPV6, ICMPV6, blocked.destination, blocked.source, packet, IPV6_HEADER, icmpLength)
        packet.put16(IPV6_HEADER + 2, checksum)
        return packet
    }
    val origHeader = (blocked.originalPacket[0].toInt() and 0x0F) * 4
    val quoted = minOf(blocked.originalPacket.size, origHeader + UDP_HEADER)
    val icmpLength = ICMP_HEADER + quoted
    val packet = ByteArray(IPV4_HEADER + icmpLength)
    writeIpHeader(packet, IPV4, ICMPV4, blocked.destination, blocked.source, icmpLength)
    packet[IPV4_HEADER] = ICMPV4_DEST_UNREACHABLE.toByte()
    packet[IPV4_HEADER + 1] = ICMPV4_PORT_UNREACHABLE.toByte()
    blocked.originalPacket.copyInto(packet, IPV4_HEADER + ICMP_HEADER, 0, quoted)
    packet.put16(IPV4_HEADER + 2, icmpChecksum(packet, IPV4_HEADER, icmpLength))
    return packet
}

internal fun serverFailure(query: ByteArray): ByteArray = query.copyOf().apply {
    this[2] = (0x80 or (this[2].toInt() and 0x79)).toByte()
    this[3] = 0x82.toByte()
}

internal fun nxdomainResponse(query: ByteArray): ByteArray {
    val size = questionEnd(query) ?: DNS_HEADER
    val response = ByteArray(size)
    query.copyInto(response, endIndex = size)
    response[2] = (0x80 or (query[2].toInt() and 0x79)).toByte()
    response[3] = 0x83.toByte()
    if (size == DNS_HEADER) response.put16(4, 0)
    response.put16(6, 0)
    response.put16(8, 0)
    response.put16(10, 0)
    return response
}

internal fun truncatedResponse(query: ByteArray, maxPayload: Int): ByteArray {
    val questionEnd = questionEnd(query)
    val keepQuestion = questionEnd != null && questionEnd <= maxPayload
    val size = if (keepQuestion) questionEnd else DNS_HEADER
    val response = ByteArray(size)
    query.copyInto(response, endIndex = size)
    response[2] = (0x82 or (query[2].toInt() and 0x79)).toByte()
    response[3] = 0x80.toByte()
    if (!keepQuestion) response.put16(4, 0)
    response.put16(6, 0)
    response.put16(8, 0)
    response.put16(10, 0)
    return response
}

internal fun addressQuery(name: String): ByteArray {
    val labels = name.trimEnd('.').split('.').map(String::toByteArray)
    require(labels.all { it.size in 1..MAX_DNS_LABEL } && labels.sumOf { it.size + 1 } + 1 <= MAX_DNS_NAME)
    val question = labels.fold(byteArrayOf()) { bytes, label -> bytes + label.size.toByte() + label }
    return ByteArray(DNS_HEADER).apply {
        put16(2, RECURSION_DESIRED)
        put16(4, 1)
    } + question + byteArrayOf(0, 0, TYPE_A.toByte(), 0, CLASS_IN.toByte())
}

private fun questionEnd(query: ByteArray): Int? {
    if (query.size < DNS_HEADER) return null
    val qdCount = query.u16(4)
    var cursor = DNS_HEADER
    repeat(qdCount) {
        while (cursor < query.size) {
            val len = query[cursor].toInt() and 0xFF
            if (len == 0) {
                cursor++
                break
            }
            if ((len and 0xC0) != 0 || cursor + 1 + len >= query.size) return null
            cursor += 1 + len
        }
        if (cursor + 4 > query.size) return null
        cursor += 4
    }
    return cursor
}

private fun writeIpHeader(
    packet: ByteArray,
    version: Int,
    protocol: Int,
    source: ByteArray,
    destination: ByteArray,
    payloadLength: Int
) {
    if (version == IPV6) {
        packet[0] = (IPV6 shl 4).toByte()
        packet.put16(4, payloadLength)
        packet[6] = protocol.toByte()
        packet[7] = TTL.toByte()
        source.copyInto(packet, 8)
        destination.copyInto(packet, 24)
    } else {
        packet[0] = (IPV4 shl 4 or IPV4_HEADER / 4).toByte()
        packet.put16(2, IPV4_HEADER + payloadLength)
        packet[8] = TTL.toByte()
        packet[9] = protocol.toByte()
        source.copyInto(packet, 12)
        destination.copyInto(packet, 16)
        packet.put16(10, headerChecksum(packet))
    }
}

private fun headerChecksum(packet: ByteArray): Int {
    var sum = 0
    for (offset in 0 until IPV4_HEADER step 2) sum += packet.u16(offset)
    return foldChecksum(sum)
}

private fun icmpChecksum(packet: ByteArray, offset: Int, length: Int): Int {
    var sum = 0
    var i = 0
    while (i + 1 < length) {
        sum += packet.u16(offset + i)
        i += 2
    }
    if (i < length) sum += (packet[offset + i].toInt() and 0xFF) shl 8
    return foldChecksum(sum)
}

private fun transportChecksum(
    version: Int,
    protocol: Int,
    source: ByteArray,
    destination: ByteArray,
    packet: ByteArray,
    offset: Int,
    length: Int
): Int {
    var sum = 0
    for (i in source.indices step 2) sum += source.u16(i)
    for (i in destination.indices step 2) sum += destination.u16(i)
    sum += protocol
    if (version == IPV6) {
        sum += (length ushr 16) and 0xFFFF
        sum += length and 0xFFFF
    } else {
        sum += length
    }
    var i = 0
    while (i + 1 < length) {
        sum += packet.u16(offset + i)
        i += 2
    }
    if (i < length) sum += (packet[offset + i].toInt() and 0xFF) shl 8
    return foldChecksum(sum)
}

private fun foldChecksum(initial: Int): Int {
    var sum = initial
    while (sum > 0xFFFF) sum = (sum and 0xFFFF) + (sum ushr 16)
    return sum.inv() and 0xFFFF
}

private fun ByteArray.u16(offset: Int): Int =
    ((this[offset].toInt() and 0xFF) shl 8) or (this[offset + 1].toInt() and 0xFF)

private fun ByteArray.s32(offset: Int): Int =
    ((this[offset].toInt() and 0xFF) shl 24) or
        ((this[offset + 1].toInt() and 0xFF) shl 16) or
        ((this[offset + 2].toInt() and 0xFF) shl 8) or
        (this[offset + 3].toInt() and 0xFF)

private fun ByteArray.put16(offset: Int, value: Int) {
    this[offset] = (value ushr 8).toByte()
    this[offset + 1] = value.toByte()
}

private fun ByteArray.put32(offset: Int, value: Int) {
    this[offset] = (value ushr 24).toByte()
    this[offset + 1] = (value ushr 16).toByte()
    this[offset + 2] = (value ushr 8).toByte()
    this[offset + 3] = value.toByte()
}
