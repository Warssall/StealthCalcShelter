package org.refugio.messenger.db

import android.content.Context
import android.database.Cursor
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.io.File

/**
 * Base de datos local cifrada con SQLCipher (AES-256). Toda la información en
 * reposo (mensajes, contactos, sesiones, adjuntos indexados) vive aquí.
 * La clave de la base (DEK) la gestiona [org.refugio.messenger.security.Vault]
 * y nunca se almacena en claro.
 */
class Db private constructor(private val sql: SQLiteDatabase) {

    companion object {
        private var loaded = false

        private fun loadLibs() {
            if (!loaded) {
                System.loadLibrary("sqlcipher")
                loaded = true
            }
        }

        fun open(context: Context, password: ByteArray, name: String = "refugio.db"): Db {
            loadLibs()
            val file = File(context.filesDir.parentFile, "databases/$name")
            file.parentFile?.mkdirs()
            val db = SQLiteDatabase.openOrCreateDatabase(file, password, null, null, null)
            db.execSQL("PRAGMA foreign_keys=ON")
            migrate(db)
            return Db(db)
        }

        private fun migrate(db: SQLiteDatabase) {
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS kvblob(
                    domain TEXT NOT NULL, k TEXT NOT NULL, v BLOB NOT NULL,
                    PRIMARY KEY(domain, k))"""
            )
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS contacts(
                    id INTEGER PRIMARY KEY AUTOINCREMENT, addr TEXT NOT NULL UNIQUE,
                    alias TEXT NOT NULL, avatar BLOB, blocked INTEGER NOT NULL DEFAULT 0,
                    safety_ok INTEGER NOT NULL DEFAULT 0, created INTEGER NOT NULL)"""
            )
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS queues(
                    contact_id INTEGER NOT NULL, role TEXT NOT NULL,
                    srv TEXT NOT NULL, qid BLOB NOT NULL, wtok BLOB NOT NULL, rtok BLOB,
                    PRIMARY KEY(contact_id, role))"""
            )
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS conversations(
                    id TEXT PRIMARY KEY, kind TEXT NOT NULL, contact_id INTEGER,
                    gid TEXT, title TEXT NOT NULL, last_ts INTEGER NOT NULL DEFAULT 0,
                    unread INTEGER NOT NULL DEFAULT 0, pinned INTEGER NOT NULL DEFAULT 0,
                    archived INTEGER NOT NULL DEFAULT 0, draft TEXT, muted INTEGER NOT NULL DEFAULT 0)"""
            )
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS messages(
                    id TEXT PRIMARY KEY, conv_id TEXT NOT NULL, sender TEXT NOT NULL,
                    body TEXT, kind TEXT NOT NULL, ts INTEGER NOT NULL, reply_to TEXT,
                    status TEXT NOT NULL DEFAULT 'sent', ttl INTEGER, expires INTEGER,
                    once INTEGER NOT NULL DEFAULT 0, seen INTEGER NOT NULL DEFAULT 0,
                    deleted INTEGER NOT NULL DEFAULT 0)"""
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS messages_conv ON messages(conv_id, ts)")
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS attachments(
                    id TEXT PRIMARY KEY, msg_id TEXT NOT NULL, name TEXT NOT NULL,
                    mime TEXT NOT NULL, size INTEGER NOT NULL, sha256 BLOB NOT NULL,
                    srv TEXT NOT NULL, bid BLOB NOT NULL, btok BLOB NOT NULL,
                    fkey BLOB NOT NULL, thumb BLOB, dur INTEGER, path TEXT,
                    state TEXT NOT NULL DEFAULT 'remote')"""
            )
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS groups(
                    gid TEXT PRIMARY KEY, name TEXT NOT NULL, dist TEXT NOT NULL,
                    created INTEGER NOT NULL)"""
            )
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS group_members(
                    gid TEXT NOT NULL, addr TEXT NOT NULL, role TEXT NOT NULL DEFAULT 'member',
                    PRIMARY KEY(gid, addr))"""
            )
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS invites(
                    lid TEXT PRIMARY KEY, srv TEXT NOT NULL, qid BLOB NOT NULL,
                    wtok BLOB NOT NULL, rtok BLOB NOT NULL, link TEXT NOT NULL,
                    created INTEGER NOT NULL, expires INTEGER NOT NULL,
                    revoked INTEGER NOT NULL DEFAULT 0)"""
            )
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS receipts(
                    msg_id TEXT NOT NULL, kind TEXT NOT NULL, ts INTEGER NOT NULL,
                    PRIMARY KEY(msg_id, kind))"""
            )
        }
    }

    fun exec(sqlText: String) = sql.execSQL(sqlText)

    fun raw(): SQLiteDatabase = sql

    fun query(sqlText: String, args: Array<String>): Cursor = sql.rawQuery(sqlText, args)

    fun close() {
        sql.close()
    }

    val isOpen: Boolean get() = sql.isOpen
}
