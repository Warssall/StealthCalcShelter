package org.refugio.messenger.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.google.android.material.bottomnavigation.BottomNavigationView
import org.refugio.messenger.RefugioApp
import org.refugio.messenger.R
import org.refugio.messenger.ui.contacts.ContactsFragment
import org.refugio.messenger.ui.settings.SettingsFragment

/** Actividad principal: conversaciones, contactos y ajustes. */
class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val nav = findViewById<BottomNavigationView>(R.id.main_nav)
        nav.setOnItemSelectedListener { item ->
            val f: Fragment = when (item.itemId) {
                R.id.nav_chats -> org.refugio.messenger.ui.chats.ChatsFragment()
                R.id.nav_contacts -> ContactsFragment()
                else -> SettingsFragment()
            }
            supportFragmentManager.beginTransaction()
                .replace(R.id.main_container, f)
                .commit()
            true
        }
        if (savedInstanceState == null) {
            nav.selectedItemId = R.id.nav_chats
        }
        handleInvite(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleInvite(intent)
    }

    private fun handleInvite(intent: Intent?) {
        val link = intent?.getStringExtra("invite_link") ?: return
        AlertDialog.Builder(this)
            .setTitle(R.string.invite_accept_title)
            .setMessage(R.string.invite_accept_message)
            .setPositiveButton(R.string.accept) { _, _ ->
                Thread {
                    try {
                        (application as RefugioApp).repo.acceptInvite(link)
                        runOnUiThread {
                            Toast.makeText(this, R.string.invite_accepted, Toast.LENGTH_LONG).show()
                        }
                    } catch (e: Exception) {
                        runOnUiThread {
                            Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }.start()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}
