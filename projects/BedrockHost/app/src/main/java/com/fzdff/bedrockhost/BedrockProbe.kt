package com.fzdff.bedrockhost

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.security.SecureRandom

/**
 * Bedrock uses RakNet over UDP. A valid Unconnected Pong is stronger evidence
 * than simply opening a UDP socket on the requested port.
 */
object BedrockProbe {
    private val magic = byteArrayOf(
        0x00, 0xff.toByte(), 0xff.toByte(), 0x00,
        0xfe.toByte(), 0xfe.toByte(), 0xfe.toByte(), 0xfe.toByte(),
        0xfd.toByte(), 0xfd.toByte(), 0xfd.toByte(), 0xfd.toByte(),
        0x12, 0x34, 0x56, 0x78
    )

    fun ping(host: String, port: Int, timeoutMs: Int = 1800): String? {
        if (port !in 1..65535) return null
        return runCatching {
            val payload = ByteBuffer.allocate(33)
            payload.put(0x01)
            payload.putLong(System.currentTimeMillis())
            payload.put(magic)
            payload.putLong(SecureRandom().nextLong())

            DatagramSocket().use { socket ->
                socket.soTimeout = timeoutMs
                val target = InetAddress.getByName(host)
                socket.send(DatagramPacket(payload.array(), payload.array().size, target, port))
                val response = ByteArray(2048)
                val packet = DatagramPacket(response, response.size)
                socket.receive(packet)
                if (packet.length >= 35 && (packet.data[0].toInt() and 0xff) == 0x1c) {
                    "RakNet Pong 已收到"
                } else {
                    null
                }
            }
        }.getOrNull()
    }
}
