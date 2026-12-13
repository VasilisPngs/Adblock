package com.vasilispngs.adblock.vpn

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DnsPacketTest {
    private val client = byteArrayOf(10, 111, 0, 1)
    private val server = byteArrayOf(10, 111, 0, 53)
    private val clientV6 = byteArrayOf(0xFD.toByte(), 0x00, 0x01, 0x98.toByte(), 0x00, 0x18, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1)
    private val serverV6 = byteArrayOf(0xFD.toByte(), 0x00, 0x01, 0x98.toByte(), 0x00, 0x18, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0x53)
    private val message = addressQuery("example.com")

    @Test
    fun `reads the DNS message of a UDP query to port 53`() {
        val packet = udpPacket(destinationPort = 53, payload = message)

        val query = parseDnsQuery(packet, packet.size)!!

        assertEquals(4, query.version)
        assertArrayEquals(client, query.source)
        assertArrayEquals(server, query.destination)
        assertEquals(CLIENT_PORT, query.sourcePort)
        assertArrayEquals(message, query.message)
    }

    @Test
    fun `reads an IPv6 UDP DNS query to port 53`() {
        val packet = udp6Packet(destinationPort = 53, payload = message)

        val query = parseDnsQuery(packet, packet.size)!!

        assertEquals(6, query.version)
        assertArrayEquals(clientV6, query.source)
        assertArrayEquals(serverV6, query.destination)
        assertEquals(CLIENT_PORT, query.sourcePort)
        assertArrayEquals(message, query.message)
    }

    @Test
    fun `reads an IPv6 UDP DNS query after extension headers`() {
        val hopByHop = byteArrayOf(60, 0, 0, 0, 0, 0, 0, 0)
        val destinationOptions = ByteArray(16).apply {
            this[0] = 17
            this[1] = 1
        }
        val packet = udp6Packet(destinationPort = 53, payload = message, firstHeader = 0, extensions = hopByHop + destinationOptions)

        val query = parseDnsQuery(packet, packet.size)!!

        assertEquals(6, query.version)
        assertArrayEquals(clientV6, query.source)
        assertArrayEquals(serverV6, query.destination)
        assertEquals(CLIENT_PORT, query.sourcePort)
        assertArrayEquals(message, query.message)
    }

    @Test
    fun `ignores IPv6 fragments and malformed extension headers`() {
        val fragment = byteArrayOf(17, 0, 0, 1, 0, 0, 0, 1)
        val fragmented = udp6Packet(destinationPort = 53, payload = message, firstHeader = 44, extensions = fragment)
        val truncated = ByteArray(42).apply {
            this[0] = 0x60
            put16(4, 2)
            this[6] = 0
            this[40] = 17
            this[41] = 0
        }
        val tooMany = ByteArray(8 * 9).apply {
            for (i in 0 until 9) {
                this[i * 8] = if (i == 8) 17 else 0
            }
        }
        val deep = udp6Packet(destinationPort = 53, payload = message, firstHeader = 0, extensions = tooMany)

        assertNull(parseDnsQuery(fragmented, fragmented.size))
        assertNull(parseDnsQuery(truncated, truncated.size))
        assertNull(parseDnsQuery(deep, deep.size))
    }

    @Test
    fun `reads only the bytes that were read from the interface`() {
        val packet = udpPacket(destinationPort = 53, payload = message) + ByteArray(64)

        assertArrayEquals(message, parseDnsQuery(packet, packet.size - 64)!!.message)
    }

    @Test
    fun `ignores packets that are not a DNS query over UDP`() {
        assertNull(udpPacket(destinationPort = 853, payload = message).let { parseDnsQuery(it, it.size) })
        assertNull(udpPacket(destinationPort = 53, payload = message, protocol = 6).let { parseDnsQuery(it, it.size) })
        assertNull(udpPacket(destinationPort = 53, payload = ByteArray(4)).let { parseDnsQuery(it, it.size) })
    }

    @Test
    fun `ignores fragments`() {
        assertNull(udpPacket(destinationPort = 53, payload = message, fragment = 0x2000).let { parseDnsQuery(it, it.size) })
        assertNull(udpPacket(destinationPort = 53, payload = message, fragment = 0x0010).let { parseDnsQuery(it, it.size) })
    }

    @Test
    fun `ignores truncated packets and unsupported IP versions`() {
        val packet = udpPacket(destinationPort = 53, payload = message)

        assertNull(parseDnsQuery(packet.copyOf().also { it[0] = 0x70 }, packet.size))
        assertNull(parseDnsQuery(packet, packet.size - 1))
        assertNull(parseDnsQuery(packet, 19))
    }

    @Test
    fun `answers IPv4 query from the queried address to the port that asked`() {
        val packet = udpPacket(destinationPort = 53, payload = message)
        val query = parseDnsQuery(packet, packet.size)!!
        val answer = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13)

        val response = dnsResponsePacket(query, answer)

        assertEquals(0x45, response[0].toInt())
        assertEquals(response.size, response.u16(2))
        assertEquals(17, response[9].toInt())
        assertArrayEquals(server, response.copyOfRange(12, 16))
        assertArrayEquals(client, response.copyOfRange(16, 20))
        assertEquals(0xFFFF, onesComplementSum(response, 0, 20))
        assertEquals(53, response.u16(20))
        assertEquals(CLIENT_PORT, response.u16(22))
        assertEquals(8 + answer.size, response.u16(24))
        assertEquals(0xFFFF, transportSum(4, 17, server, client, response, 20, 8 + answer.size))
        assertArrayEquals(answer, response.copyOfRange(28, response.size))
    }

    @Test
    fun `answers IPv6 query with a valid non-zero UDP checksum`() {
        val packet = udp6Packet(destinationPort = 53, payload = message)
        val query = parseDnsQuery(packet, packet.size)!!
        val answer = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13)

        val response = dnsResponsePacket(query, answer)

        assertEquals(0x60, response[0].toInt() and 0xF0)
        assertEquals(8 + answer.size, response.u16(4))
        assertEquals(17, response[6].toInt())
        assertArrayEquals(serverV6, response.copyOfRange(8, 24))
        assertArrayEquals(clientV6, response.copyOfRange(24, 40))
        assertEquals(53, response.u16(40))
        assertEquals(CLIENT_PORT, response.u16(42))
        assertEquals(8 + answer.size, response.u16(44))
        assertNotEquals(0, response.u16(46))
        assertEquals(0xFFFF, transportSum(6, 17, serverV6, clientV6, response, 40, 8 + answer.size))
        assertArrayEquals(answer, response.copyOfRange(48, response.size))
    }

    @Test
    fun `truncates an oversize DNS response instead of exceeding the tunnel MTU`() {
        val query = parseDnsQuery(udpPacket(destinationPort = 53, payload = message), 28 + message.size)!!
        val oversized = ByteArray(5_000)

        val response = dnsResponsePacket(query, oversized, mtu = 1280)

        assertTrue(response.size <= 1280)
        val dns = response.copyOfRange(28, response.size)
        assertArrayEquals(message.copyOfRange(0, 2), dns.copyOfRange(0, 2))
        assertEquals(0x83, dns[2].toInt() and 0xFF)
        assertEquals(0x80, dns[3].toInt() and 0xFF)
        assertEquals(1, dns.u16(4))
        assertEquals(0, dns.u16(6))
    }

    @Test
    fun `builds TCP RST ACK for IPv4 and IPv6 SYN packets to port 53`() {
        val synV4 = tcp4SynPacket(sequence = 1000)
        val parsedV4 = parseInboundPacket(synV4, synV4.size) as InboundPacket.TcpSyn
        val rstV4 = tcpResetPacket(parsedV4)

        assertEquals(6, rstV4[9].toInt())
        assertEquals(0xFFFF, onesComplementSum(rstV4, 0, 20))
        assertEquals(53, rstV4.u16(20))
        assertEquals(CLIENT_PORT, rstV4.u16(22))
        assertEquals(1001, rstV4.s32(28))
        assertEquals(0x14, rstV4[33].toInt() and 0xFF)
        assertEquals(0xFFFF, transportSum(4, 6, server, client, rstV4, 20, 20))

        val synV6 = tcp6SynPacket(sequence = 2000)
        val parsedV6 = parseInboundPacket(synV6, synV6.size) as InboundPacket.TcpSyn
        val rstV6 = tcpResetPacket(parsedV6)

        assertEquals(6, rstV6[6].toInt())
        assertEquals(53, rstV6.u16(40))
        assertEquals(CLIENT_PORT, rstV6.u16(42))
        assertEquals(2001, rstV6.s32(48))
        assertEquals(0x14, rstV6[53].toInt() and 0xFF)
        assertEquals(0xFFFF, transportSum(6, 6, serverV6, clientV6, rstV6, 40, 20))
    }

    @Test
    fun `builds TCP RST for DoT, DoH, and established ACK packets`() {
        val dotSyn = tcp4SynPacket(sequence = 3000, destinationPort = 853)
        val dotRst = tcpResetPacket(parseInboundPacket(dotSyn, dotSyn.size) as InboundPacket.TcpSyn)
        assertEquals(853, dotRst.u16(20))
        assertEquals(0x14, dotRst[33].toInt() and 0xFF)
        assertEquals(3001, dotRst.s32(28))
        assertEquals(0xFFFF, transportSum(4, 6, server, client, dotRst, 20, 20))

        val dohAck = tcp4SynPacket(sequence = 4000, acknowledgement = 9001, destinationPort = 443, flags = 0x18)
        val dohRst = tcpResetPacket(parseInboundPacket(dohAck, dohAck.size) as InboundPacket.TcpSyn)
        assertEquals(443, dohRst.u16(20))
        assertEquals(0x04, dohRst[33].toInt() and 0xFF)
        assertEquals(9001, dohRst.s32(24))
        assertEquals(0, dohRst.s32(28))
        assertEquals(0xFFFF, transportSum(4, 6, server, client, dohRst, 20, 20))
    }

    @Test
    fun `builds ICMPv4 and ICMPv6 Port Unreachable for blocked non-53 UDP packets`() {
        val doqV4 = udpPacket(destinationPort = 853, payload = message)
        val blockedV4 = parseInboundPacket(doqV4, doqV4.size) as InboundPacket.UdpBlocked
        val icmpV4 = udpUnreachablePacket(blockedV4)
        assertEquals(1, icmpV4[9].toInt())
        assertEquals(0xFFFF, onesComplementSum(icmpV4, 0, 20))
        assertEquals(3, icmpV4[20].toInt() and 0xFF)
        assertEquals(3, icmpV4[21].toInt() and 0xFF)
        assertEquals(0xFFFF, onesComplementSum(icmpV4, 20, icmpV4.size - 20))
        assertArrayEquals(doqV4.copyOfRange(0, 28), icmpV4.copyOfRange(28, 56))

        val h3V6 = udp6Packet(destinationPort = 443, payload = message)
        val blockedV6 = parseInboundPacket(h3V6, h3V6.size) as InboundPacket.UdpBlocked
        val icmpV6 = udpUnreachablePacket(blockedV6)
        assertEquals(58, icmpV6[6].toInt())
        assertEquals(1, icmpV6[40].toInt() and 0xFF)
        assertEquals(4, icmpV6[41].toInt() and 0xFF)
        assertEquals(0xFFFF, transportSum(6, 58, serverV6, clientV6, icmpV6, 40, icmpV6.size - 40))
        assertArrayEquals(h3V6, icmpV6.copyOfRange(48, icmpV6.size))
    }

    @Test
    fun `builds a local NXDOMAIN response preserving query id and question`() {
        val query = addressQuery("_dns.resolver.arpa").also { it[0] = 0xAB.toByte(); it[1] = 0xCD.toByte() }
        val response = nxdomainResponse(query)

        assertEquals(query.size, response.size)
        assertEquals(0xAB, response[0].toInt() and 0xFF)
        assertEquals(0xCD, response[1].toInt() and 0xFF)
        assertEquals(0x81, response[2].toInt() and 0xFF)
        assertEquals(0x83, response[3].toInt() and 0xFF)
        assertEquals(1, response.u16(4))
        assertEquals(0, response.u16(6))
        assertEquals(0, response.u16(8))
        assertEquals(0, response.u16(10))
    }

    @Test
    fun `a server failure keeps the id and question of the query`() {
        val failure = serverFailure(message)

        assertEquals(message.size, failure.size)
        assertArrayEquals(message.copyOfRange(0, 2), failure.copyOfRange(0, 2))
        assertEquals(0x81, failure[2].toInt() and 0xFF)
        assertEquals(0x82, failure[3].toInt() and 0xFF)
        assertArrayEquals(message.copyOfRange(4, message.size), failure.copyOfRange(4, message.size))
    }

    @Test
    fun `an address query asks one recursive A question`() {
        val expected = byteArrayOf(0, 0, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0) +
            byteArrayOf(7) + "example".toByteArray() + byteArrayOf(3) + "com".toByteArray() + byteArrayOf(0) +
            byteArrayOf(0, 1, 0, 1)

        assertArrayEquals(expected, addressQuery("example.com"))
    }

    @Test
    fun `accepts only a response to the same query`() {
        val query = addressQuery("example.com").also { it[0] = 0x12; it[1] = 0x34 }
        val response = query.copyOf().also { it[2] = 0x81.toByte(); it[3] = 0x80.toByte() }

        assertArrayEquals(response, (dnsAnswer(query, response) as DohResult.Answer).message)
        assertEquals(DohResult.Failed, dnsAnswer(query, query))
        assertEquals(DohResult.Failed, dnsAnswer(query, response.copyOf().also { it[1] = 0x35 }))
        assertEquals(DohResult.Failed, dnsAnswer(query, response.copyOf(11)))
        assertEquals(DohResult.Failed, dnsAnswer(query, "<html>".toByteArray()))
    }

    private fun udpPacket(destinationPort: Int, payload: ByteArray, protocol: Int = 17, fragment: Int = 0): ByteArray {
        val packet = ByteArray(28 + payload.size)
        packet[0] = 0x45
        packet.put16(2, packet.size)
        packet.put16(6, fragment)
        packet[8] = 64
        packet[9] = protocol.toByte()
        client.copyInto(packet, 12)
        server.copyInto(packet, 16)
        packet.put16(20, CLIENT_PORT)
        packet.put16(22, destinationPort)
        packet.put16(24, 8 + payload.size)
        payload.copyInto(packet, 28)
        return packet
    }

    private fun udp6Packet(
        destinationPort: Int,
        payload: ByteArray,
        firstHeader: Int = 17,
        extensions: ByteArray = ByteArray(0)
    ): ByteArray {
        val udpOffset = 40 + extensions.size
        val packet = ByteArray(udpOffset + 8 + payload.size)
        packet[0] = 0x60
        packet.put16(4, extensions.size + 8 + payload.size)
        packet[6] = firstHeader.toByte()
        packet[7] = 64
        clientV6.copyInto(packet, 8)
        serverV6.copyInto(packet, 24)
        extensions.copyInto(packet, 40)
        packet.put16(udpOffset, CLIENT_PORT)
        packet.put16(udpOffset + 2, destinationPort)
        packet.put16(udpOffset + 4, 8 + payload.size)
        payload.copyInto(packet, udpOffset + 8)
        return packet
    }

    private fun tcp4SynPacket(sequence: Int, acknowledgement: Int = 0, destinationPort: Int = 53, flags: Int = 0x02): ByteArray {
        val packet = ByteArray(40)
        packet[0] = 0x45
        packet.put16(2, packet.size)
        packet[8] = 64
        packet[9] = 6
        client.copyInto(packet, 12)
        server.copyInto(packet, 16)
        packet.put16(20, CLIENT_PORT)
        packet.put16(22, destinationPort)
        packet.put32(24, sequence)
        packet.put32(28, acknowledgement)
        packet[32] = 0x50
        packet[33] = flags.toByte()
        return packet
    }

    private fun tcp6SynPacket(sequence: Int): ByteArray {
        val packet = ByteArray(60)
        packet[0] = 0x60
        packet.put16(4, 20)
        packet[6] = 6
        packet[7] = 64
        clientV6.copyInto(packet, 8)
        serverV6.copyInto(packet, 24)
        packet.put16(40, CLIENT_PORT)
        packet.put16(42, 53)
        packet.put32(44, sequence)
        packet[52] = 0x50
        packet[53] = 0x02
        return packet
    }

    private fun ByteArray.u16(offset: Int) = (this[offset].toInt() and 0xFF shl 8) or (this[offset + 1].toInt() and 0xFF)

    private fun ByteArray.s32(offset: Int) =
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

    private fun onesComplementSum(bytes: ByteArray, offset: Int, length: Int): Int {
        var sum = 0
        var i = 0
        while (i + 1 < length) {
            sum += bytes.u16(offset + i)
            i += 2
        }
        if (i < length) sum += (bytes[offset + i].toInt() and 0xFF) shl 8
        while (sum > 0xFFFF) sum = (sum and 0xFFFF) + (sum ushr 16)
        return sum
    }

    private fun transportSum(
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
        if (version == 6) {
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
        while (sum > 0xFFFF) sum = (sum and 0xFFFF) + (sum ushr 16)
        return sum
    }

    private companion object {
        const val CLIENT_PORT = 41_234
    }
}
