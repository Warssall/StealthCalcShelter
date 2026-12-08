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

/** Perfiles: alias local (las identidades adicionales se gestionan con la clave de perfil). */
class ProfilesFragment : Fragment() {

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?,
                              savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.fragment_profiles, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val app = requireActivity().application as RefugioApp
        val aliasField = view.findViewById<EditText>(R.id.profile_alias)
        val ikView = view.findViewById<TextView>(R.id.profile_ik)
        aliasField.setText(app.repo.alias())
        Thread {
            val ik = runCatching {
                org.refugio.messenger.format.B64u.encode(
                    app.repo.store.getIdentityKeyPair().publicKey.serialize()
                )
            }.getOrDefault("—")
            activity?.runOnUiThread { ikView.text = ik }
        }.start()

        view.findViewById<Button>(R.id.profile_save).setOnClickListener {
            app.repo.setAlias(aliasField.text.toString().ifBlank { "Anónimo" })
            Toast.makeText(requireContext(), R.string.saved, Toast.LENGTH_SHORT).show()
        }
    }
}
