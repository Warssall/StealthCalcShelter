package org.refugio.messenger.ui.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import org.refugio.messenger.RefugioApp
import org.refugio.messenger.R
import org.refugio.messenger.net.RelayClient

/** Servidores de retransmisión: configuración del servidor por defecto y prueba real de conexión. */
class ServerSettingsFragment : Fragment() {

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?,
                              savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.fragment_servers, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val app = requireActivity().application as RefugioApp
        val prefs = requireContext().getSharedPreferences("refugio.settings", 0)
        val field = view.findViewById<EditText>(R.id.server_default)
        val result = view.findViewById<TextView>(R.id.server_test_result)
        field.setText(prefs.getString("default_server", "127.0.0.1:5222:plain"))

        view.findViewById<Button>(R.id.server_save).setOnClickListener {
            prefs.edit().putString("default_server", field.text.toString().trim()).apply()
            Toast.makeText(requireContext(), R.string.saved, Toast.LENGTH_SHORT).show()
        }

        view.findViewById<Button>(R.id.server_test).setOnClickListener {
            result.setText(R.string.server_testing)
            Thread {
                val text = try {
                    val endpoint = RelayClient.parseEndpoint(field.text.toString().trim())
                    val client = app.net.connect(endpoint)
                    val q = client.newQueue(3600)
                    val msgid = client.send(q.qid, q.wtok, "test".toByteArray())
                    val got = client.pull(q.qid, q.rtok)
                    client.delq(q.qid, q.rtok)
                    app.net.close(client)
                    val ok = got.isNotEmpty() && got[0].msgid == msgid
                    getString(if (ok) R.string.server_ok else R.string.server_fail)
                } catch (e: Exception) {
                    "Error: ${e.message}"
                }
                activity?.runOnUiThread { result.text = text }
            }.start()
        }
    }
}
