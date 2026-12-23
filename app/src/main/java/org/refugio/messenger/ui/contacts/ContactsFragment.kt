package org.refugio.messenger.ui.contacts

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.refugio.messenger.RefugioApp
import org.refugio.messenger.R
import org.refugio.messenger.ui.groups.GroupCreateActivity
import org.refugio.messenger.ui.invite.InviteActivity
import org.refugio.messenger.ui.invite.ScanQrActivity

/** Gestión de contactos: invitaciones, QR, grupos y verificación. */
class ContactsFragment : Fragment() {

    data class ContactRow(val id: Long, val addr: String, val alias: String,
                          val verified: Boolean, val blocked: Boolean)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?,
                              savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.fragment_contacts, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val app = requireActivity().application as RefugioApp

        view.findViewById<Button>(R.id.contacts_invite).setOnClickListener {
            startActivity(Intent(requireContext(), InviteActivity::class.java))
        }
        view.findViewById<Button>(R.id.contacts_scan).setOnClickListener {
            startActivity(Intent(requireContext(), ScanQrActivity::class.java))
        }
        view.findViewById<Button>(R.id.contacts_group).setOnClickListener {
            startActivity(Intent(requireContext(), GroupCreateActivity::class.java))
        }

        val list = view.findViewById<RecyclerView>(R.id.contacts_list)
        val empty = view.findViewById<TextView>(R.id.contacts_empty)
        list.layoutManager = LinearLayoutManager(requireContext())
        refresh(list, empty, app)
    }

    private fun refresh(list: RecyclerView, empty: View, app: RefugioApp) {
        Thread {
            val rows = ArrayList<ContactRow>()
            app.repo.db().query(
                "SELECT id,addr,alias,safety_ok,blocked FROM contacts ORDER BY alias",
                arrayOf(),
            ).use { c ->
                while (c.moveToNext()) {
                    rows.add(ContactRow(c.getLong(0), c.getString(1), c.getString(2),
                        c.getInt(3) == 1, c.getInt(4) == 1))
                }
            }
            activity?.runOnUiThread {
                empty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
                list.adapter = ContactAdapter(rows, app)
            }
        }.start()
    }

    private class ContactAdapter(val items: List<ContactRow>, val app: RefugioApp) :
        RecyclerView.Adapter<ContactAdapter.VH>() {

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val avatar: TextView = v.findViewById(R.id.row_contact_avatar)
            val name: TextView = v.findViewById(R.id.row_contact_name)
            val state: TextView = v.findViewById(R.id.row_contact_state)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_contact, parent, false))

        override fun getItemCount() = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.name.text = item.alias
            holder.avatar.text = item.alias.trim().split(Regex("\\s+"))
                .filter { it.isNotEmpty() }
                .let { parts ->
                    when {
                        parts.isEmpty() -> "?"
                        parts.size == 1 -> parts[0].take(2).uppercase()
                        else -> (parts[0].take(1) + parts[1].take(1)).uppercase()
                    }
                }
            holder.state.text = when {
                item.blocked -> holder.itemView.context.getString(R.string.contact_blocked)
                item.verified -> holder.itemView.context.getString(R.string.contact_verified)
                else -> holder.itemView.context.getString(R.string.contact_unverified)
            }
            holder.itemView.setOnClickListener {
                val numbers = app.repo.safetyNumbers(item.id) ?: return@setOnClickListener
                androidx.appcompat.app.AlertDialog.Builder(holder.itemView.context)
                    .setTitle(R.string.safety_numbers_title)
                    .setMessage(numbers)
                    .setPositiveButton(R.string.mark_verified) { _, _ ->
                        app.repo.markVerified(item.id, true)
                        notifyItemChanged(position)
                    }
                    .setNegativeButton(R.string.close, null)
                    .show()
            }
        }
    }
}
