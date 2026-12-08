package org.refugio.messenger.net

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Gestión de las conexiones persistentes con los servidores de retransmisión.
 *
 * Tres modos (configurables):
 *  - DIRECT: TLS directo al servidor.
 *  - TOR: cliente Tor embebido; TODO el tráfico pasa por su SOCKS.
 *  - PROXY: SOCKS5 externo (Orbot u otro), con resolución DNS remota.
 *
 * Política de fallo cerrado (kill switch): en modo TOR/PROXY no se abre NUNCA
 * una conexión directa; si el proxy/Tor no está disponible, el tráfico se
 * detiene por completo (sin degradación silenciosa a conexión directa).
 */
class ConnectionManager(
    private val context: Context,
    val tor: TorManager,
    private val prefs: SharedPreferences,
) {
    companion object {
        private const val TAG = "RefugioNet"
        const val MODE_DIRECT = "direct"
        const val MODE_TOR = "tor"
        const val MODE_PROXY = "proxy"
    }

    fun interface MessageListener {
        fun onMessage(srv: String, qid: String, msgid: String, body: ByteArray)
    }

    fun interface StateListener {
        fun onConnectionState(active: Int, mode: String, detail: String)
    }

    private val subs = ConcurrentHashMap<String, RelayClient>()
    private val active = AtomicInteger(0)

    @Volatile
    var messageListener: MessageListener? = null

    @Volatile
    var stateListener: StateListener? = null

    var mode: String
        get() = prefs.getString("net_mode", MODE_DIRECT) ?: MODE_DIRECT
        set(value) {
            prefs.edit().putString("net_mode", value).apply()
        }

    var proxyHost: String
        get() = prefs.getString("proxy_host", "127.0.0.1") ?: "127.0.0.1"
        set(value) {
            prefs.edit().putString("proxy_host", value).apply()
        }

    var proxyPort: Int
        get() = prefs.getInt("proxy_port", 9050)
        set(value) {
            prefs.edit().putInt("proxy_port", value).apply()
        }

    /** ¿Puede abrirse alguna conexión bajo la política actual? */
    fun canConnect(): Boolean = when (mode) {
        MODE_TOR -> tor.state == TorManager.State.READY
        MODE_PROXY -> true // se comprobará al conectar el proxy
        else -> true
    }

    private fun proxyFor(): ProxyConfig? = when (mode) {
        MODE_TOR -> ProxyConfig("127.0.0.1", TorManager.SOCKS_PORT)
        MODE_PROXY -> ProxyConfig(proxyHost, proxyPort)
        else -> null
    }

    /**
     * Crea un cliente conectado respetando el modo y el kill switch.
     * Para endpoints .onion SIEMPRE se exige proxy (Tor integrado o externo).
     */
    fun connect(endpoint: Endpoint, timeoutMs: Int = 30_000): RelayClient {
        val proxy = proxyFor()
        if (endpoint.onion && proxy == null) {
            error("los servicios .onion requieren Tor (integrado o proxy externo)")
        }
        if (mode == MODE_TOR && tor.state != TorManager.State.READY) {
            error("Tor no está conectado: tráfico bloqueado (kill switch)")
        }
        // Nunca resolver .onion localmente: el cliente lo pasa como DOMAINNAME.
        val client = RelayClient(endpoint.host, endpoint.port, endpoint.tls, proxy)
        client.connect(timeoutMs)
        active.incrementAndGet()
        notifyState()
        return client
    }

    fun close(client: RelayClient) {
        client.close()
        active.updateAndGet { maxOf(0, it - 1) }
        notifyState()
    }

    /** Suscripción persistente con reconexión y retroceso exponencial. */
    fun subscribePersistent(srv: String, qid: String, rtok: String) {
        val key = "$srv/$qid"
        if (subs.containsKey(key)) return
        Thread({
            var backoff = 1000L
            while (!Thread.currentThread().isInterrupted) {
                try {
                    val endpoint = RelayClient.parseEndpoint(srv)
                    val client = connect(endpoint)
                    subs[key] = client
                    client.subscribe(qid, rtok) { received ->
                        messageListener?.onMessage(srv, qid, received.msgid, received.body)
                    }
                    backoff = 1000L
                    // el hilo de subscribe muere con la conexión; esperar y reconectar
                    while (subs[key] === client && client.isOpen) {
                        Thread.sleep(2000)
                    }
                    close(client)
                } catch (e: Exception) {
                    Log.i(TAG, "conexión perdida ($key): ${e.message}")
                    subs.remove(key)
                }
                try {
                    Thread.sleep(backoff)
                } catch (e: InterruptedException) {
                    return@Thread
                }
                backoff = (backoff * 2).coerceAtMost(60_000L)
            }
        }, "sub-$qid").apply { isDaemon = true; start() }
    }

    fun stopAll() {
        subs.values.forEach { close(it) }
        subs.clear()
    }

    fun activeConnections(): Int = active.get()

    fun subscribedQueues(): List<String> = subs.keys().toList()

    private fun notifyState() {
        stateListener?.onConnectionState(active.get(), mode, torStateText())
    }

    fun torStateText(): String = when (mode) {
        MODE_TOR -> "Tor: ${tor.state} (${tor.bootstrapPercent}%)"
        MODE_PROXY -> "Proxy SOCKS5: $proxyHost:$proxyPort"
        else -> "Conexión directa (TLS)"
    }
}
