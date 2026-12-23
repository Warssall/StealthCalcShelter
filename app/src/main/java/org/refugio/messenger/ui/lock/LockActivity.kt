package org.refugio.messenger.ui.lock

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import org.refugio.messenger.RefugioApp
import org.refugio.messenger.R
import org.refugio.messenger.ui.MainActivity
import org.refugio.messenger.ui.ThemeManager

/** Pantalla de bloqueo: biometría fuerte (vía Keystore) o contraseña maestra. */
class LockActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE)
        setContentView(R.layout.activity_lock)

        val app = application as RefugioApp
        val invite = intent.getStringExtra("invite_link")

        findViewById<Button>(R.id.lock_bio).setOnClickListener {
            app.vault.unlockWithBiometric(this) { result ->
                if (result.ok) enter(invite) else
                    Toast.makeText(this, result.message, Toast.LENGTH_LONG).show()
            }
        }
        findViewById<Button>(R.id.lock_unlock).setOnClickListener {
            val pass = findViewById<EditText>(R.id.lock_pass).text.toString()
            val result = app.vault.unlockWithPassphrase(pass.toByteArray(Charsets.UTF_8))
            if (result.ok) enter(invite) else
                Toast.makeText(this, result.message, Toast.LENGTH_LONG).show()
        }

        val hasBio = app.vault.hasBiometric() &&
            BiometricManager.from(this)
                .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS
        if (hasBio) {
            findViewById<Button>(R.id.lock_bio).performClick()
        }
    }

    private fun enter(invite: String?) {
        val intent = Intent(this, MainActivity::class.java)
        if (invite != null) intent.putExtra("invite_link", invite)
        startActivity(intent)
        finish()
    }
}
