package com.example

import com.example.dns.AdDomainFilter
import com.example.dns.DnsPacketCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdGuardDnsUnitTest {

    @Test
    fun buildQueryPacket_encodesDomainLabelsCorrectly() {
        val packet = DnsPacketCodec.buildQueryPacket("www.nhk.or.jp", DnsPacketCodec.TYPE_A, queryId = 0x1234)
        assertEquals(0x12.toByte(), packet[0])
        assertEquals(0x34.toByte(), packet[1])
        // Question starts at byte 12: length 3 ("www")
        assertEquals(3.toByte(), packet[12])
        assertEquals('w'.code.toByte(), packet[13])
    }

    @Test
    fun parseResponse_detectsZeroIpSinkholeAsBlocked() {
        // Minimal DNS response: ID=0, Flags=0x8180, QD=1, AN=1, NS=0, AR=0, Q="a.com" A IN, Ans=ptr 0xC00C A IN TTL=60 len=4 0.0.0.0
        val response = byteArrayOf(
            0x00, 0x00,
            0x81.toByte(), 0x80.toByte(),
            0x00, 0x01,
            0x00, 0x01,
            0x00, 0x00,
            0x00, 0x00,
            0x01, 'a'.code.toByte(), 0x03, 'c'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(), 0x00,
            0x00, 0x01, 0x00, 0x01,
            0xC0.toByte(), 0x0C,
            0x00, 0x01,
            0x00, 0x01,
            0x00, 0x00, 0x00, 0x3C,
            0x00, 0x04,
            0x00, 0x00, 0x00, 0x00,
        )
        val parsed = DnsPacketCodec.parseResponse(response)
        assertTrue(parsed.isSinkholed)
        assertTrue(parsed.addresses.isEmpty())
    }

    @Test
    fun parseResponse_acceptsValidPublicIp() {
        val response = byteArrayOf(
            0x00, 0x00,
            0x81.toByte(), 0x80.toByte(),
            0x00, 0x01,
            0x00, 0x01,
            0x00, 0x00,
            0x00, 0x00,
            0x01, 'a'.code.toByte(), 0x03, 'c'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(), 0x00,
            0x00, 0x01, 0x00, 0x01,
            0xC0.toByte(), 0x0C,
            0x00, 0x01,
            0x00, 0x01,
            0x00, 0x00, 0x00, 0x3C,
            0x00, 0x04,
            93.toByte(), 184.toByte(), 216.toByte(), 34.toByte(),
        )
        val parsed = DnsPacketCodec.parseResponse(response)
        assertFalse(parsed.isSinkholed)
        assertEquals("93.184.216.34", parsed.addresses.first().hostAddress)
    }

    @Test
    fun adDomainFilter_catchesAdNetworksAndPrHeadlines() {
        assertTrue(AdDomainFilter.isKnownAdHost("pagead2.googlesyndication.com"))
        assertTrue(AdDomainFilter.isKnownAdHost("ad.doubleclick.net"))
        assertTrue(AdDomainFilter.isKnownAdHost("yads.yahoo.co.jp"))
        assertFalse(AdDomainFilter.isKnownAdHost("www.nhk.or.jp"))

        assertTrue(AdDomainFilter.isPromotionalHeadline("【PR】最新ガジェット特集"))
        assertTrue(AdDomainFilter.isPromotionalHeadline("PR: お得なキャンペーン"))
        assertFalse(AdDomainFilter.isPromotionalHeadline("次世代AI半導体の開発が加速"))
    }
}
