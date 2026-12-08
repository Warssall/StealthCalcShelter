package org.refugio.messenger.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import org.refugio.messenger.RefugioApp
import org.refugio.messenger.R

/**
 * Panel de privacidad: estado REAL de cada garantía (cifrado, biometría,
 * Tor, servidores, conexiones, permisos y verificación de contactos).
 * Todos los valores proceden del estado interno de la aplicación.
 */
class PrivacyPanelFragment : Fragment() {

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?,
                              savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.fragment_privacy, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val app = requireActivity().application as RefugioApp
        Thread {
            val sb = StringBuilder()

            sb.append(getString(R.string.priv_e2e)).append(": ")
            sb.append(if (runCatching { app.repo.store.getIdentityKeyPair() }.isSuccess)
                getString(R.string.priv_active_libsignal) else "—").append('\n')

            sb.append(getString(R.string.priv_local_crypto)).append(": ")
            sb.append(if (app.vault.isUnlocked) getString(R.string.priv_db_open)
            else getString(R.string.priv_db_closed)).append('\n')

            sb.append(getString(R.string.priv_biometric)).append(": ")
            sb.append(if (app.vault.hasBiometric()) getString(R.string.priv_enabled)
            else getString(R.string.priv_disabled)).append('\n')

            sb.append(getString(R.string.priv_tor)).append(": ")
            sb.append(app.net.torStateText()).append('\n')

            sb.append(getString(R.string.priv_servers)).append(":\n")
            app.repo.db().query("SELECT srv, qid FROM queues WHERE role='recv'", arrayOf()).use { c ->
                while (c.moveToNext()) {
                    sb.append("  • ").append(c.getString(0)).append(" / cola ")
                        .append(c.getString(1).take(8)).append("…\n")
                }
            }

            sb.append(getString(R.string.priv_connections)).append(": ")
            sb.append(app.net.activeConnections()).append('\n')

            sb.append(getString(R.string.priv_permissions)).append(":\n")
            val ctx = requireContext()
            listOf(Manifest.permission.INTERNET to "INTERNET",
                Manifest.permission.POST_NOTIFICATIONS to "POST_NOTIFICATIONS",
                Manifest.permission.CAMERA to "CAMERA").forEach { (perm, label) ->
                val granted = ContextCompat.checkSelfPermission(ctx, perm) ==
                    PackageManager.PERMISSION_GRANTED
                sb.append("  • ").append(label).append(": ")
                    .append(if (granted) "concedido" else "no concedido").append('\n')
            }

            sb.append(getString(R.string.priv_verification)).append(":\n")
            app.repo.db().query(
                "SELECT alias, safety_ok FROM contacts", arrayOf(),
            ).use { c ->
                while (c.moveToNext()) {
                    sb.append("  • ").append(c.getString(0)).append(": ")
                        .append(if (c.getInt(1) == 1) getString(R.string.contact_verified)
                        else getString(R.string.contact_unverified)).append('\n')
                }
            }

            activity?.runOnUiThread {
                view.findViewById<TextView>(R.id.privacy_content).text = sb.toString()
            }
        }.start()
    }
}
