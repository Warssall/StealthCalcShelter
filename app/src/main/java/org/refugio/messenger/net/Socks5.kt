package org.refugio.messenger.net

import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Cliente SOCKS5 (RFC 1928) mínimo.
 *
 * IMPORTANTE para la privacidad: el destino se envía como DOMAINNAME al proxy
 * (resolución DNS remota), de modo que NUNCA se resuelve el nombre localmente
 * (sin fugas DNS). Compatible con Orbot y con el SOCKS de Tor integrado.
 */
object Socks5 {

    fun connect(
        proxyHost: String,
        proxyPort: Int,
        targetHost: String,
        targetPort: Int,
        timeoutMs: Int = 30_000,
    ): Socket {
        val socket = Socket()
        socket.tcpNoDelay = true
        socket.connect(InetSocketAddress(proxyHost, proxyPort), timeoutMs)
        socket.soTimeout = timeoutMs
        val out = DataOutputStream(socket.getOutputStream())
        val input = DataInputStream(socket.getInputStream())

        // saludo: versión 5, 1 método (sin autenticación)
        out.write(byteArrayOf(0x05, 0x01, 0x00))
        out.flush()
        val reply = ByteArray(2)
        input.readFully(reply)
        require(reply[0] == 0x05.toByte() && reply[1] == 0x00.toByte()) { "proxy SOCKS5 sin método aceptable" }

        // CONNECT con ATYP=DOMAINNAME (resolución remota: sin fugas DNS)
        val hostBytes = targetHost.toByteArray(Charsets.US_ASCII)
        require(hostBytes.size in 1..255) { "nombre de destino inválido" }
        val request = ByteArray(7 + hostBytes.size)
        request[0] = 0x05
        request[1] = 0x01 // CONNECT
        request[2] = 0x00
        request[3] = 0x03 // DOMAINNAME
        request[4] = hostBytes.size.toByte()
        System.arraycopy(hostBytes, 0, request, 5, hostBytes.size)
        request[5 + hostBytes.size] = (targetPort shr 8).toByte()
        request[6 + hostBytes.size] = (targetPort and 0xFF).toByte()
        out.write(request)
        out.flush()

        val head = ByteArray(4)
        input.readFully(head)
        require(head[0] == 0x05.toByte()) { "respuesta SOCKS5 inválida" }
        if (head[1] != 0x00.toByte()) {
            socket.close()
            error("CONNECT SOCKS5 rechazado (código ${head[1]})")
        }
        // consumir la dirección de respuesta
        when (head[3]) {
            0x01.toByte() -> input.readFully(ByteArray(4 + 2))
            0x03.toByte() -> {
                val len = input.readUnsignedByte()
                input.readFully(ByteArray(len + 2))
            }
            0x04.toByte() -> input.readFully(ByteArray(16 + 2))
            else -> error("ATYP de respuesta no soportado")
        }
        socket.soTimeout = 0
        return socket
    }
}
