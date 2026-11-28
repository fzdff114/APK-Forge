package com.fzdff.bedrockhost

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.security.SecureRandom

data class NetherNetPortResult(val tcp: Boolean, val udp: Boolean)

/**
 * Tests the two transports used by NetherNet:
 * TCP signalling and UDP ICE/STUN media on the same numeric port.
 */
object NetherNetProbe {
    fun check(host: String, port: Int, timeoutMs: Int = 1800): NetherNetPortResult {
        if (port !in 1..65535) return NetherNetPortResult(false, false)
        val address = InetAddress.getByName(host)

        val tcpOk = runCatching {
            Socket().use { socket ->
                socket.connect(java.net.InetSocketAddress(address, port), timeoutMs)
                socket.isConnected && !socket.isClosed
            }
        }.getOrDefault(false)

        val udpOk = runCatching {
            val transaction = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val request = ByteBuffer.allocate(20)
                .putShort(0x0001)             // STUN Binding Request
                .putShort(0x0000)             // no attributes
                .putInt(0x2112A442)           // STUN magic cookie
                .put(transaction)
                .array()

            DatagramSocket().use { socket ->
                socket.soTimeout = timeoutMs
                socket.send(DatagramPacket(request, request.size, address, port))
                val response = ByteArray(512)
                val packet = DatagramPacket(response, response.size)
                socket.receive(packet)
                if (packet.length < 20) return@use false
                val buffer = ByteBuffer.wrap(packet.data, packet.offset, packet.length)
                val messageType = buffer.short.toInt() and 0xffff
                val declaredLength = buffer.short.toInt() and 0xffff
                val cookie = buffer.int
                val returnedTransaction = ByteArray(12)
                buffer.get(returnedTransaction)
                messageType == 0x0101 &&
                    declaredLength <= packet.length - 20 &&
                    cookie == 0x2112A442 &&
                    transaction.contentEquals(returnedTransaction)
            }
        }.getOrDefault(false)

        return NetherNetPortResult(tcpOk, udpOk)
    }
}
