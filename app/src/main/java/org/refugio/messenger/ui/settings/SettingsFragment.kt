package org.refugio.messenger.ui.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.Toast
import androidx.fragment.app.Fragment
import org.refugio.messenger.R
import org.refugio.messenger.ui.ThemeManager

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
        view.findViewById<Button>(R.id.set_appearance).setOnClickListener { pickTheme() }
        view.findViewById<Button>(R.id.set_network).setOnClickListener { open(NetworkSettingsFragment()) }
        view.findViewById<Button>(R.id.set_servers).setOnClickListener { open(ServerSettingsFragment()) }
        view.findViewById<Button>(R.id.set_privacy).setOnClickListener { open(PrivacyPanelFragment()) }
        view.findViewById<Button>(R.id.set_backup).setOnClickListener { open(BackupFragment()) }
        view.findViewById<Button>(R.id.set_profiles).setOnClickListener { open(ProfilesFragment()) }
        view.findViewById<Button>(R.id.set_calls).setOnClickListener { open(CallsFragment()) }
        view.findViewById<Button>(R.id.set_about).setOnClickListener { open(AboutFragment()) }
    }

    /** Diálogo de temas (solo presentación): AMOLED Violet, Midnight Purple, Deep Space. */
    private fun pickTheme() {
        val labels = arrayOf(
            getString(R.string.theme_amoled),
            getString(R.string.theme_midnight),
            getString(R.string.theme_deepspace),
        )
        val values = arrayOf(ThemeManager.AMOLED, ThemeManager.MIDNIGHT, ThemeManager.DEEPSPACE)
        val currentIdx = values.indexOf(ThemeManager.current(requireContext()))
            .coerceAtLeast(0)
        androidx.appcompat.app.AlertDialog.Builder(requireContext())
            .setTitle(R.string.appearance_title)
            .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                val value = values[which]
                if (value != ThemeManager.current(requireContext())) {
                    ThemeManager.set(requireContext(), value)
                    Toast.makeText(requireContext(), R.string.theme_applied, Toast.LENGTH_SHORT).show()
                    // Reaplica el tema en toda la tarea (solo presentación)
                    activity?.recreate()
                }
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
