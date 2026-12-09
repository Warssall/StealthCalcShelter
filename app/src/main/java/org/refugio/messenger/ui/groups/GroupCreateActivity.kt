package org.refugio.messenger.ui.groups

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.refugio.messenger.RefugioApp
import org.refugio.messenger.R
import org.refugio.messenger.ui.ThemeManager

/** Creación de grupos privados (Sender Keys de libsignal, distribución pairwise). */
class GroupCreateActivity : AppCompatActivity() {

    data class MemberRow(val id: Long, val alias: String, val selected: Boolean)

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_group_create)

        val app = application as RefugioApp
        val rows = ArrayList<MemberRow>()
        val list = findViewById<RecyclerView>(R.id.group_members)
        list.layoutManager = LinearLayoutManager(this)

        Thread {
            app.repo.db().query("SELECT id,alias FROM contacts WHERE blocked=0", arrayOf()).use { c ->
                while (c.moveToNext()) rows.add(MemberRow(c.getLong(0), c.getString(1), false))
            }
            runOnUiThread {
                list.adapter = object : RecyclerView.Adapter<VH>() {
                    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
                        VH(LayoutInflater.from(parent.context)
                            .inflate(R.layout.item_member, parent, false))

                    override fun getItemCount() = rows.size

                    override fun onBindViewHolder(holder: VH, position: Int) {
                        val row = rows[position]
                        holder.name.text = row.alias
                        holder.avatar.text = row.alias.trim().split(Regex("\\s+"))
                            .filter { it.isNotEmpty() }
                            .let { parts ->
                                when {
                                    parts.isEmpty() -> "?"
                                    parts.size == 1 -> parts[0].take(2).uppercase()
                                    else -> (parts[0].take(1) + parts[1].take(1)).uppercase()
                                }
                            }
                        holder.check.isChecked = row.selected
                        holder.check.setOnCheckedChangeListener { _, checked ->
                            rows[position] = row.copy(selected = checked)
                        }
                    }
                }
            }
        }.start()

        findViewById<Button>(R.id.group_create).setOnClickListener {
            val name = findViewById<EditText>(R.id.group_name).text.toString().ifBlank { "Grupo" }
            val members = rows.filter { it.selected }.map { it.id }
            if (members.isEmpty()) {
                Toast.makeText(this, R.string.group_no_members, Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            Thread {
                try {
                    app.repo.createGroup(name, members)
                    runOnUiThread {
                        Toast.makeText(this, R.string.group_created, Toast.LENGTH_LONG).show()
                        finish()
                    }
                } catch (e: Exception) {
                    runOnUiThread { Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show() }
                }
            }.start()
        }
    }

    private class VH(v: View) : RecyclerView.ViewHolder(v) {
        val avatar: TextView = v.findViewById(R.id.row_member_avatar)
        val name: TextView = v.findViewById(R.id.row_member_name)
        val check: CheckBox = v.findViewById(R.id.row_member_check)
    }
}
