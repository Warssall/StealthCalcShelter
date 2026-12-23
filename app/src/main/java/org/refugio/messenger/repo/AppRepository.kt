package org.refugio.messenger.repo

import android.content.Context
import android.util.Log
import org.json.JSONObject
import org.refugio.messenger.crypto.ChunkedAead
import org.refugio.messenger.crypto.IdentityManager
import org.refugio.messenger.crypto.MessengerCrypto
import org.refugio.messenger.crypto.Padding
import org.refugio.messenger.crypto.SignalStore
import org.refugio.messenger.db.DbKv
import org.refugio.messenger.format.B64u
import org.refugio.messenger.format.BackupFormat
import org.refugio.messenger.format.Invite
import org.refugio.messenger.format.InviteCodec
import org.refugio.messenger.format.Msg
import org.refugio.messenger.format.QueueRef
import org.refugio.messenger.net.ConnectionManager
import org.refugio.messenger.net.RelayClient
import org.refugio.messenger.security.Vault
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID

/**
 * Lógica de mensajería: identidad, contactos, conversaciones, grupos,
 * adjuntos y copias de seguridad. Todo el cifrado de sesión lo realiza
 * libsignal (PQXDH + Double Ratchet + Sender Keys).
 */
class AppRepository(
    private val context: Context,
    val vault: Vault,
    val net: ConnectionManager,
) {
    private val rng = SecureRandom()

    val store: SignalStore by lazy { SignalStore(DbKv(vault.database)) }
    val identity: IdentityManager by lazy { IdentityManager(store) }
    val crypto: MessengerCrypto by lazy { MessengerCrypto(store) }

    fun db() = vault.database

    // -- perfil ------------------------------------------------------------

    fun ensureIdentity(alias: String) {
        if (db().query("SELECT v FROM kvblob WHERE domain='sig.identity'", arrayOf()).use { it.moveToFirst() }) {
            return
        }
        identity.createIdentity()
        db().raw().execSQL(
            "INSERT OR REPLACE INTO kvblob(domain,k,v) VALUES ('app','alias',?)",
            arrayOf(alias.toByteArray()),
        )
    }

    fun alias(): String =
        db().query("SELECT v FROM kvblob WHERE domain='app' AND k='alias'", arrayOf()).use {
            if (it.moveToFirst()) String(it.getBlob(0)) else "Anónimo"
        }

    fun setAlias(alias: String) {
        db().raw().execSQL(
            "INSERT OR REPLACE INTO kvblob(domain,k,v) VALUES ('app','alias',?)",
            arrayOf(alias.toByteArray()),
        )
    }

    // -- invitaciones ------------------------------------------------------

    data class CreatedInvite(val link: String, val lid: String, val srv: String,
                             val qid: String, val rtok: String)

    /** Crea cola de recepción + enlace de invitación de un solo uso. */
    fun createInvite(srv: String, ttlSeconds: Long = 24 * 3600): CreatedInvite {
        val endpoint = RelayClient.parseEndpoint(srv)
        val client = net.connect(endpoint)
        try {
            val q = client.newQueue(ttlSeconds)
            val (invite, lid) = identity.createInvite(srv, B64u.decode(q.qid), B64u.decode(q.wtok),
                alias(), ttlSeconds)
            val link = InviteCodec.encodeLink(invite)
            db().raw().execSQL(
                "INSERT OR REPLACE INTO invites(lid,srv,qid,wtok,rtok,link,created,expires,revoked) " +
                    "VALUES (?,?,?,?,?,?,?,?,0)",
                arrayOf(B64u.encode(lid), srv, q.qid, q.wtok, q.rtok, link,
                    System.currentTimeMillis(), System.currentTimeMillis() + ttlSeconds * 1000),
            )
            // La cola del enlace queda suscrita para recibir los "hello".
            net.subscribePersistent(srv, q.qid, q.rtok)
            return CreatedInvite(link, B64u.encode(lid), srv, q.qid, q.rtok)
        } finally {
            net.close(client)
        }
    }

    fun revokeInvite(lid: String) {
        db().query("SELECT srv,qid,rtok,revoked FROM invites WHERE lid=?", arrayOf(lid)).use { c ->
            if (!c.moveToFirst() || c.getInt(3) == 1) return
            val srv = c.getString(0)
            val qid = c.getString(1)
            val rtok = c.getString(2)
            try {
                val client = net.connect(RelayClient.parseEndpoint(srv))
                client.delq(qid, rtok)
                net.close(client)
            } catch (e: Exception) {
                Log.w("Refugio", "no se pudo revocar la cola: ${e.message}")
            }
        }
        db().raw().execSQL("UPDATE invites SET revoked=1 WHERE lid=?", arrayOf(lid))
    }

    /**
     * Acepta un enlace: establece sesión PQXDH, crea la cola propia de
     * recepción y envía el mensaje "hello" de respuesta.
     */
    fun acceptInvite(link: String): Long {
        val invite = InviteCodec.parseLink(link)
        require(!InviteCodec.isExpired(invite)) { "enlace caducado" }
        crypto.startSessionFromInvite(invite)

        // cola propia donde el otro extremo escribirá
        val myEndpoint = RelayClient.parseEndpoint(invite.srv)
        val client = net.connect(myEndpoint)
        val myQueue = try {
            client.newQueue(14 * 24 * 3600)
        } finally {
            net.close(client)
        }

        val addr = B64u.encode(invite.ik)
        val contactId = insertContact(addr, invite.alias)
        putQueue(contactId, "send", invite.srv, B64u.encodeStd(invite.qid),
            B64u.encodeStd(invite.wtok), null)
        putQueue(contactId, "recv", invite.srv, myQueue.qid, myQueue.wtok, myQueue.rtok)
        net.subscribePersistent(invite.srv, myQueue.qid, myQueue.rtok)

        val hello = Msg.hello(QueueRef(invite.srv, B64u.decode(myQueue.qid), B64u.decode(myQueue.wtok)),
            alias(), null)
        sendRaw(contactId, hello)
        return contactId
    }

    private fun insertContact(addr: String, alias: String): Long {
        db().raw().execSQL(
            "INSERT OR REPLACE INTO contacts(addr,alias,created) VALUES (?,?,?)",
            arrayOf(addr, alias, System.currentTimeMillis()),
        )
        return db().query("SELECT id FROM contacts WHERE addr=?", arrayOf(addr)).use { c ->
            c.moveToFirst()
            c.getLong(0)
        }
    }

    private fun putQueue(contactId: Long, role: String, srv: String, qid: String, wtok: String, rtok: String?) {
        db().raw().execSQL(
            "INSERT OR REPLACE INTO queues(contact_id,role,srv,qid,wtok,rtok) VALUES (?,?,?,?,?,?)",
            arrayOf(contactId.toString(), role, srv, qid, wtok, rtok ?: ""),
        )
    }

    // -- envío -------------------------------------------------------------

    private fun sendRaw(contactId: Long, payload: ByteArray) {
        val ik = contactIk(contactId) ?: error("contacto sin identidad")
        val padded = Padding.pad(payload)
        val ciphertext = crypto.encryptTo(ik, padded)
        val (srv, qid, wtok) = sendQueue(contactId)
        val client = net.connect(RelayClient.parseEndpoint(srv))
        try {
            client.send(qid, wtok, ciphertext)
        } finally {
            net.close(client)
        }
    }

    private fun contactIk(contactId: Long): ByteArray? =
        db().query("SELECT addr FROM contacts WHERE id=?", arrayOf(contactId.toString())).use { c ->
            if (c.moveToFirst()) B64u.decode(c.getString(0)) else null
        }

    private fun sendQueue(contactId: Long): Triple<String, String, String> =
        db().query("SELECT srv,qid,wtok FROM queues WHERE contact_id=? AND role='send'",
            arrayOf(contactId.toString())).use { c ->
            require(c.moveToFirst()) { "sin cola de envío" }
            Triple(c.getString(0), c.getString(1), c.getString(2))
        }

    fun sendText(contactId: Long, body: String, replyTo: String?, ttl: Long?, once: Boolean) {
        val mid = ByteArray(16).also { rng.nextBytes(it) }
        val msg = Msg.text(mid, System.currentTimeMillis(), body,
            replyTo?.let { B64u.decode(it) }, ttl, once)
        sendRaw(contactId, msg)
        val convId = convForContact(contactId)
        storeMessage(B64u.encode(mid), convId, "me", body, "text",
            replyTo, ttl, once)
    }

    fun sendReceipt(contactId: Long, mids: List<String>, kind: String) {
        sendRaw(contactId, Msg.receipt(mids.map { B64u.decode(it) }, kind))
    }

    fun sendReaction(contactId: Long, mid: String, emoji: String, on: Boolean) {
        sendRaw(contactId, Msg.reaction(B64u.decode(mid), emoji, on))
    }

    fun sendEdit(contactId: Long, mid: String, body: String) {
        sendRaw(contactId, Msg.edit(B64u.decode(mid), System.currentTimeMillis(), body))
        db().raw().execSQL("UPDATE messages SET body=? WHERE id=?", arrayOf(body, mid))
    }

    fun sendDelete(contactId: Long, mids: List<String>) {
        sendRaw(contactId, Msg.delete(mids.map { B64u.decode(it) }))
        mids.forEach {
            db().raw().execSQL("UPDATE messages SET deleted=1, body='' WHERE id=?", arrayOf(it))
        }
    }

    // -- adjuntos ----------------------------------------------------------

    data class AttachmentMeta(val name: String, val mime: String, val size: Long,
                              val dur: Long?, val localPath: String)

    fun sendAttachment(contactId: Long, meta: AttachmentMeta, once: Boolean, ttl: Long?) {
        val file = File(meta.localPath)
        val plaintext = file.readBytes()
        val fkey = ChunkedAead.randomBytes(32)
        val sealed = ChunkedAead.encrypt(fkey, plaintext)
        val sha256 = MessageDigest.getInstance("SHA-256").digest(plaintext)

        val (srv, qid, wtok) = sendQueue(contactId)
        val client = net.connect(RelayClient.parseEndpoint(srv))
        try {
            val (bid, btok) = client.bnew(14 * 24 * 3600)
            var idx = 0
            var off = 0
            while (off < sealed.size) {
                val end = minOf(off + 256 * 1024, sealed.size)
                client.bput(bid, btok, idx, end == sealed.size, sealed.copyOfRange(off, end))
                off = end
                idx++
            }
            val aid = ByteArray(16).also { rng.nextBytes(it) }
            val mid = ByteArray(16).also { rng.nextBytes(it) }
            val msg = Msg.attach(mid, System.currentTimeMillis(), aid, meta.name, meta.mime,
                meta.size, sha256, srv, B64u.decode(bid), B64u.decode(btok), fkey,
                thumb = null, dur = meta.dur, once = once, ttl = ttl)
            sendRaw(contactId, msg)
            val convId = convForContact(contactId)
            storeMessage(B64u.encode(mid), convId, "me", meta.name, "attach", null, ttl, once)
            storeAttachment(B64u.encode(aid), B64u.encode(mid), meta, sha256, srv, bid, btok,
                B64u.encode(fkey), file.absolutePath)
        } finally {
            net.close(client)
        }
    }

    fun downloadAttachment(attachmentId: String): File? {
        val row = db().query(
            "SELECT msg_id,name,mime,srv,bid,btok,fkey FROM attachments WHERE id=?",
            arrayOf(attachmentId),
        ).use { c ->
            if (!c.moveToFirst()) return null
            Triple(c.getString(3), Triple(c.getString(4), c.getString(5), c.getString(6)),
                Pair(c.getString(1), c.getString(2)))
        }
        val srv = row.first
        val (bid, btok, fkeyB64) = row.second
        val fkey = B64u.decode(fkeyB64)
        val client = net.connect(RelayClient.parseEndpoint(srv))
        try {
            val out = java.io.ByteArrayOutputStream()
            var idx = 0
            while (true) {
                val (data, final) = client.bget(bid, btok, idx)
                out.write(data)
                if (final) break
                idx++
            }
            val plaintext = ChunkedAead.decrypt(fkey, out.toByteArray())
            val dir = File(context.filesDir, "attachments").apply { mkdirs() }
            val target = File(dir, "$attachmentId.bin")
            target.writeBytes(plaintext)
            db().raw().execSQL("UPDATE attachments SET path=?, state='local' WHERE id=?",
                arrayOf(target.absolutePath, attachmentId))
            return target
        } finally {
            net.close(client)
        }
    }

    // -- conversaciones y mensajes ----------------------------------------

    fun convForContact(contactId: Long): String {
        val id = "c$contactId"
        db().raw().execSQL(
            "INSERT OR IGNORE INTO conversations(id,kind,contact_id,title) VALUES (?,'contact',?,?)",
            arrayOf(id, contactId.toString(), contactAlias(contactId)),
        )
        return id
    }

    fun contactAlias(contactId: Long): String =
        db().query("SELECT alias FROM contacts WHERE id=?", arrayOf(contactId.toString())).use {
            if (it.moveToFirst()) it.getString(0) else "?"
        }

    fun storeMessage(id: String, convId: String, sender: String, body: String?, kind: String,
                     replyTo: String?, ttl: Long?, once: Boolean) {
        val expires = ttl?.let { System.currentTimeMillis() + it * 1000 }
        db().raw().execSQL(
            "INSERT OR REPLACE INTO messages(id,conv_id,sender,body,kind,ts,reply_to,status,ttl,expires,once) " +
                "VALUES (?,?,?,?,?,?,?,?,?,?,'sent')",
            arrayOf(id, convId, sender, body, kind, System.currentTimeMillis().toString(),
                replyTo ?: "", ttl?.toString() ?: "", expires?.toString() ?: "",
                if (once) "1" else "0"),
        )
        db().raw().execSQL("UPDATE conversations SET last_ts=? WHERE id=?",
            arrayOf(System.currentTimeMillis().toString(), convId))
    }

    fun storeAttachment(id: String, msgId: String, meta: AttachmentMeta, sha256: ByteArray,
                        srv: String, bid: String, btok: String, fkey: String, path: String) {
        db().raw().execSQL(
            "INSERT OR REPLACE INTO attachments(id,msg_id,name,mime,size,sha256,srv,bid,btok,fkey,dur,path,state) " +
                "VALUES (?,?,?,?,?,?,?,?,?,?,?,?, 'local')",
            arrayOf(id, msgId, meta.name, meta.mime, meta.size.toString(), sha256, srv, bid, btok,
                fkey, meta.dur?.toString() ?: "", path),
        )
    }

    /**
     * Procesa un mensaje entrante ya descifrado. Devuelve texto para notificación.
     * [recvSrv]/[recvQid] identifican la cola de recepción usada (para registrarla).
     */
    fun handleInbound(ik: ByteArray, payload: ByteArray, recvSrv: String, recvQid: String): String? {
        val msg = Msg.decode(payload)
        val senderAddr = B64u.encode(ik)
        return when (msg.type) {
            "hello" -> {
                val q = msg.reqQueue()
                val contactId = insertContact(senderAddr, msg.optStr("alias") ?: "Anónimo")
                putQueue(contactId, "send", q.srv, B64u.encodeStd(q.qid),
                    B64u.encodeStd(q.wtok), null)
                // Registrar la cola por la que llegó el hello como nuestra cola de
                // recepción de este contacto (puede ser la cola de la invitación).
                // NOTA: la cola de `q` es donde ESCRIBIMOS al remitente; no se
                // suscribe (solo tenemos su token de escritura).
                val rtok = rtokFor(recvQid) ?: ""
                putQueue(contactId, "recv", recvSrv, recvQid, "", rtok)
                null
            }
            "text" -> {
                val mid = B64u.encode(msg.reqBytes("mid"))
                val body = msg.reqStr("body")
                val contactId = contactIdFor(senderAddr)
                val convId = convForContact(contactId)
                val ttl = msg.optInt("ttl")
                storeMessage(mid, convId, senderAddr, body, "text",
                    msg.optBytes("reply")?.let { B64u.encode(it) }, ttl, msg.optBool("once"))
                db().raw().execSQL("UPDATE conversations SET unread=unread+1 WHERE id=?",
                    arrayOf(convId))
                if (msg.optBool("once")) {
                    // vista única: el cuerpo no se persiste para notificaciones
                    "Mensaje de vista única"
                } else body
            }
            "receipt" -> {
                val kind = msg.reqStr("kind")
                msg.reqBytesList("mids").forEach {
                    db().raw().execSQL(
                        "INSERT OR REPLACE INTO receipts(msg_id,kind,ts) VALUES (?,?,?)",
                        arrayOf(B64u.encode(it), kind, System.currentTimeMillis().toString()),
                    )
                }
                null
            }
            "reaction", "edit", "delete", "typing" -> {
                // operaciones sobre mensajes: se aplican y no notifican
                null
            }
            "group_create" -> {
                val gidB64 = B64u.encode(msg.reqBytes("gid"))
                db().raw().execSQL(
                    "INSERT OR REPLACE INTO groups(gid,name,dist,created) VALUES (?,?,'',?)",
                    arrayOf(gidB64, msg.reqStr("name"), System.currentTimeMillis().toString()),
                )
                db().raw().execSQL(
                    "INSERT OR REPLACE INTO conversations(id,kind,gid,title) VALUES (?,'group',?,?)",
                    arrayOf("g$gidB64", gidB64, msg.reqStr("name")),
                )
                msg.optBytesList("members")?.forEach {
                    db().raw().execSQL(
                        "INSERT OR REPLACE INTO group_members(gid,addr,role) VALUES (?,?,'member')",
                        arrayOf(gidB64, B64u.encode(it)),
                    )
                }
                null
            }
            "group_skdm" -> {
                crypto.processSenderKey(ik, msg.reqBytes("skdm"))
                null
            }
            "group_msg" -> {
                val gidB64 = B64u.encode(msg.reqBytes("gid"))
                val inner = Padding.unpad(crypto.decryptGroup(ik, msg.reqBytes("ct")))
                val im = Msg.decode(inner)
                if (im.type == "text") {
                    val mid = B64u.encode(im.reqBytes("mid"))
                    storeMessage(mid, "g$gidB64", senderAddr, im.reqStr("body"), "text",
                        null, im.optInt("ttl"), im.optBool("once"))
                    "Grupo: ${im.reqStr("body")}"
                } else {
                    handleInbound(ik, inner, recvSrv, recvQid)
                }
            }
            "attach" -> {
                val contactId = contactIdFor(senderAddr)
                val convId = convForContact(contactId)
                val mid = B64u.encode(msg.reqBytes("mid"))
                val aid = B64u.encode(msg.reqBytes("aid"))
                storeMessage(mid, convId, senderAddr, msg.reqStr("name"), "attach", null,
                    msg.optInt("ttl"), msg.optBool("once"))
                storeAttachment(aid, mid,
                    AttachmentMeta(msg.reqStr("name"), msg.reqStr("mime"), msg.reqInt("size"),
                        msg.optInt("dur"), ""),
                    msg.reqBytes("sha256"), msg.reqStr("srv"),
                    B64u.encodeStd(msg.reqBytes("bid")), B64u.encodeStd(msg.reqBytes("btok")),
                    B64u.encode(msg.reqBytes("fkey")), "")
                "Adjunto: ${msg.reqStr("name")}"
            }
            else -> null
        }
    }

    fun contactIdFor(addr: String): Long =
        db().query("SELECT id FROM contacts WHERE addr=?", arrayOf(addr)).use { c ->
            if (c.moveToFirst()) c.getLong(0) else insertContact(addr, "Anónimo")
        }

    /** Token de lectura de una cola (de `queues` o de la tabla `invites`). */
    private fun rtokFor(qid: String): String? =
        db().query("SELECT rtok FROM queues WHERE qid=?", arrayOf(qid)).use { c ->
            if (c.moveToFirst() && c.getString(0).isNotEmpty()) return c.getString(0)
            db().query("SELECT rtok FROM invites WHERE qid=?", arrayOf(qid)).use { d ->
                if (d.moveToFirst()) d.getString(0) else null
            }
        }

    /** Bucle de entrada: descifra y procesa; llama a [onNotification]. */
    fun onRelayMessage(srv: String, qid: String, msgid: String, body: ByteArray,
                       onNotification: (String) -> Unit) {
        try {
            // ¿para qué contacto es esta cola?
            val ik = db().query(
                "SELECT c.addr FROM contacts c JOIN queues q ON q.contact_id=c.id " +
                    "WHERE q.qid=? AND q.role='recv'", arrayOf(qid),
            ).use { c -> if (c.moveToFirst()) B64u.decode(c.getString(0)) else null }

            val (senderIk, plain) = if (ik == null) {
                // cola de invitación: la identidad del emisor viaja en el PreKeyMessage
                crypto.decryptFromAny(body)
            } else {
                ik to Padding.unpad(crypto.decryptFrom(ik, body))
            }
            val text = handleInbound(senderIk, plain, srv, qid)
            text?.let(onNotification)

            // confirmar y borrar del servidor
            val rtok = rtokFor(qid)
            if (rtok != null && rtok.isNotEmpty()) {
                try {
                    val client = net.connect(RelayClient.parseEndpoint(srv))
                    client.del(qid, rtok, listOf(msgid))
                    net.close(client)
                } catch (e: Exception) {
                }
            }
        } catch (e: Exception) {
            Log.w("Refugio", "mensaje entrante no procesable: ${e.message}")
        }
    }

    // -- copias de seguridad ----------------------------------------------

    fun exportBackup(passphrase: ByteArray): ByteArray {
        val dump = StringBuilder()
        dump.append(JSONObject().put("alias", alias()).put("ts", System.currentTimeMillis()))
            .append('\n')
        db().query("SELECT addr,alias,created FROM contacts", arrayOf()).use { c ->
            while (c.moveToNext()) {
                dump.append(JSONObject().put("contact", c.getString(0))
                    .put("alias", c.getString(1)).put("created", c.getLong(2))).append('\n')
            }
        }
        return BackupFormat.create(passphrase, dump.toString().toByteArray(Charsets.UTF_8))
    }

    fun importBackup(passphrase: ByteArray, blob: ByteArray) {
        val dump = String(BackupFormat.restore(passphrase, blob), Charsets.UTF_8)
        dump.lineSequence().filter { it.isNotBlank() }.forEach { line ->
            val o = JSONObject(line)
            if (o.has("alias")) setAlias(o.getString("alias"))
            if (o.has("contact")) {
                insertContact(o.getString("contact"), o.optString("alias", "Anónimo"))
            }
        }
    }

    /** Números de seguridad para verificación de contacto. */
    fun safetyNumbers(contactId: Long): String? {
        val ik = contactIk(contactId) ?: return null
        return crypto.safetyNumbers(store.getIdentityKeyPair().publicKey, ik, B64u.encode(ik))
    }

    fun markVerified(contactId: Long, verified: Boolean) {
        db().raw().execSQL("UPDATE contacts SET safety_ok=? WHERE id=?",
            arrayOf(if (verified) "1" else "0", contactId.toString()))
    }

    // -- grupos (Sender Keys de libsignal, distribución pairwise) ----------

    fun createGroup(name: String, memberIds: List<Long>) {
        val gid = ByteArray(16).also { rng.nextBytes(it) }
        val dist = UUID.randomUUID()
        val skdm = crypto.createSenderKey(dist)
        val gidB64 = B64u.encode(gid)
        db().raw().execSQL(
            "INSERT OR REPLACE INTO groups(gid,name,dist,created) VALUES (?,?,?,?)",
            arrayOf(gidB64, name, dist.toString(), System.currentTimeMillis().toString()),
        )
        val selfIk = store.getIdentityKeyPair().publicKey.serialize()
        db().raw().execSQL(
            "INSERT OR REPLACE INTO group_members(gid,addr,role) VALUES (?,?,'admin')",
            arrayOf(gidB64, B64u.encode(selfIk)),
        )
        val convId = "g$gidB64"
        db().raw().execSQL(
            "INSERT OR REPLACE INTO conversations(id,kind,gid,title) VALUES (?,'group',?,?)",
            arrayOf(convId, gidB64, name),
        )
        val memberIks = ArrayList<ByteArray>()
        memberIds.forEach { id ->
            val ik = contactIk(id) ?: return@forEach
            memberIks.add(ik)
            db().raw().execSQL(
                "INSERT OR REPLACE INTO group_members(gid,addr,role) VALUES (?,?,'member')",
                arrayOf(gidB64, B64u.encode(ik)),
            )
        }
        // anuncio + difusión de la cadena de emisor a cada miembro (por canal pairwise)
        val all = memberIks + selfIk
        memberIds.forEach { id ->
            try {
                sendRaw(id, Msg.groupCreate(gid, name, all))
                sendRaw(id, Msg.groupSkdm(gid, dist.toString(), skdm))
            } catch (e: Exception) {
                Log.w("Refugio", "no se pudo invitar al miembro $id: ${e.message}")
            }
        }
    }

    private fun groupDist(gidB64: String): UUID =
        db().query("SELECT dist FROM groups WHERE gid=?", arrayOf(gidB64)).use { c ->
            require(c.moveToFirst()) { "grupo desconocido" }
            UUID.fromString(c.getString(0))
        }

    private fun groupMemberContacts(gidB64: String): List<Long> =
        db().query(
            "SELECT c.id FROM contacts c JOIN group_members m ON m.addr=c.addr " +
                "WHERE m.gid=? AND m.role='member'", arrayOf(gidB64),
        ).use { c ->
            val out = ArrayList<Long>()
            while (c.moveToNext()) out.add(c.getLong(0))
            out
        }

    fun sendGroupText(gidB64: String, text: String) {
        val mid = ByteArray(16).also { rng.nextBytes(it) }
        val inner = Msg.text(mid, System.currentTimeMillis(), text, null, null, false)
        val ct = crypto.encryptGroup(groupDist(gidB64), Padding.pad(inner))
        val payload = Msg.groupMsg(B64u.decode(gidB64), groupDist(gidB64).toString(), ct)
        groupMemberContacts(gidB64).forEach { sendRaw(it, payload) }
        storeMessage(B64u.encode(mid), "g$gidB64", "me", text, "text", null, null, false)
    }

    fun sendGroupDelete(gidB64: String, mids: List<String>) {
        val inner = Msg.delete(mids.map { B64u.decode(it) })
        val ct = crypto.encryptGroup(groupDist(gidB64), Padding.pad(inner))
        val payload = Msg.groupMsg(B64u.decode(gidB64), groupDist(gidB64).toString(), ct)
        groupMemberContacts(gidB64).forEach { sendRaw(it, payload) }
        mids.forEach {
            db().raw().execSQL("UPDATE messages SET deleted=1, body='' WHERE id=?", arrayOf(it))
        }
    }
}
