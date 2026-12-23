package org.refugio.messenger

import android.app.Application
import org.refugio.messenger.net.ConnectionManager
import org.refugio.messenger.net.TorManager
import org.refugio.messenger.repo.AppRepository
import org.refugio.messenger.security.Vault

/**
 * Punto de entrada de la aplicación. Componentes globales:
 * bóveda de claves, Tor embebido, conexiones y lógica de mensajería.
 * Sin analítica, sin telemetría, sin servicios de terceros.
 */
class RefugioApp : Application() {

    lateinit var vault: Vault
        private set
    lateinit var tor: TorManager
        private set
    lateinit var net: ConnectionManager
        private set
    lateinit var repo: AppRepository
        private set

    override fun onCreate() {
        super.onCreate()
        vault = Vault(this)
        tor = TorManager(this)
        net = ConnectionManager(this, tor, getSharedPreferences("refugio.settings", MODE_PRIVATE))
        repo = AppRepository(this, vault, net)
    }
}
