package org.refugio.messenger.ui.settings

import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import org.refugio.messenger.RefugioApp
import org.refugio.messenger.R

/**
 * Copias de seguridad: exportación/importación cifradas (RMP-BAK v1) hacia
 * la ubicación elegida por el usuario (SAF). Sin copias automáticas.
 */
class BackupFragment : Fragment() {

    private val app get() = requireActivity().application as RefugioApp

    private val saveBackup = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) writeBackup(uri)
    }

    private val openBackup = registerForActivityResult(
        ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) readBackup(uri)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?,
                              savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.fragment_backup, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        view.findViewById<Button>(R.id.backup_export).setOnClickListener {
            saveBackup.launch("refugio-backup.rbak")
        }
        view.findViewById<Button>(R.id.backup_import).setOnClickListener {
            openBackup.launch(arrayOf("application/octet-stream", "*/*"))
        }
    }

    private fun passphrase(): ByteArray =
        requireView().findViewById<EditText>(R.id.backup_pass).text.toString()
            .toByteArray(Charsets.UTF_8)

    private fun writeBackup(uri: Uri) {
        val pass = passphrase()
        if (pass.size < 8) {
            Toast.makeText(requireContext(), R.string.onb_pass_short, Toast.LENGTH_LONG).show()
            return
        }
        Thread {
            try {
                val blob = app.repo.exportBackup(pass)
                requireContext().contentResolver.openOutputStream(uri)!!.use { it.write(blob) }
                activity?.runOnUiThread {
                    Toast.makeText(requireContext(), R.string.backup_exported, Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                activity?.runOnUiThread {
                    Toast.makeText(requireContext(), "Error: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun readBackup(uri: Uri) {
        val pass = passphrase()
        Thread {
            try {
                val blob = requireContext().contentResolver.openInputStream(uri)!!
                    .use { it.readBytes() }
                app.repo.importBackup(pass, blob)
                activity?.runOnUiThread {
                    Toast.makeText(requireContext(), R.string.backup_imported, Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                activity?.runOnUiThread {
                    Toast.makeText(requireContext(), "Error: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }
}
