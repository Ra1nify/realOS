package io.github.ra1nify.realos.mydevices

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HaRestWsClientTest {

    @Test
    fun webSocketAcceptMatchesRfc6455Vector() {
        val accept = HaRestWsClient.computeWebSocketAccept("dGhlIHNhbXBsZSBub25jZQ==")
        assertEquals("s3pPLMBiTxaQ9kYGzzhZRbK+xOo=", accept)
    }

    @Test
    fun maskedWebSocketFrameRoundTripsShortMediumAndLargePayloads() {
        val payloads = listOf(
            "hello".toByteArray(),
            ByteArray(300) { (it % 251).toByte() },
            ByteArray(70_000) { ((it * 7) and 0xFF).toByte() },
        )

        for (payload in payloads) {
            val encoded = HaRestWsClient.encodeMaskedFrame(opcode = 0x1, payload = payload)
            val decoded = HaRestWsClient.readFrame(DataInputStream(ByteArrayInputStream(encoded)))
            assertTrue(decoded.fin)
            assertEquals(0x1, decoded.opcode)
            assertArrayEquals(payload, decoded.payload)
        }
    }

    @Test(expected = IOException::class)
    fun oversizedWebSocketFrameThrowsIoException() {
        val header = byteArrayOf(
            0x81.toByte(),
            0x7F.toByte(),
            0x00, 0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, // 16 MiB
        )
        HaRestWsClient.readFrame(DataInputStream(ByteArrayInputStream(header)))
    }
}
