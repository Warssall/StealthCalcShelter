package org.refugio.messenger.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import org.refugio.messenger.RefugioApp
import org.refugio.messenger.ui.MainActivity
import org.refugio.messenger.R

/**
 * Servicio en primer plano con conexión persistente a los servidores.
 *
 * Sin Firebase ni Play Services: las notificaciones nacen de la conexión real.
 * Por defecto las notificaciones NO muestran remitente ni contenido (la app
 * bloqueada no descifra mensajes para notificarlos).
 */
class MessageService : Service() {

    companion object {
        const val CHANNEL_MSG = "refugio.mensajes"
        const val CHANNEL_CONN = "refugio.conexion"
        const val NOTIF_CONN = 1001
        private var running = false
        fun isRunning(): Boolean = running
    }

    private val app get() = application as RefugioApp

    override fun onCreate() {
        super.onCreate()
        createChannels()
        startForeground(NOTIF_CONN, connectionNotification("Conexión activa"))
        running = true

        app.net.messageListener = org.refugio.messenger.net.ConnectionManager.MessageListener { srv, qid, msgid, body ->
            app.repo.onRelayMessage(srv, qid, msgid, body) { _ ->
                if (!app.vault.isUnlocked) {
                    // Regla: con la app bloqueada NO se descifra nada para notificar.
                    // Solo se avisa de que hay tráfico pendiente.
                    notifyPrivate("Nuevo mensaje", "Desbloquea para leer")
                }
            }
        }

        // Suscribir todas las colas de recepción existentes
        Thread {
            try {
                if (app.vault.isUnlocked) {
                    app.repo.db().query(
                        "SELECT q.srv, q.qid, q.rtok FROM queues q WHERE q.role='recv' AND q.rtok != ''",
                        arrayOf(),
                    ).use { c ->
                        while (c.moveToNext()) {
                            app.net.subscribePersistent(c.getString(0), c.getString(1), c.getString(2))
                        }
                    }
                }
            } catch (e: Exception) {
            }
        }.start()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        running = false
        app.net.stopAll()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_MSG, "Mensajes",
                    NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Avisos de mensajes entrantes (sin contenido por defecto)"
                })
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_CONN, "Conexión",
                    NotificationManager.IMPORTANCE_MIN).apply {
                    description = "Indicador de conexión persistente"
                })
        }
    }

    private fun connectionNotification(text: String): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_CONN)
            .setSmallIcon(R.drawable.ic_shield)
            .setContentTitle("Allwars Tries Chat")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(pi)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setSilent(true)
            .build()
    }

    fun notifyPrivate(title: String, text: String) {
        val pi = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_MSG)
            .setSmallIcon(R.drawable.ic_shield)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(2001, notification)
    }
}
