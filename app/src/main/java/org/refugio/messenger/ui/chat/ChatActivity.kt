package org.refugio.messenger.ui.chat

import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.refugio.messenger.RefugioApp
import org.refugio.messenger.R
import org.refugio.messenger.repo.AppRepository
import java.io.File
import org.refugio.messenger.ui.ThemeManager

/**
 * Conversación 1:1 o de grupo: texto, adjuntos (SAF), notas de voz,
 * borrado de mensajes y confirmaciones de lectura opcionales.
 */
class ChatActivity : AppCompatActivity() {

    data class MsgRow(val id: String, val sender: String, val body: String?, val kind: String,
                      val ts: Long, val mine: Boolean)

    private val app get() = application as RefugioApp
    private var convId = ""
    private var contactId = 0L
    private var gid: String? = null
    private lateinit var adapter: MsgAdapter
    private var recorder: MediaRecorder? = null
    private var recordFile: File? = null

    private val pickFile = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) sendAttachment(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_chat)
        convId = intent.getStringExtra("conv_id") ?: ""
        contactId = intent.getLongExtra("contact_id", -1)
        gid = intent.getStringExtra("gid")
        title = intent.getStringExtra("title") ?: ""
        findViewById<TextView>(R.id.chat_header_title).text = intent.getStringExtra("title") ?: ""

        val list = findViewById<RecyclerView>(R.id.chat_list)
        list.layoutManager = LinearLayoutManager(this).apply { stackFromEnd = true }
        adapter = MsgAdapter()
        list.adapter = adapter
        refresh()

        findViewById<Button>(R.id.chat_send).setOnClickListener {
            val text = findViewById<EditText>(R.id.chat_input).text.toString()
            if (text.isBlank()) return@setOnClickListener
            Thread {
                try {
                    if (gid != null) app.repo.sendGroupText(gid!!, text)
                    else app.repo.sendText(contactId, text, null, null, false)
                    runOnUiThread {
                        findViewById<EditText>(R.id.chat_input).text.clear()
                        refresh()
                    }
                } catch (e: Exception) {
                    runOnUiThread { Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show() }
                }
            }.start()
        }

        findViewById<Button>(R.id.chat_attach).setOnClickListener {
            pickFile.launch("*/*")
        }

        findViewById<Button>(R.id.chat_voice).let { b ->
            b.setOnClickListener { if (recorder == null) startVoice(b) else stopVoice(b) }
        }
    }

    private fun startVoice(btn: Button) {
        val f = File(cacheDir, "voice-${System.currentTimeMillis()}.m4a")
        recordFile = f
        val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(this) else MediaRecorder()
        recorder = r
        r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        r.setOutputFile(f.absolutePath)
        r.prepare()
        r.start()
        btn.setText(R.string.chat_recording)
    }

    private fun stopVoice(btn: Button) {
        val r = recorder ?: return
        try {
            r.stop()
        } catch (e: Exception) {
        }
        r.release()
        recorder = null
        btn.setText(R.string.chat_voice)
        val f = recordFile ?: return
        Thread {
            try {
                app.repo.sendAttachment(contactId,
                    AppRepository.AttachmentMeta(f.name, "audio/mp4", f.length(),
                        (f.length() / 1024).coerceAtLeast(1), f.absolutePath),
                    once = false, ttl = null)
                runOnUiThread { refresh() }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    private fun sendAttachment(uri: Uri) {
        Thread {
            try {
                val name = queryName(uri)
                val tmp = File(cacheDir, "out-${System.currentTimeMillis()}")
                contentResolver.openInputStream(uri)!!.use { input ->
                    tmp.outputStream().use { output -> input.copyTo(output) }
                }
                val mime = contentResolver.getType(uri) ?: "application/octet-stream"
                app.repo.sendAttachment(contactId,
                    AppRepository.AttachmentMeta(name, mime, tmp.length(), null, tmp.absolutePath),
                    once = false, ttl = null)
                runOnUiThread { refresh() }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    private fun queryName(uri: Uri): String {
        contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return c.getString(idx)
            }
        }
        return uri.lastPathSegment ?: "archivo"
    }

    private fun refresh() {
        Thread {
            val rows = ArrayList<MsgRow>()
            app.repo.db().query(
                "SELECT id,sender,body,kind,ts,deleted FROM messages WHERE conv_id=? AND deleted=0 " +
                    "ORDER BY ts", arrayOf(convId),
            ).use { c ->
                while (c.moveToNext()) {
                    rows.add(MsgRow(c.getString(0), c.getString(1),
                        c.getString(2), c.getString(3), c.getLong(4), c.getString(1) == "me"))
                }
            }
            runOnUiThread {
                adapter.items = rows
                adapter.notifyDataSetChanged()
            }
            // confirmaciones de lectura (si están habilitadas)
            val prefs = getSharedPreferences("refugio.settings", MODE_PRIVATE)
            if (prefs.getBoolean("send_read_receipts", true) && rows.isNotEmpty() && gid == null) {
                try {
                    app.repo.sendReceipt(contactId, rows.takeLast(10).map { it.id }, "read")
                } catch (e: Exception) {
                }
            }
        }.start()
    }

    private inner class MsgAdapter : RecyclerView.Adapter<MsgAdapter.VH>() {
        var items: List<MsgRow> = emptyList()

        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val body: TextView = v.findViewById(R.id.row_msg_body)
            val meta: TextView = v.findViewById(R.id.row_msg_meta)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            VH(LayoutInflater.from(parentContext(parent)).inflate(R.layout.item_message, parent, false))

        private fun parentContext(parent: ViewGroup) = parent.context

        override fun getItemCount() = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val m = items[position]
            holder.body.text = when (m.kind) {
                "attach" -> "📎 ${m.body ?: ""}"
                else -> m.body ?: ""
            }
            // Hora discreta (y marca de envío para mensajes propios)
            val time = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                .format(java.util.Date(m.ts))
            holder.meta.text = if (m.mine) "✓ $time" else "${m.sender} · $time"

            // Burbujas: enviadas (degradado violeta) a la derecha, recibidas oscuras a la izquierda
            val bubble = holder.itemView.findViewById<View>(R.id.row_msg_bubble)
            val lp = bubble.layoutParams as FrameLayout.LayoutParams
            lp.gravity = if (m.mine) Gravity.END else Gravity.START
            bubble.layoutParams = lp
            bubble.setBackgroundResource(
                if (m.mine) R.drawable.bg_bubble_sent else R.drawable.bg_bubble_received,
            )
            holder.body.setTextColor(0xFFF5F3FF.toInt())
            holder.meta.setTextColor(if (m.mine) 0xFFEDE9FE.toInt() else 0xFFA39AB5.toInt())

            // Transición suave al pintar (respeta reducción de movimiento del sistema)
            if (ThemeManager.reduceMotion(this@ChatActivity)) {
                holder.itemView.alpha = 1f
            } else {
                holder.itemView.alpha = 0f
                holder.itemView.animate().alpha(1f).setDuration(150).start()
            }
            holder.itemView.setOnLongClickListener {
                androidx.appcompat.app.AlertDialog.Builder(this@ChatActivity)
                    .setTitle(R.string.message_options)
                    .setItems(arrayOf(getString(R.string.delete_message))) { _, _ ->
                        Thread {
                            if (gid != null) app.repo.sendGroupDelete(gid!!, listOf(m.id))
                            else app.repo.sendDelete(contactId, listOf(m.id))
                            runOnUiThread { refresh() }
                        }.start()
                    }
                    .show()
                true
            }
        }
    }
}
