package org.refugio.messenger.ui

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import org.refugio.messenger.RefugioApp
import org.refugio.messenger.ui.lock.LockActivity
import org.refugio.messenger.ui.onboarding.OnboardingActivity

/**
 * Enrutador inicial: onboarding (primera ejecución), bloqueo ( bóveda
 * cerrada) o lista de conversaciones. Gestiona también los enlaces de
 * invitación (`refugio://invite#...`).
 */
class SplashActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as RefugioApp
        val inviteLink = intent?.data?.takeIf { it.scheme == "refugio" }?.toString()

        val next = when {
            !app.vault.isSetUp() -> Intent(this, OnboardingActivity::class.java)
            !app.vault.isUnlocked -> Intent(this, LockActivity::class.java)
            else -> Intent(this, MainActivity::class.java)
        }
        if (inviteLink != null) {
            next.putExtra("invite_link", inviteLink)
        }
        startActivity(next)
        finish()
    }
}
