package com.vasilispngs.adblock.vpn

private const val MAX_CACHE_ENTRIES = 2048
private const val MIN_TTL_SECONDS = 1L
private const val MAX_TTL_SECONDS = 3_600L
private const val NANOS_PER_SECOND = 1_000_000_000L
private const val OPT_TYPE = 41
private const val SOA_TYPE = 6
private const val RCODE_NOERROR = 0
private const val RCODE_NXDOMAIN = 3
private const val HEADER_SIZE = 12
private const val POINTER_MASK = 0xC0
private const val MIN_UDP_PAYLOAD = 512

internal class DnsCache(
    private val maxEntries: Int = MAX_CACHE_ENTRIES,
    private val clockNanos: () -> Long = System::nanoTime
) {
    internal data class Key(
        val name: String,
        val type: Int,
        val qClass: Int,
        val recursionDesired: Boolean,
        val authenticData: Boolean,
        val checkingDisabled: Boolean,
        val edns: Boolean,
        val dnssecOk: Boolean,
        val udpPayloadSize: Int = MIN_UDP_PAYLOAD
    )

    private class Entry(
        val response: ByteArray,
        val ttlOffsets: IntArray,
        val storedAtNanos: Long,
        val expiresAtNanos: Long
    )

    private val entries = object : LinkedHashMap<Key, Entry>(maxEntries, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Entry>): Boolean = size > maxEntries
    }

    fun get(query: ByteArray, key: Key? = queryKey(query)): ByteArray? {
        if (key == null) return null
        val now = clockNanos()
        val entry = synchronized(entries) {
            val found = entries[key] ?: return null
            if (now >= found.expiresAtNanos) {
                entries.remove(key)
                return null
            }
            found
        }
        val elapsed = ((now - entry.storedAtNanos).coerceAtLeast(0L) / NANOS_PER_SECOND)
        val copy = entry.response.copyOf()
        copy[0] = query[0]
        copy[1] = query[1]
        for (offset in entry.ttlOffsets) {
            val original = copy.u32(offset)
            val remaining = (original - elapsed).coerceAtLeast(MIN_TTL_SECONDS)
            copy.put32(offset, remaining)
        }
        return copy
    }

    fun put(query: ByteArray, response: ByteArray, key: Key? = queryKey(query)) {
        if (key == null) return
        val parsed = inspectResponse(response) ?: return
        val now = clockNanos()
        val ttlSeconds = parsed.ttlSeconds.coerceIn(MIN_TTL_SECONDS, MAX_TTL_SECONDS)
        val stored = response.copyOf()
        for (index in parsed.clampedOffsets.indices) {
            stored.put32(parsed.clampedOffsets[index], parsed.clampedTtls[index])
        }
        val entry = Entry(
            response = stored,
            ttlOffsets = parsed.ttlOffsets,
            storedAtNanos = now,
            expiresAtNanos = now + ttlSeconds * NANOS_PER_SECOND
        )
        synchronized(entries) {
            entries[key] = entry
        }
    }

    fun clear() {
        synchronized(entries) {
            entries.clear()
        }
    }

    fun queryKey(message: ByteArray): Key? {
        if (message.size < HEADER_SIZE) return null
        val flags = message.u16(2)
        if ((flags and 0xFE00) != 0) return null
        val qdCount = message.u16(4)
        val anCount = message.u16(6)
        val nsCount = message.u16(8)
        val arCount = message.u16(10)
        if (qdCount != 1 || anCount != 0 || nsCount != 0 || arCount > 1) return null

        val name = readQuestionName(message, HEADER_SIZE) ?: return null
        val offset = name.nextOffset
        if (offset + 4 > message.size) return null
        val qType = message.u16(offset)
        val qClass = message.u16(offset + 2)
        var cursor = offset + 4
        var dnssecOk = false
        var udpPayloadSize = MIN_UDP_PAYLOAD
        val edns = arCount == 1
        if (edns) {
            if (cursor >= message.size || message[cursor] != 0.toByte()) return null
            cursor += 1
            if (cursor + 10 != message.size) return null
            if (message.u16(cursor) != OPT_TYPE) return null
            if (message[cursor + 4] != 0.toByte() || message[cursor + 5] != 0.toByte()) return null
            udpPayloadSize = maxOf(MIN_UDP_PAYLOAD, message.u16(cursor + 2))
            val optFlags = message.u16(cursor + 6)
            val rdLength = message.u16(cursor + 8)
            if (rdLength != 0) return null
            dnssecOk = (optFlags and 0x8000) != 0
        } else if (cursor != message.size) {
            return null
        }
        return Key(
            name = name.value,
            type = qType,
            qClass = qClass,
            recursionDesired = (flags and 0x0100) != 0,
            authenticData = (flags and 0x0020) != 0,
            checkingDisabled = (flags and 0x0010) != 0,
            edns = edns,
            dnssecOk = dnssecOk,
            udpPayloadSize = udpPayloadSize
        )
    }

    private class ParsedResponse(
        val ttlSeconds: Long,
        val ttlOffsets: IntArray,
        val clampedOffsets: IntArray,
        val clampedTtls: LongArray
    )

    private fun inspectResponse(message: ByteArray): ParsedResponse? {
        if (message.size < HEADER_SIZE) return null
        val flags = message.u16(2)
        val qr = (flags and 0x8000) != 0
        val tc = (flags and 0x0200) != 0
        val rcode = flags and 0x000F
        if (!qr || tc || (rcode != RCODE_NOERROR && rcode != RCODE_NXDOMAIN)) return null

        val qdCount = message.u16(4)
        val anCount = message.u16(6)
        val nsCount = message.u16(8)
        val arCount = message.u16(10)
        var cursor = HEADER_SIZE
        repeat(qdCount) {
            cursor = skipName(message, cursor) ?: return null
            if (cursor + 4 > message.size) return null
            cursor += 4
        }

        val offsets = ArrayList<Int>(anCount + nsCount + arCount)
        val clampedOffsets = ArrayList<Int>(1)
        val clampedTtls = ArrayList<Long>(1)
        var minTtl = Long.MAX_VALUE
        val totalRrs = anCount + nsCount + arCount
        for (index in 0 until totalRrs) {
            cursor = skipName(message, cursor) ?: return null
            if (cursor + 10 > message.size) return null
            val type = message.u16(cursor)
            val ttlOffset = cursor + 4
            val rawTtl = message.u32(ttlOffset)
            val ttl = if (rawTtl > Int.MAX_VALUE) 0L else rawTtl
            val rdLength = message.u16(cursor + 8)
            val rdataStart = cursor + 10
            if (rdataStart + rdLength > message.size) return null
            if (type == OPT_TYPE) {
                if ((message[ttlOffset].toInt() and 0xFF) != 0) return null
            } else {
                offsets += ttlOffset
                var effectiveTtl = ttl
                if (type == SOA_TYPE && (rcode == RCODE_NXDOMAIN || anCount == 0)) {
                    soaMinimum(message, rdataStart, rdataStart + rdLength)?.let { minimum ->
                        if (minimum < effectiveTtl) {
                            effectiveTtl = minimum
                            clampedOffsets += ttlOffset
                            clampedTtls += minimum
                        }
                    }
                }
                if (effectiveTtl < minTtl) minTtl = effectiveTtl
            }
            cursor = rdataStart + rdLength
        }
        if (offsets.isEmpty() || minTtl == 0L || minTtl == Long.MAX_VALUE) return null
        return ParsedResponse(minTtl, offsets.toIntArray(), clampedOffsets.toIntArray(), clampedTtls.toLongArray())
    }

    private fun soaMinimum(message: ByteArray, start: Int, end: Int): Long? {
        val afterMname = skipName(message, start) ?: return null
        val afterRname = skipName(message, afterMname) ?: return null
        if (afterRname + 20 > end) return null
        val raw = message.u32(afterRname + 16)
        return if (raw > Int.MAX_VALUE) 0L else raw
    }

    private class ParsedName(val value: String, val nextOffset: Int)

    private fun readQuestionName(message: ByteArray, start: Int): ParsedName? {
        var cursor = start
        val builder = StringBuilder()
        while (cursor < message.size) {
            val length = message[cursor].toInt() and 0xFF
            if (length == 0) return ParsedName(builder.toString(), cursor + 1)
            if ((length and POINTER_MASK) != 0 || cursor + 1 + length > message.size) return null
            if (builder.isNotEmpty()) builder.append('.')
            for (i in 1..length) {
                val ch = message[cursor + i].toInt() and 0xFF
                builder.append(if (ch in 'A'.code..'Z'.code) (ch + 32).toChar() else ch.toChar())
            }
            cursor += 1 + length
        }
        return null
    }

    private fun skipName(message: ByteArray, start: Int): Int? {
        var cursor = start
        while (cursor < message.size) {
            val length = message[cursor].toInt() and 0xFF
            when {
                length == 0 -> return cursor + 1
                (length and POINTER_MASK) == POINTER_MASK -> return if (cursor + 2 <= message.size) cursor + 2 else null
                (length and POINTER_MASK) != 0 -> return null
                cursor + 1 + length > message.size -> return null
                else -> cursor += 1 + length
            }
        }
        return null
    }

    private fun ByteArray.u16(offset: Int): Int =
        ((this[offset].toInt() and 0xFF) shl 8) or (this[offset + 1].toInt() and 0xFF)

    private fun ByteArray.u32(offset: Int): Long =
        ((this[offset].toLong() and 0xFF) shl 24) or
            ((this[offset + 1].toLong() and 0xFF) shl 16) or
            ((this[offset + 2].toLong() and 0xFF) shl 8) or
            (this[offset + 3].toLong() and 0xFF)

    private fun ByteArray.put32(offset: Int, value: Long) {
        this[offset] = (value ushr 24).toByte()
        this[offset + 1] = (value ushr 16).toByte()
        this[offset + 2] = (value ushr 8).toByte()
        this[offset + 3] = value.toByte()
    }
}
