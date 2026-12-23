package org.refugio.messenger.format

/**
 * RMP-INV v1 — enlaces de invitación de un solo uso (protocol/SPEC.md §5).
 * Orden de campos exacto para que el enlace sea byte-exacto entre plataformas.
 */
data class Invite(
    val lid: ByteArray,
    val srv: String,
    val qid: ByteArray,
    val wtok: ByteArray,
    val ik: ByteArray,
    val reg: Int,
    val dev: Int,
    val spkId: Int,
    val spk: ByteArray,
    val spkSig: ByteArray,
    val kyId: Int,
    val ky: ByteArray,
    val kySig: ByteArray,
    val opkId: Int,
    val opk: ByteArray,
    val alias: String,
    val exp: Long,
) {
    override fun equals(other: Any?): Boolean =
        other is Invite && InviteCodec.encodeLink(this) == InviteCodec.encodeLink(other)
    override fun hashCode(): Int = InviteCodec.encodeLink(this).hashCode()
}

object InviteCodec {
    const val LINK_PREFIX = "refugio://invite#"

    fun dumps(invite: Invite): ByteArray =
        Json.obj()
            .int("v", 1)
            .str("lid", B64u.encode(invite.lid))
            .str("srv", invite.srv)
            .str("qid", B64u.encode(invite.qid))
            .str("wtok", B64u.encode(invite.wtok))
            .str("ik", B64u.encode(invite.ik))
            .int("reg", invite.reg.toLong())
            .int("dev", invite.dev.toLong())
            .int("spk_id", invite.spkId.toLong())
            .str("spk", B64u.encode(invite.spk))
            .str("spk_sig", B64u.encode(invite.spkSig))
            .int("ky_id", invite.kyId.toLong())
            .str("ky", B64u.encode(invite.ky))
            .str("ky_sig", B64u.encode(invite.kySig))
            .int("opk_id", invite.opkId.toLong())
            .str("opk", B64u.encode(invite.opk))
            .str("alias", invite.alias)
            .int("exp", invite.exp)
            .render()
            .toByteArray(Charsets.UTF_8)

    fun loads(payload: ByteArray): Invite {
        val o = Json.parse(String(payload, Charsets.UTF_8))
        require(o.optInt("v", -1) == 1) { "versión no soportada" }
        val reg = o.getInt("reg")
        val dev = o.getInt("dev")
        require(reg in 1..16380) { "reg fuera de rango" }
        require(dev in 1..127) { "dev fuera de rango" }
        return Invite(
            lid = B64u.decode(o.getString("lid")),
            srv = o.getString("srv"),
            qid = B64u.decode(o.getString("qid")),
            wtok = B64u.decode(o.getString("wtok")),
            ik = B64u.decode(o.getString("ik")),
            reg = reg,
            dev = dev,
            spkId = o.getInt("spk_id"),
            spk = B64u.decode(o.getString("spk")),
            spkSig = B64u.decode(o.getString("spk_sig")),
            kyId = o.getInt("ky_id"),
            ky = B64u.decode(o.getString("ky")),
            kySig = B64u.decode(o.getString("ky_sig")),
            opkId = o.getInt("opk_id"),
            opk = B64u.decode(o.getString("opk")),
            alias = o.getString("alias"),
            exp = o.getLong("exp"),
        )
    }

    fun encodeLink(invite: Invite): String = LINK_PREFIX + B64u.encode(dumps(invite))

    fun parseLink(link: String): Invite {
        val t = link.trim()
        require(t.startsWith(LINK_PREFIX)) { "esquema de enlace inválido" }
        return loads(B64u.decode(t.substring(LINK_PREFIX.length)))
    }

    fun isExpired(invite: Invite, nowMs: Long = System.currentTimeMillis()): Boolean =
        nowMs / 1000 > invite.exp
}
