package org.refugio.messenger.ui.invite

import android.graphics.Bitmap
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeEncoder
import org.refugio.messenger.RefugioApp
import org.refugio.messenger.R
import org.refugio.messenger.repo.AppRepository
import org.refugio.messenger.ui.ThemeManager

/**
 * Creación y gestión de enlaces de invitación de un solo uso (RMP-INV v1):
 * enlace + código QR, con caducidad y revocación reales.
 */
class InviteActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_invite)

        val app = application as RefugioApp
        val serverField = findViewById<EditText>(R.id.invite_server)
        val linkView = findViewById<TextView>(R.id.invite_link)
        val qrView = findViewById<ImageView>(R.id.invite_qr)
        val createBtn = findViewById<Button>(R.id.invite_create)
        val revokeBtn = findViewById<Button>(R.id.invite_revoke)

        val prefs = getSharedPreferences("refugio.settings", MODE_PRIVATE)
        serverField.setText(prefs.getString("default_server", "127.0.0.1:5222:plain"))

        var current: AppRepository.CreatedInvite? = null

        createBtn.setOnClickListener {
            val srv = serverField.text.toString().trim()
            if (srv.isBlank()) return@setOnClickListener
            createBtn.isEnabled = false
            Thread {
                try {
                    val created = app.repo.createInvite(srv)
                    current = created
                    runOnUiThread {
                        linkView.text = created.link
                        val bits = BarcodeEncoder().encodeBitmap(created.link,
                            BarcodeFormat.QR_CODE, 720, 720)
                        qrView.setImageBitmap(bits)
                        revokeBtn.isEnabled = true
                        createBtn.isEnabled = true
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        createBtn.isEnabled = true
                        Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }.start()
        }

        findViewById<Button>(R.id.invite_share).setOnClickListener {
            val send = android.content.Intent(android.content.Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(android.content.Intent.EXTRA_TEXT, linkView.text.toString())
            startActivity(android.content.Intent.createChooser(send, getString(R.string.invite_share)))
        }

        revokeBtn.setOnClickListener {
            val created = current ?: return@setOnClickListener
            Thread {
                try {
                    app.repo.revokeInvite(created.lid)
                    runOnUiThread {
                        revokeBtn.isEnabled = false
                        linkView.text = getString(R.string.invite_revoked)
                        qrView.setImageBitmap(null as Bitmap?)
                        Toast.makeText(this, R.string.invite_revoked, Toast.LENGTH_LONG).show()
                    }
                } catch (e: Exception) {
                    runOnUiThread { Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show() }
                }
            }.start()
        }
    }
}
