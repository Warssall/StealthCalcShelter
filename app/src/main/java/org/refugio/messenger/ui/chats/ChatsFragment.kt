package org.refugio.messenger.ui.chats

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.refugio.messenger.RefugioApp
import org.refugio.messenger.R
import org.refugio.messenger.ui.chat.ChatActivity

/** Lista de conversaciones (individuales y de grupo). */
class ChatsFragment : Fragment() {

    data class ChatRow(val convId: String, val contactId: Long, val gid: String?,
                       val title: String, val lastTs: Long, val unread: Int, val kind: String)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?,
                              savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.fragment_chats, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val app = requireActivity().application as RefugioApp
        val list = view.findViewById<RecyclerView>(R.id.chats_list)
        val empty = view.findViewById<TextView>(R.id.chats_empty)
        list.layoutManager = LinearLayoutManager(requireContext())
        refresh(list, empty, app)
    }

    private fun refresh(list: RecyclerView, empty: View, app: RefugioApp) {
        Thread {
            val rows = ArrayList<ChatRow>()
            app.repo.db().query(
                "SELECT id,contact_id,gid,title,last_ts,unread,kind FROM conversations " +
                    "WHERE archived=0 ORDER BY pinned DESC, last_ts DESC", arrayOf(),
            ).use { c ->
                while (c.moveToNext()) {
                    rows.add(ChatRow(c.getString(0), c.getLong(1),
                        if (c.isNull(2)) null else c.getString(2),
                        c.getString(3), c.getLong(4), c.getInt(5), c.getString(6)))
                }
            }
            activity?.runOnUiThread {
                empty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
                list.adapter = ChatAdapter(rows) { row ->
                    startActivity(Intent(requireContext(), ChatActivity::class.java)
                        .putExtra("conv_id", row.convId)
                        .putExtra("contact_id", row.contactId)
                        .putExtra("gid", row.gid)
                        .putExtra("title", row.title))
                }
            }
        }.start()
    }

    private class ChatAdapter(val items: List<ChatRow>, val onClick: (ChatRow) -> Unit) :
        RecyclerView.Adapter<ChatAdapter.VH>() {

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val title: TextView = v.findViewById(R.id.row_chat_title)
            val sub: TextView = v.findViewById(R.id.row_chat_sub)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_chat, parent, false))

        override fun getItemCount() = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.title.text = item.title
            holder.sub.text = if (item.unread > 0)
                holder.itemView.context.getString(R.string.chat_unread, item.unread)
            else if (item.kind == "group") holder.itemView.context.getString(R.string.chat_group)
            else ""
            holder.itemView.setOnClickListener { onClick(item) }
        }
    }
}
