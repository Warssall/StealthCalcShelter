package org.refugio.messenger.ui

import android.content.Intent
import android.os.Bundle
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import org.refugio.messenger.R
import org.refugio.messenger.RefugioApp
import org.refugio.messenger.ui.lock.LockActivity
import org.refugio.messenger.ui.onboarding.OnboardingActivity

/**
 * Pantalla de inicio con el logotipo de Allwars Tries Chat y enrutado inicial:
 * onboarding (primera ejecución), bloqueo (bóveda cerrada) o conversaciones.
 * Gestiona también los enlaces de invitación (`refugio://invite#...`).
 * Las animaciones respetan la reducción de movimiento del sistema.
 */
class SplashActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)

        val reduced = ThemeManager.reduceMotion(this)
        if (!reduced) {
            val logo = findViewById<ImageView>(R.id.splash_logo)
            val name = findViewById<TextView>(R.id.splash_name)
            val tagline = findViewById<TextView>(R.id.splash_tagline)
            for (v in listOf(name, tagline)) {
                v.alpha = 0f
                v.animate().alpha(1f).setStartDelay(250).setDuration(500).start()
            }
            logo.alpha = 0f
            logo.scaleX = 0.9f
            logo.scaleY = 0.9f
            logo.animate()
                .alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(650)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }
        window.decorView.postDelayed(::route, if (reduced) 0L else 1150L)
    }

    private fun route() {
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
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        finish()
    }
}
