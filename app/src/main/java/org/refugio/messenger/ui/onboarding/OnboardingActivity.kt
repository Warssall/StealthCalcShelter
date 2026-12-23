package org.refugio.messenger.ui.onboarding

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import com.google.android.material.materialswitch.MaterialSwitch
import org.refugio.messenger.RefugioApp
import org.refugio.messenger.R
import org.refugio.messenger.ui.MainActivity
import org.refugio.messenger.ui.ThemeManager

/**
 * Configuración inicial (pantallas 1-3 del diseño):
 *  1. Bienvenida.
 *  2. Creación de identidad privada (local, sin teléfono ni correo).
 *  3. Seguridad: contraseña maestra + biometría vinculada criptográficamente.
 */
class OnboardingActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE)
        setContentView(R.layout.activity_onboarding)

        val app = application as RefugioApp
        val alias = findViewById<EditText>(R.id.onb_alias)
        val pass1 = findViewById<EditText>(R.id.onb_pass1)
        val pass2 = findViewById<EditText>(R.id.onb_pass2)
        val bioSwitch = findViewById<MaterialSwitch>(R.id.onb_biometric)

        val canBio = BiometricManager.from(this)
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS
        bioSwitch.isEnabled = canBio
        if (!canBio) bioSwitch.setText(R.string.onb_biometric_unavailable)

        findViewById<Button>(R.id.onb_create).setOnClickListener {
            val a = alias.text.toString().ifBlank { "Anónimo" }
            val p1 = pass1.text.toString()
            val p2 = pass2.text.toString()
            if (p1.length < 8) {
                Toast.makeText(this, R.string.onb_pass_short, Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            if (p1 != p2) {
                Toast.makeText(this, R.string.onb_pass_mismatch, Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            try {
                app.vault.create(p1.toByteArray(Charsets.UTF_8), bioSwitch.isChecked && canBio)
                app.repo.ensureIdentity(a)
            } catch (e: Exception) {
                Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            startActivity(Intent(this, MainActivity::class.java))
            finish()
        }
    }
}
