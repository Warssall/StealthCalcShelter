package org.refugio.messenger.ui.invite

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import org.refugio.messenger.RefugioApp
import org.refugio.messenger.R
import org.refugio.messenger.ui.ThemeManager

/** Escáner de códigos QR de invitación (ZXing, sin servicios de Google). */
class ScanQrActivity : AppCompatActivity() {

    private val scanLauncher = registerForActivityResult(ScanContract()) { result ->
        if (result.contents == null) {
            finish()
            return@registerForActivityResult
        }
        val link = result.contents
        Thread {
            try {
                (application as RefugioApp).repo.acceptInvite(link)
                runOnUiThread {
                    Toast.makeText(this, R.string.invite_accepted, Toast.LENGTH_LONG).show()
                    finish()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                    finish()
                }
            }
        }.start()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)
        scanLauncher.launch(
            ScanOptions()
                .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                .setPrompt(getString(R.string.scan_prompt))
                .setBeepEnabled(false)
        )
    }
}
