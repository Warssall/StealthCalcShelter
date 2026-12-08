package org.refugio.messenger.ui.settings

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.fragment.app.Fragment
import org.refugio.messenger.R

/** Ajustes: entrada a las pantallas de red, servidores, privacidad, copias, perfiles e información. */
class SettingsFragment : Fragment() {

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?,
                              savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.fragment_settings, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        fun open(fragment: Fragment) {
            parentFragmentManager.beginTransaction()
                .replace(R.id.main_container, fragment)
                .addToBackStack(null)
                .commit()
        }
        view.findViewById<Button>(R.id.set_network).setOnClickListener { open(NetworkSettingsFragment()) }
        view.findViewById<Button>(R.id.set_servers).setOnClickListener { open(ServerSettingsFragment()) }
        view.findViewById<Button>(R.id.set_privacy).setOnClickListener { open(PrivacyPanelFragment()) }
        view.findViewById<Button>(R.id.set_backup).setOnClickListener { open(BackupFragment()) }
        view.findViewById<Button>(R.id.set_profiles).setOnClickListener { open(ProfilesFragment()) }
        view.findViewById<Button>(R.id.set_calls).setOnClickListener { open(CallsFragment()) }
        view.findViewById<Button>(R.id.set_about).setOnClickListener { open(AboutFragment()) }
    }
}
