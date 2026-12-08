package org.refugio.messenger.ui.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import org.refugio.messenger.RefugioApp
import org.refugio.messenger.R
import org.refugio.messenger.net.ConnectionManager
import org.refugio.messenger.net.TorManager

/**
 * Configuración de red: modo directo, Tor embebido (integrado) o proxy
 * externo (Orbot/SOCKS5). Política estricta de bloqueo sin fugas.
 */
class NetworkSettingsFragment : Fragment() {

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?,
                              savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.fragment_network, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val app = requireActivity().application as RefugioApp
        val net = app.net
        val status = view.findViewById<TextView>(R.id.net_status)
        val proxyHost = view.findViewById<EditText>(R.id.net_proxy_host)
        val proxyPort = view.findViewById<EditText>(R.id.net_proxy_port)
        val bridges = view.findViewById<EditText>(R.id.net_bridges)

        proxyHost.setText(net.proxyHost)
        proxyPort.setText(net.proxyPort.toString())

        val group = view.findViewById<RadioGroup>(R.id.net_mode)
        when (net.mode) {
            ConnectionManager.MODE_TOR -> group.check(R.id.net_mode_tor)
            ConnectionManager.MODE_PROXY -> group.check(R.id.net_mode_proxy)
            else -> group.check(R.id.net_mode_direct)
        }

        fun applyMode(mode: String) {
            net.mode = mode
            if (mode == ConnectionManager.MODE_TOR) {
                app.tor.start { state, percent ->
                    activity?.runOnUiThread {
                        status.text = getString(R.string.net_tor_state, state.name, percent)
                    }
                }
            } else {
                app.tor.stop()
            }
            status.text = net.torStateText()
        }

        group.setOnCheckedChangeListener { _, checkedId ->
            when (checkedId) {
                R.id.net_mode_direct -> applyMode(ConnectionManager.MODE_DIRECT)
                R.id.net_mode_tor -> applyMode(ConnectionManager.MODE_TOR)
                R.id.net_mode_proxy -> applyMode(ConnectionManager.MODE_PROXY)
            }
        }

        view.findViewById<Button>(R.id.net_save).setOnClickListener {
            net.proxyHost = proxyHost.text.toString().ifBlank { "127.0.0.1" }
            net.proxyPort = proxyPort.text.toString().toIntOrNull() ?: 9050
            val bridgeList = bridges.text.toString().lines()
                .map { it.trim() }.filter { it.isNotEmpty() }
            app.tor.setBridges(bridgeList)
            Toast.makeText(requireContext(), R.string.saved, Toast.LENGTH_SHORT).show()
            status.text = net.torStateText()
        }

        status.text = net.torStateText()
    }
}
