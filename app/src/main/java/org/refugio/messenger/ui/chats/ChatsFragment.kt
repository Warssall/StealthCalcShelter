package org.refugio.messenger.ui.chats

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.refugio.messenger.R
import org.refugio.messenger.RefugioApp
import org.refugio.messenger.net.ConnectionManager
import org.refugio.messenger.ui.chat.ChatActivity
import org.refugio.messenger.ui.groups.GroupCreateActivity
import org.refugio.messenger.ui.invite.InviteActivity
import org.refugio.messenger.ui.invite.ScanQrActivity

/** Lista de conversaciones (individuales y de grupo) con búsqueda y acciones rápidas. */
class ChatsFragment : Fragment() {

    data class ChatRow(val convId: String, val contactId: Long, val gid: String?,
                       val title: String, val lastTs: Long, val unread: Int,
                       val kind: String, val pinned: Int)

    private var allRows: List<ChatRow> = emptyList()
    private var query: String = ""

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?,
                              savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.fragment_chats, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val app = requireActivity().application as RefugioApp
        val list = view.findViewById<RecyclerView>(R.id.chats_list)
        val empty = view.findViewById<TextView>(R.id.chats_empty)
        list.layoutManager = LinearLayoutManager(requireContext())

        // Búsqueda integrada: filtra las conversaciones ya cargadas
        val search = view.findViewById<EditText>(R.id.chats_search)
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString()?.trim() ?: ""
                bind(list, empty)
            }
        })

        // Indicador de conexión REAL (modo de red + estado de Tor)
        val status = view.findViewById<TextView>(R.id.chats_status)
        refreshStatus(status, app)

        // FAB degradado: acciones rápidas
        view.findViewById<ImageButton>(R.id.chats_fab).setOnClickListener {
            val options = arrayOf(
                getString(R.string.contacts_invite),
                getString(R.string.contacts_scan),
                getString(R.string.contacts_group),
            )
            androidx.appcompat.app.AlertDialog.Builder(requireContext())
                .setTitle(R.string.new_chat)
                .setItems(options) { _, which ->
                    when (which) {
                        0 -> startActivity(Intent(requireContext(), InviteActivity::class.java))
                        1 -> startActivity(Intent(requireContext(), ScanQrActivity::class.java))
                        2 -> startActivity(Intent(requireContext(), GroupCreateActivity::class.java))
                    }
                }
                .show()
        }

        refresh(list, empty, app)
    }

    private fun refreshStatus(status: TextView, app: RefugioApp) {
        Thread {
            val text = try {
                when (app.net.mode) {
                    ConnectionManager.MODE_TOR -> app.net.torStateText()
                    ConnectionManager.MODE_PROXY ->
                        getString(R.string.status_proxy, app.net.proxyHost, app.net.proxyPort)
                    else -> getString(R.string.status_direct)
                }
            } catch (e: Exception) {
                getString(R.string.status_unknown)
            }
            activity?.runOnUiThread { status.text = text }
        }.start()
    }

    private fun bind(list: RecyclerView, empty: View) {
        val filtered = if (query.isEmpty()) allRows
        else allRows.filter { it.title.contains(query, ignoreCase = true) }
        empty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
        list.visibility = if (filtered.isEmpty()) View.GONE else View.VISIBLE
        list.adapter = ChatAdapter(filtered) { row ->
            startActivity(Intent(requireContext(), ChatActivity::class.java)
                .putExtra("conv_id", row.convId)
                .putExtra("contact_id", row.contactId)
                .putExtra("gid", row.gid)
                .putExtra("title", row.title))
        }
    }

    private fun refresh(list: RecyclerView, empty: View, app: RefugioApp) {
        Thread {
            val rows = ArrayList<ChatRow>()
            app.repo.db().query(
                "SELECT id,contact_id,gid,title,last_ts,unread,kind,pinned FROM conversations " +
                    "WHERE archived=0 ORDER BY pinned DESC, last_ts DESC", arrayOf(),
            ).use { c ->
                while (c.moveToNext()) {
                    rows.add(ChatRow(c.getString(0), c.getLong(1),
                        if (c.isNull(2)) null else c.getString(2),
                        c.getString(3), c.getLong(4), c.getInt(5), c.getString(6), c.getInt(7)))
                }
            }
            activity?.runOnUiThread {
                allRows = rows
                bind(list, empty)
            }
        }.start()
    }

    private class ChatAdapter(val items: List<ChatRow>, val onClick: (ChatRow) -> Unit) :
        RecyclerView.Adapter<ChatAdapter.VH>() {

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val avatar: TextView = v.findViewById(R.id.row_chat_avatar)
            val title: TextView = v.findViewById(R.id.row_chat_title)
            val sub: TextView = v.findViewById(R.id.row_chat_sub)
            val time: TextView = v.findViewById(R.id.row_chat_time)
            val unread: TextView = v.findViewById(R.id.row_chat_unread)
            val pin: ImageView = v.findViewById(R.id.row_chat_pin)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_chat, parent, false))

        override fun getItemCount() = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            val ctx = holder.itemView.context
            holder.title.text = item.title
            holder.avatar.text = initials(item.title)
            holder.sub.text = if (item.unread > 0)
                ctx.getString(R.string.chat_unread, item.unread)
            else if (item.kind == "group") ctx.getString(R.string.chat_group)
            else ""
            holder.time.text = shortTime(item.lastTs)
            if (item.unread > 0) {
                holder.unread.visibility = View.VISIBLE
                holder.unread.text = if (item.unread > 99) "99+" else item.unread.toString()
            } else {
                holder.unread.visibility = View.GONE
            }
            holder.pin.visibility = if (item.pinned == 1) View.VISIBLE else View.GONE
            holder.itemView.setOnClickListener { onClick(item) }
        }

        private fun initials(title: String): String {
            val parts = title.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            return when {
                parts.isEmpty() -> "?"
                parts.size == 1 -> parts[0].take(2).uppercase()
                else -> (parts[0].take(1) + parts[1].take(1)).uppercase()
            }
        }

        private fun shortTime(ts: Long): String {
            if (ts <= 0) return ""
            val now = System.currentTimeMillis()
            return if (now - ts < 24L * 3600_000L)
                java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                    .format(java.util.Date(ts))
            else
                java.text.SimpleDateFormat("dd/MM/yy", java.util.Locale.getDefault())
                    .format(java.util.Date(ts))
        }
    }
}
