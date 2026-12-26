package com.vasilispngs.adblock.vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DnsCacheTest {
    private var nowSeconds = 0L
    private val cache = DnsCache(maxEntries = 2, clockNanos = { nowSeconds * 1_000_000_000L })

    @Test
    fun `rewrites transaction id and decrements TTL until expiry`() {
        val query1 = addressQuery("Example.COM").also { it[0] = 0x11; it[1] = 0x22 }
        val response = aRecordResponse(query1, ttl = 60)
        cache.put(query1, response)

        nowSeconds = 25
        val query2 = addressQuery("example.com").also { it[0] = 0x33; it[1] = 0x44 }
        val hit = cache.get(query2)

        assertNotNull(hit)
        assertEquals(0x33, hit!![0].toInt() and 0xFF)
        assertEquals(0x44, hit[1].toInt() and 0xFF)
        assertEquals(35L, u32(hit, query1.size + 6))

        nowSeconds = 60
        assertNull(cache.get(query2))
    }

    @Test
    fun `does not cache zero-TTL answers and evicts least recently used entries`() {
        val zeroQuery = addressQuery("zero.example")
        cache.put(zeroQuery, aRecordResponse(zeroQuery, ttl = 0))
        assertNull(cache.get(zeroQuery))

        val q1 = addressQuery("one.example")
        val q2 = addressQuery("two.example")
        val q3 = addressQuery("three.example")
        cache.put(q1, aRecordResponse(q1, ttl = 120))
        cache.put(q2, aRecordResponse(q2, ttl = 120))
        assertNotNull(cache.get(q1))
        cache.put(q3, aRecordResponse(q3, ttl = 120))

        assertNotNull(cache.get(q1))
        assertNull(cache.get(q2))
        assertNotNull(cache.get(q3))

        cache.clear()
        assertNull(cache.get(q1))
    }

    @Test
    fun `separates AD-flag queries and rejects AA queries, trailing bytes and MSB-set TTLs`() {
        val plain = addressQuery("dnssec.example")
        val withAd = plain.copyOf().also { it[3] = (it[3].toInt() or 0x20).toByte() }
        cache.put(plain, aRecordResponse(plain, ttl = 60))
        assertNotNull(cache.get(plain))
        assertNull(cache.get(withAd))

        val withAa = plain.copyOf().also { it[2] = (it[2].toInt() or 0x04).toByte() }
        assertNull(cache.queryKey(withAa))
        assertNull(cache.queryKey(plain + byteArrayOf(0x00)))

        val msbQuery = addressQuery("msb.example")
        cache.put(msbQuery, aRecordResponse(msbQuery, ttl = 0x8000_003C.toInt()))
        assertNull(cache.get(msbQuery))
    }

    private fun aRecordResponse(query: ByteArray, ttl: Int): ByteArray {
        val headerAndQuestion = query.copyOf().apply {
            this[2] = 0x81.toByte()
            this[3] = 0x80.toByte()
            this[7] = 1
        }
        val answer = byteArrayOf(
            0xC0.toByte(), 0x0C,
            0x00, 0x01,
            0x00, 0x01,
            (ttl ushr 24).toByte(), (ttl ushr 16).toByte(), (ttl ushr 8).toByte(), ttl.toByte(),
            0x00, 0x04,
            93, 184.toByte(), 216.toByte(), 34
        )
        return headerAndQuestion + answer
    }

    private fun u32(bytes: ByteArray, offset: Int): Long =
        ((bytes[offset].toLong() and 0xFF) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
            (bytes[offset + 3].toLong() and 0xFF)
}
