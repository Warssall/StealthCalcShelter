package org.refugio.messenger.net

import android.app.Application
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.briarproject.android.dontkillmelib.wakelock.AndroidWakeLockManagerFactory
import org.briarproject.onionwrapper.AndroidTorWrapper
import org.briarproject.onionwrapper.TorWrapper
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * Tor embebido mediante onionwrapper + binarios oficiales Tor 0.4.8.14
 * (Lyrebird para obfs4/meek_lite/snowflake). Sin apps adicionales.
 *
 * Política estricta: cuando el modo Tor está activo, el tráfico SOLO sale por
 * el SOCKS de Tor; si Tor no está CONNECTED no se realiza ninguna conexión
 * (ver [ConnectionManager]).
 */
class TorManager(private val app: Application) {

    enum class State { STOPPED, STARTING, BOOTSTRAPPING, READY, FAILED }

    fun interface Listener {
        fun onState(state: State, bootstrapPercent: Int)
    }

    companion object {
        const val SOCKS_PORT = 39050
        const val CONTROL_PORT = 39051
    }

    private val ioExecutor: Executor = Executors.newCachedThreadPool()
    private val eventExecutor: Executor = Executor { Handler(Looper.getMainLooper()).post(it) }

    @Volatile
    var state: State = State.STOPPED
        private set

    @Volatile
    var bootstrapPercent: Int = 0
        private set

    private var wrapper: AndroidTorWrapper? = null

    @Synchronized
    fun start(listener: Listener) {
        if (state == State.STARTING || state == State.READY || state == State.BOOTSTRAPPING) return
        state = State.STARTING
        listener.onState(state, 0)
        val arch = Build.SUPPORTED_ABIS.firstOrNull {
            it in setOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
        } ?: "arm64-v8a"
        val torDir = File(app.filesDir, "tor").apply { mkdirs() }
        Thread({
            try {
                val w = AndroidTorWrapper(
                    app,
                    AndroidWakeLockManagerFactory.createAndroidWakeLockManager(app),
                    ioExecutor,
                    eventExecutor,
                    arch,
                    torDir,
                    SOCKS_PORT,
                    CONTROL_PORT,
                )
                w.setObserver(object : TorWrapper.Observer {
                    override fun onState(s: TorWrapper.TorState) {
                        state = when (s) {
                            TorWrapper.TorState.CONNECTED -> State.READY
                            TorWrapper.TorState.CONNECTING -> State.BOOTSTRAPPING
                            TorWrapper.TorState.STARTED -> State.BOOTSTRAPPING
                            TorWrapper.TorState.STARTING -> State.STARTING
                            TorWrapper.TorState.DISABLED -> State.FAILED
                            TorWrapper.TorState.STOPPING -> State.STOPPED
                            TorWrapper.TorState.STOPPED -> State.STOPPED
                            TorWrapper.TorState.NOT_STARTED -> State.STOPPED
                        }
                        listener.onState(state, bootstrapPercent)
                    }

                    override fun onBootstrapPercentage(percentage: Int) {
                        bootstrapPercent = percentage
                        state = State.BOOTSTRAPPING
                        listener.onState(state, percentage)
                    }

                    override fun onHsDescriptorUpload(onion: String) {}
                    override fun onClockSkewDetected(skewSeconds: Long) {}
                })
                w.start()
                w.enableNetwork(true)
                wrapper = w
            } catch (e: Exception) {
                state = State.FAILED
                listener.onState(State.FAILED, bootstrapPercent)
            }
        }, "tor-bootstrap").start()
    }

    @Synchronized
    fun stop() {
        val w = wrapper ?: run {
            state = State.STOPPED
            return
        }
        Thread({
            try {
                w.stop()
            } catch (e: Exception) {
            }
            wrapper = null
            state = State.STOPPED
        }, "tor-stop").start()
    }

    /** Bridges en formato torrc ("Bridge obfs4 ..."). Vacío = sin bridges. */
    fun setBridges(bridges: List<String>) {
        val w = wrapper ?: return
        Thread({
            try {
                if (bridges.isEmpty()) w.disableBridges() else w.enableBridges(bridges)
            } catch (e: Exception) {
            }
        }, "tor-bridges").start()
    }

    /** Padding de conexión (mitigación de análisis de tráfico). */
    fun setConnectionPadding(enabled: Boolean) {
        val w = wrapper ?: return
        Thread({
            try {
                w.enableConnectionPadding(enabled)
            } catch (e: Exception) {
            }
        }, "tor-padding").start()
    }
}
