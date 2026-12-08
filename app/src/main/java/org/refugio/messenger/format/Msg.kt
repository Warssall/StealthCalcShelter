package org.refugio.messenger.format

import org.json.JSONArray
import org.json.JSONObject

/**
 * RMP-MSG v1 — cuerpos de mensaje (protocol/SPEC.md §6).
 *
 * Escritura canónica con orden de campos fijo; lectura tolerante a cualquier
 * orden. Los campos binarios viajan en base64url; `dist` es una cadena UUID.
 */
class Msg private constructor(private val o: JSONObject) {
    val type: String get() = o.getString("t")

    fun reqStr(k: String): String = o.getString(k)
    fun optStr(k: String): String? = if (o.has(k) && !o.isNull(k)) o.getString(k) else null
    fun reqInt(k: String): Long = o.getLong(k)
    fun optInt(k: String): Long? = if (o.has(k) && !o.isNull(k)) o.getLong(k) else null
    fun optBool(k: String): Boolean = o.optBoolean(k, false)
    fun reqBytes(k: String): ByteArray = B64u.decode(o.getString(k))
    fun optBytes(k: String): ByteArray? = optStr(k)?.let { B64u.decode(it) }
    fun reqBytesList(k: String): List<ByteArray> {
        val arr = o.getJSONArray(k)
        return (0 until arr.length()).map { B64u.decode(arr.getString(it)) }
    }
    fun optBytesList(k: String): List<ByteArray>? =
        if (o.has(k) && !o.isNull(k)) reqBytesList(k) else null

    fun reqQueue(): QueueRef {
        val q = o.getJSONObject("queue")
        return QueueRef(q.getString("srv"), B64u.decode(q.getString("qid")), B64u.decode(q.getString("wtok")))
    }

    companion object {
        private fun base(type: String) = Json.obj().int("v", 1).str("t", type)

        fun decode(bytes: ByteArray): Msg {
            val o = Json.parse(String(bytes, Charsets.UTF_8))
            require(o.optInt("v", -1) == 1) { "versión no soportada" }
            val t = o.optString("t", "")
            require(t.isNotEmpty()) { "tipo ausente" }
            return Msg(o)
        }

        fun hello(queue: QueueRef, alias: String, avatar: ByteArray?): ByteArray {
            val q = Json.obj().str("srv", queue.srv).str("qid", B64u.encode(queue.qid))
                .str("wtok", B64u.encode(queue.wtok))
            var b = base("hello").obj("queue", q).str("alias", alias)
            if (avatar != null) b = b.str("avatar", B64u.encode(avatar))
            return b.render().toByteArray(Charsets.UTF_8)
        }

        fun text(mid: ByteArray, ts: Long, body: String, reply: ByteArray?, ttl: Long?, once: Boolean): ByteArray {
            var b = base("text").str("mid", B64u.encode(mid)).int("ts", ts).str("body", body)
            if (reply != null) b = b.str("reply", B64u.encode(reply))
            if (ttl != null) b = b.int("ttl", ttl)
            b = b.bool("once", once)
            return b.render().toByteArray(Charsets.UTF_8)
        }

        fun edit(mid: ByteArray, ts: Long, body: String): ByteArray =
            base("edit").str("mid", B64u.encode(mid)).int("ts", ts).str("body", body)
                .render().toByteArray(Charsets.UTF_8)

        fun delete(mids: List<ByteArray>): ByteArray =
            base("delete").strList("mids", mids.map { B64u.encode(it) })
                .render().toByteArray(Charsets.UTF_8)

        fun reaction(mid: ByteArray, emoji: String, on: Boolean): ByteArray =
            base("reaction").str("mid", B64u.encode(mid)).str("emoji", emoji).bool("on", on)
                .render().toByteArray(Charsets.UTF_8)

        fun receipt(mids: List<ByteArray>, kind: String): ByteArray =
            base("receipt").strList("mids", mids.map { B64u.encode(it) }).str("kind", kind)
                .render().toByteArray(Charsets.UTF_8)

        fun typing(on: Boolean): ByteArray =
            base("typing").bool("on", on).render().toByteArray(Charsets.UTF_8)

        fun attach(
            mid: ByteArray, ts: Long, aid: ByteArray, name: String, mime: String,
            size: Long, sha256: ByteArray, srv: String, bid: ByteArray, btok: ByteArray,
            fkey: ByteArray, thumb: ByteArray?, dur: Long?, once: Boolean, ttl: Long?,
        ): ByteArray {
            var b = base("attach").str("mid", B64u.encode(mid)).int("ts", ts)
                .str("aid", B64u.encode(aid)).str("name", name).str("mime", mime)
                .int("size", size).str("sha256", B64u.encode(sha256)).str("srv", srv)
                .str("bid", B64u.encode(bid)).str("btok", B64u.encode(btok))
                .str("fkey", B64u.encode(fkey))
            if (thumb != null) b = b.str("thumb", B64u.encode(thumb))
            if (dur != null) b = b.int("dur", dur)
            b = b.bool("once", once)
            if (ttl != null) b = b.int("ttl", ttl)
            return b.render().toByteArray(Charsets.UTF_8)
        }

        fun profile(alias: String, avatar: ByteArray?): ByteArray {
            var b = base("profile").str("alias", alias)
            if (avatar != null) b = b.str("avatar", B64u.encode(avatar))
            return b.render().toByteArray(Charsets.UTF_8)
        }

        fun groupCreate(gid: ByteArray, name: String, members: List<ByteArray>): ByteArray =
            base("group_create").str("gid", B64u.encode(gid)).str("name", name)
                .strList("members", members.map { B64u.encode(it) })
                .render().toByteArray(Charsets.UTF_8)

        fun groupSkdm(gid: ByteArray, dist: String, skdm: ByteArray): ByteArray =
            base("group_skdm").str("gid", B64u.encode(gid)).str("dist", dist)
                .str("skdm", B64u.encode(skdm))
                .render().toByteArray(Charsets.UTF_8)

        /** Mensaje de grupo: el texto viaja cifrado con Sender Keys dentro. */
        fun groupMsg(gid: ByteArray, dist: String, ct: ByteArray): ByteArray =
            base("group_msg").str("gid", B64u.encode(gid)).str("dist", dist)
                .str("ct", B64u.encode(ct))
                .render().toByteArray(Charsets.UTF_8)

        fun groupMember(t: String, gid: ByteArray, member: ByteArray): ByteArray =
            base(t).str("gid", B64u.encode(gid)).str("member", B64u.encode(member))
                .render().toByteArray(Charsets.UTF_8)

        fun groupUpdate(gid: ByteArray, name: String): ByteArray =
            base("group_update").str("gid", B64u.encode(gid)).str("name", name)
                .render().toByteArray(Charsets.UTF_8)
    }
}

data class QueueRef(val srv: String, val qid: ByteArray, val wtok: ByteArray)
