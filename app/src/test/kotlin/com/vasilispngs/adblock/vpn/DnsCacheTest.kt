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

    @Test
    fun `validates EDNS version and extended RCODE, separates UDP payload size, and clamps negative SOA TTL`() {
        assertNull(cache.queryKey(ednsQuery("ver.example", version = 1)))
        assertNull(cache.queryKey(ednsQuery("ext.example", extRcode = 1)))

        val large = ednsQuery("edns.example", udpSize = 1232)
        val small = ednsQuery("edns.example", udpSize = 512)
        cache.put(large, aRecordResponse(addressQuery("edns.example"), ttl = 60))
        assertNotNull(cache.get(large))
        assertNull(cache.get(small))

        val badversQuery = addressQuery("badvers.example")
        val badversResponse = aRecordResponse(badversQuery, ttl = 60).apply {
            this[11] = 1
        } + optRecord(udpSize = 1232, extRcode = 1, version = 0)
        cache.put(badversQuery, badversResponse)
        assertNull(cache.get(badversQuery))

        val nxQuery = addressQuery("missing.example")
        cache.put(nxQuery, nxdomainSoaResponse(nxQuery, soaTtl = 300, soaMinimum = 45))
        val firstHit = cache.get(nxQuery)
        assertNotNull(firstHit)
        assertEquals(45L, u32(firstHit!!, nxQuery.size + 6))

        nowSeconds = 20
        val secondHit = cache.get(nxQuery)
        assertNotNull(secondHit)
        assertEquals(25L, u32(secondHit!!, nxQuery.size + 6))

        nowSeconds = 45
        assertNull(cache.get(nxQuery))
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

    private fun ednsQuery(name: String, udpSize: Int = 1232, extRcode: Int = 0, version: Int = 0): ByteArray {
        val base = addressQuery(name).apply {
            this[11] = 1
        }
        return base + optRecord(udpSize = udpSize, extRcode = extRcode, version = version)
    }

    private fun optRecord(udpSize: Int, extRcode: Int, version: Int): ByteArray = byteArrayOf(
        0x00,
        0x00, 0x29,
        (udpSize ushr 8).toByte(), udpSize.toByte(),
        extRcode.toByte(),
        version.toByte(),
        0x00, 0x00,
        0x00, 0x00
    )

    private fun nxdomainSoaResponse(query: ByteArray, soaTtl: Int, soaMinimum: Int): ByteArray {
        val headerAndQuestion = query.copyOf().apply {
            this[2] = 0x81.toByte()
            this[3] = 0x83.toByte()
            this[9] = 1
        }
        val soa = byteArrayOf(
            0xC0.toByte(), 0x0C,
            0x00, 0x06,
            0x00, 0x01,
            (soaTtl ushr 24).toByte(), (soaTtl ushr 16).toByte(), (soaTtl ushr 8).toByte(), soaTtl.toByte(),
            0x00, 0x16,
            0x00,
            0x00,
            0x00, 0x00, 0x00, 0x01,
            0x00, 0x00, 0x00, 0x01,
            0x00, 0x00, 0x00, 0x01,
            0x00, 0x00, 0x00, 0x01,
            (soaMinimum ushr 24).toByte(), (soaMinimum ushr 16).toByte(), (soaMinimum ushr 8).toByte(), soaMinimum.toByte()
        )
        return headerAndQuestion + soa
    }

    private fun u32(bytes: ByteArray, offset: Int): Long =
        ((bytes[offset].toLong() and 0xFF) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
            (bytes[offset + 3].toLong() and 0xFF)
}
