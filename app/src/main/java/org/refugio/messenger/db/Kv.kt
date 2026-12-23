package org.refugio.messenger.db

import java.util.concurrent.ConcurrentHashMap

/**
 * Almacén clave-valor de blobs (usado por el almacén del protocolo Signal).
 * Dos implementaciones: SQLCipher (producción) y memoria (pruebas JVM).
 */
interface KvStore {
    fun get(domain: String, key: String): ByteArray?
    fun put(domain: String, key: String, value: ByteArray)
    fun del(domain: String, key: String)
    fun keys(domain: String): List<String>
}

class MemoryKv : KvStore {
    private val map = ConcurrentHashMap<String, ByteArray>()

    override fun get(domain: String, key: String): ByteArray? = map["$domain/$key"]
    override fun put(domain: String, key: String, value: ByteArray) {
        map["$domain/$key"] = value
    }
    override fun del(domain: String, key: String) {
        map.remove("$domain/$key")
    }
    override fun keys(domain: String): List<String> =
        map.keys.filter { it.startsWith("$domain/") }.map { it.substring(domain.length + 1) }
}

class DbKv(private val db: Db) : KvStore {
    override fun get(domain: String, key: String): ByteArray? {
        db.query("SELECT v FROM kvblob WHERE domain=? AND k=?", arrayOf(domain, key)).use { c ->
            return if (c.moveToFirst()) c.getBlob(0) else null
        }
    }

    override fun put(domain: String, key: String, value: ByteArray) {
        db.raw().execSQL(
            "INSERT OR REPLACE INTO kvblob(domain,k,v) VALUES (?,?,?)",
            arrayOf(domain, key, value),
        )
    }

    override fun del(domain: String, key: String) {
        db.raw().execSQL("DELETE FROM kvblob WHERE domain=? AND k=?", arrayOf(domain, key))
    }

    override fun keys(domain: String): List<String> {
        val out = mutableListOf<String>()
        db.query("SELECT k FROM kvblob WHERE domain=?", arrayOf(domain)).use { c ->
            while (c.moveToNext()) out.add(c.getString(0))
        }
        return out
    }
}
