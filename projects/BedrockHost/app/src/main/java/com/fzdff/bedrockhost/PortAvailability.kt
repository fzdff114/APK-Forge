package com.fzdff.bedrockhost

import java.io.IOException
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.ServerSocket

/** Check both transport protocols can bind before starting the Bedrock core. */
object PortAvailability {
    fun requireAvailable(port: Int) {
        require(port in 1..65535) { "端口必须在 1–65535 之间" }

        try {
            ServerSocket().use { socket ->
                socket.reuseAddress = false
                socket.bind(InetSocketAddress("0.0.0.0", port))
            }
        } catch (error: Exception) {
            throw IOException("TCP 端口 " + port + " 已被占用或系统禁止绑定", error)
        }

        try {
            DatagramSocket(null).use { socket ->
                socket.reuseAddress = false
                socket.bind(InetSocketAddress("0.0.0.0", port))
            }
        } catch (error: Exception) {
            throw IOException("UDP 端口 " + port + " 已被占用或系统禁止绑定", error)
        }
    }
}
