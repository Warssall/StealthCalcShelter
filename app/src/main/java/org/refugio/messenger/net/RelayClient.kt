package org.refugio.messenger.net

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.Socket
import java.security.SecureRandom
import java.util.Base64
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory

/**
 * Cliente del protocolo RMP-RELAY v1 (protocol/SPEC.md §7).
 * Bloqueante (se ejecuta sobre Dispatchers.IO). TLS opcional; todo el
 * contenido de mensajes viaja ya cifrado de extremo a extremo.
 */
class RelayClient(
    private val host: String,
    private val port: Int,
    private val tls: Boolean,
    private val proxy: ProxyConfig? = null,
    private val socketFactory: SSLSocketFactory? = null,
) {
    data class Queue(val qid: String, val wtok: String, val rtok: String)
    data class Received(val msgid: String, val body: ByteArray)

    private lateinit var socket: Socket
    private lateinit var reader: BufferedReader
    private lateinit var writer: BufferedWriter
    val b64 = Base64.getEncoder()
    val b64d = Base64.getDecoder()

    fun connect(timeoutMs: Int = 30_000) {
        val plain = if (proxy != null) {
            Socks5.connect(proxy.host, proxy.port, host, port, timeoutMs)
        } else {
            Socket().apply {
                tcpNoDelay = true
                connect(java.net.InetSocketAddress(host, port), timeoutMs)
            }
        }
        socket = if (tls) {
            val factory = socketFactory ?: SSLContext.getDefault().socketFactory
            (factory as SSLSocketFactory).createSocket(plain, host, port, true).apply {
                soTimeout = 0
                (this as javax.net.ssl.SSLSocket).startHandshake()
            }
        } else {
            plain.apply { soTimeout = 0 }
        }
        reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
        writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8))
        val greeting = line()
        check(greeting.startsWith("OK relay/1")) { "saludo de servidor inválido: $greeting" }
    }

    val isOpen: Boolean get() = ::socket.isInitialized && socket.isConnected && !socket.isClosed

    fun close() {
        try {
            if (::socket.isInitialized) socket.close()
        } catch (e: Exception) {
        }
    }

    private fun line(): String {
        val l = reader.readLine() ?: throw java.io.EOFException("conexión cerrada")
        return l
    }

    private fun cmd(text: String): String {
        writer.write(text)
        writer.write("\n")
        writer.flush()
        val resp = line()
        if (resp.startsWith("ERR ")) {
            val parts = resp.split(" ", limit = 3)
            throw RelayException(parts.getOrElse(1) { "ERR" }, parts.getOrElse(2) { "" })
        }
        return resp
    }

    private fun cmdPayload(text: String, payload: ByteArray): String {
        writer.write(text)
        writer.write("\n")
        writer.write(b64.encodeToString(payload))
        writer.write("\n")
        writer.flush()
        val resp = line()
        if (resp.startsWith("ERR ")) {
            val parts = resp.split(" ", limit = 3)
            throw RelayException(parts.getOrElse(1) { "ERR" }, parts.getOrElse(2) { "" })
        }
        return resp
    }

    class RelayException(val code: String, detail: String) : Exception("$code: $detail")

    fun newQueue(ttlSeconds: Long = 14 * 24 * 3600): Queue {
        val r = cmd("NEWQ $ttlSeconds").split(" ")
        return Queue(r[1], r[2], r[3])
    }

    fun send(qid: String, wtok: String, body: ByteArray): String =
        cmdPayload("SEND $qid $wtok ${body.size}", body).split(" ")[1]

    fun pull(qid: String, rtok: String, max: Int = 50): List<Received> {
        val head = cmd("PULL $qid $rtok $max")
        val n = head.split(" ")[1].toInt()
        val out = ArrayList<Received>(n)
        repeat(n) {
            val parts = line().split(" ")
            out.add(Received(parts[0], b64d.decode(line())))
        }
        return out
    }

    fun del(qid: String, rtok: String, msgids: List<String>) {
        if (msgids.isEmpty()) return
        cmd("DEL $qid $rtok ${msgids.joinToString(" ")}")
    }

    fun stat(qid: String, rtok: String): Pair<Int, Long> {
        val r = cmd("STAT $qid $rtok").split(" ")
        return r[1].toInt() to r[2].toLong()
    }

    fun rotok(qid: String, rtok: String): Pair<String, String> {
        val r = cmd("ROTOK $qid $rtok").split(" ")
        return r[1] to r[2]
    }

    fun delq(qid: String, rtok: String) {
        cmd("DELQ $qid $rtok")
    }

    /** Suscripción: devuelve el hilo lector (push de mensajes). */
    fun subscribe(qid: String, rtok: String, onMessage: (Received) -> Unit): Thread {
        cmd("SUB $qid $rtok")
        val t = Thread {
            try {
                while (true) {
                    val head = line()
                    if (!head.startsWith("MSG ")) continue
                    val parts = head.split(" ")
                    onMessage(Received(parts[1], b64d.decode(line())))
                }
            } catch (e: Exception) {
                // la reconexión la gestiona ConnectionManager
            }
        }
        t.isDaemon = true
        t.start()
        return t
    }

    // -- blobs -------------------------------------------------------------

    fun bnew(ttlSeconds: Long = 14 * 24 * 3600): Pair<String, String> {
        val r = cmd("BNEW $ttlSeconds").split(" ")
        return r[1] to r[2]
    }

    fun bput(bid: String, btok: String, idx: Int, final: Boolean, data: ByteArray) {
        cmdPayload("BPUT $bid $btok $idx ${if (final) 1 else 0} ${data.size}", data)
    }

    fun bget(bid: String, btok: String, idx: Int): Pair<ByteArray, Boolean> {
        writer.write("BGET $bid $btok $idx")
        writer.write("\n")
        writer.flush()
        val head = line()
        check(head.startsWith("BCHUNK ")) { "respuesta de blob inesperada" }
        val parts = head.split(" ")
        val data = b64d.decode(line())
        return data to (parts[2] == "1")
    }

    fun bdel(bid: String, btok: String) {
        cmd("BDEL $bid $btok")
    }

    companion object {
        private val rng = SecureRandom()

        /** Identifica el endpoint de un enlace: `host:puerto[:plain]` o `onion:puerto`. */
        fun parseEndpoint(srv: String): Endpoint {
            val parts = srv.split(":")
            require(parts.size in 2..3) { "endpoint inválido: $srv" }
            val host = parts[0]
            val port = parts[1].toInt()
            val plain = parts.size == 3 && parts[2] == "plain"
            val onion = host.endsWith(".onion")
            return Endpoint(host, port, tls = !plain && !onion, onion = onion)
        }
    }
}

data class Endpoint(val host: String, val port: Int, val tls: Boolean, val onion: Boolean)
data class ProxyConfig(val host: String, val port: Int)
