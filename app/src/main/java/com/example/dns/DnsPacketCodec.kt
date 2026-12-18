package com.example.dns

import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.nio.ByteBuffer

data class DnsPacketResponse(
    val rcode: Int,
    val addresses: List<InetAddress>,
    val isSinkholed: Boolean,
)

/**
 * Minimal RFC 1035 DNS wire-format encoder/decoder for RFC 8484 DNS-over-HTTPS (application/dns-message).
 */
object DnsPacketCodec {
    const val TYPE_A = 1
    const val TYPE_AAAA = 28
    const val RCODE_NOERROR = 0
    const val RCODE_NXDOMAIN = 3

    fun buildQueryPacket(domain: String, qType: Int = TYPE_A, queryId: Int = 0): ByteArray {
        val out = ByteArrayOutputStream(64)
        // Header (12 bytes)
        out.write((queryId ushr 8) and 0xFF)
        out.write(queryId and 0xFF)
        // Flags: RD=1 (0x0100)
        out.write(0x01)
        out.write(0x00)
        // QDCOUNT = 1
        out.write(0x00)
        out.write(0x01)
        // ANCOUNT = 0, NSCOUNT = 0, ARCOUNT = 0
        repeat(6) { out.write(0x00) }

        // QNAME
        val cleanDomain = domain.trim().trimEnd('.')
        if (cleanDomain.isNotEmpty()) {
            for (label in cleanDomain.split('.')) {
                val bytes = label.toByteArray(Charsets.US_ASCII)
                val len = bytes.size.coerceAtMost(63)
                out.write(len)
                out.write(bytes, 0, len)
            }
        }
        out.write(0x00)

        // QTYPE
        out.write((qType ushr 8) and 0xFF)
        out.write(qType and 0xFF)
        // QCLASS = IN (1)
        out.write(0x00)
        out.write(0x01)

        return out.toByteArray()
    }

    fun parseResponse(data: ByteArray): DnsPacketResponse {
        if (data.size < 12) {
            return DnsPacketResponse(rcode = -1, addresses = emptyList(), isSinkholed = false)
        }
        val buffer = ByteBuffer.wrap(data)
        buffer.short // ID
        val flags = buffer.short.toInt() and 0xFFFF
        val rcode = flags and 0x0F
        val qdCount = buffer.short.toInt() and 0xFFFF
        val anCount = buffer.short.toInt() and 0xFFFF
        buffer.short // NSCOUNT
        buffer.short // ARCOUNT

        // Skip questions
        repeat(qdCount) {
            skipName(buffer)
            if (buffer.remaining() < 4) {
                return DnsPacketResponse(rcode, emptyList(), rcode == RCODE_NXDOMAIN)
            }
            buffer.short // QTYPE
            buffer.short // QCLASS
        }

        val addresses = mutableListOf<InetAddress>()
        var sinkholed = (rcode == RCODE_NXDOMAIN)

        // Parse answers
        repeat(anCount) {
            if (!buffer.hasRemaining()) return@repeat
            skipName(buffer)
            if (buffer.remaining() < 10) return@repeat
            val type = buffer.short.toInt() and 0xFFFF
            buffer.short // CLASS
            buffer.int // TTL
            val rdLength = buffer.short.toInt() and 0xFFFF
            if (buffer.remaining() < rdLength) return@repeat

            val rdata = ByteArray(rdLength)
            buffer.get(rdata)

            if (type == TYPE_A && rdLength == 4) {
                val addr = InetAddress.getByAddress(rdata)
                if (isSinkholeIp(addr)) {
                    sinkholed = true
                } else {
                    addresses.add(addr)
                }
            } else if (type == TYPE_AAAA && rdLength == 16) {
                val addr = InetAddress.getByAddress(rdata)
                if (isSinkholeIp(addr)) {
                    sinkholed = true
                } else {
                    addresses.add(addr)
                }
            }
        }

        return DnsPacketResponse(
            rcode = rcode,
            addresses = addresses,
            isSinkholed = sinkholed && addresses.isEmpty(),
        )
    }

    private fun skipName(buffer: ByteBuffer) {
        while (buffer.hasRemaining()) {
            val len = buffer.get().toInt() and 0xFF
            if (len == 0) break
            if ((len and 0xC0) == 0xC0) {
                if (buffer.hasRemaining()) buffer.get()
                break
            }
            val skip = len.coerceAtMost(buffer.remaining())
            buffer.position(buffer.position() + skip)
        }
    }

    fun isSinkholeIp(address: InetAddress): Boolean {
        val bytes = address.address
        return when (address) {
            is Inet4Address -> {
                (bytes[0] == 0.toByte() && bytes[1] == 0.toByte() && bytes[2] == 0.toByte() && bytes[3] == 0.toByte()) ||
                    (bytes[0] == 127.toByte() && bytes[1] == 0.toByte() && bytes[2] == 0.toByte() && bytes[3] == 1.toByte())
            }
            is Inet6Address -> bytes.all { it == 0.toByte() }
            else -> false
        }
    }
}
