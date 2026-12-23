/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * Calculator history.
 *
 * Primary storage is the very same SQLite database the previous version used
 * (`Expressions.db`, table `expressions`, columns `_id/expression/flags/timeStamp`), so upgrading
 * the application preserves the user's history and downgrading also works.  A parallel,
 * human-editable table (`history_entries`) stores the modern presentation data (expression text,
 * result text, timestamp) and is populated lazily by decoding legacy rows.
 *
 * There is intentionally no network usage, no logging of user expressions and no export of data
 * unless the user explicitly requests it from the UI.
 */
package es.arena.stealthcalc.calculator

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.provider.BaseColumns

data class HistoryEntry(
    val id: Long,
    val expression: String,
    val result: String,
    val timestamp: Long,
    val exact: Boolean = false,
    val pinned: Boolean = false,
)

class HistoryRepository(context: Context) {

    private val helper = HistoryDbHelper(context.applicationContext)

    fun loadAll(limit: Int = 500): List<HistoryEntry> = try {
        helper.readableDatabase.query(
            HistoryDbHelper.TABLE_HISTORY, null, null, null, null, null,
            "${HistoryDbHelper.COL_TIMESTAMP} DESC", limit.toString()
        ).use { c ->
            val out = ArrayList<HistoryEntry>(c.count)
            val idIdx = c.getColumnIndexOrThrow(BaseColumns._ID)
            val exprIdx = c.getColumnIndexOrThrow(HistoryDbHelper.COL_EXPRESSION)
            val resIdx = c.getColumnIndexOrThrow(HistoryDbHelper.COL_RESULT)
            val tsIdx = c.getColumnIndexOrThrow(HistoryDbHelper.COL_TIMESTAMP)
            val exactIdx = c.getColumnIndexOrThrow(HistoryDbHelper.COL_EXACT)
            val pinnedIdx = c.getColumnIndexOrThrow(HistoryDbHelper.COL_PINNED)
            while (c.moveToNext()) {
                out.add(
                    HistoryEntry(
                        id = c.getLong(idIdx),
                        expression = c.getString(exprIdx) ?: "",
                        result = c.getString(resIdx) ?: "",
                        timestamp = c.getLong(tsIdx),
                        exact = c.getInt(exactIdx) != 0,
                        pinned = c.getInt(pinnedIdx) != 0
                    )
                )
            }
            out
        }
    } catch (_: Exception) {
        // A corrupt history must never prevent the calculator from starting.
        emptyList()
    }

    fun add(entry: HistoryEntry): HistoryEntry = try {
        val values = ContentValues().apply {
            put(HistoryDbHelper.COL_EXPRESSION, entry.expression)
            put(HistoryDbHelper.COL_RESULT, entry.result)
            put(HistoryDbHelper.COL_TIMESTAMP, if (entry.timestamp > 0) entry.timestamp else System.currentTimeMillis())
            put(HistoryDbHelper.COL_EXACT, if (entry.exact) 1 else 0)
            put(HistoryDbHelper.COL_PINNED, if (entry.pinned) 1 else 0)
        }
        val db = helper.writableDatabase
        val id = db.insert(HistoryDbHelper.TABLE_HISTORY, null, values)
        // Mirror into the legacy table so that the previous versions can read the history too.
        mirrorToLegacyTable(db, entry)
        entry.copy(id = id)
    } catch (_: Exception) {
        entry
    }

    /** Writes the legacy-compatible row (`expressions`) for backwards compatibility. */
    private fun mirrorToLegacyTable(db: SQLiteDatabase, entry: HistoryEntry) {
        try {
            if (!tableExists(db, HistoryDbHelper.TABLE_LEGACY)) return
            val codec = EngineExpressionCodec
            val values = ContentValues().apply {
                put("expression", codec.encode(entry.expression))
                put("flags", 0) // degree mode flag; history display does not depend on it
                put("timeStamp", if (entry.timestamp > 0) entry.timestamp else System.currentTimeMillis())
            }
            db.insert(HistoryDbHelper.TABLE_LEGACY, null, values)
        } catch (_: Exception) {
            // Mirroring is best-effort by design.
        }
    }

    private fun tableExists(db: SQLiteDatabase, table: String): Boolean =
        db.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name=?", arrayOf(table)).use { it.moveToFirst() }

    /** Imports rows written by the previous application into the modern table. */
    fun importLegacyIfNeeded(): Int {
        return try {
            val db = helper.writableDatabase
            if (!tableExists(db, HistoryDbHelper.TABLE_LEGACY)) return 0
            val count = db.rawQuery("SELECT COUNT(*) FROM ${HistoryDbHelper.TABLE_LEGACY}", null).use {
                if (it.moveToFirst()) it.getLong(0) else 0L
            }
            if (count <= 0L) return 0
            val existing = db.rawQuery("SELECT COUNT(*) FROM ${HistoryDbHelper.TABLE_HISTORY}", null).use {
                if (it.moveToFirst()) it.getLong(0) else 0L
            }
            if (existing > 0L) return 0
            val rows = db.rawQuery(
                "SELECT expression, timeStamp FROM ${HistoryDbHelper.TABLE_LEGACY} WHERE _id > 0 ORDER BY timeStamp ASC LIMIT 2000",
                null
            )
            var imported = 0
            rows.use { c ->
                while (c.moveToNext()) {
                    val bytes = c.getBlob(0) ?: continue
                    val text = EngineExpressionCodec.decode(bytes)
                    if (text.isBlank()) continue
                    val values = ContentValues().apply {
                        put(HistoryDbHelper.COL_EXPRESSION, text)
                        put(HistoryDbHelper.COL_RESULT, "")
                        put(HistoryDbHelper.COL_TIMESTAMP, c.getLong(1))
                        put(HistoryDbHelper.COL_EXACT, 0)
                        put(HistoryDbHelper.COL_PINNED, 0)
                    }
                    db.insert(HistoryDbHelper.TABLE_HISTORY, null, values)
                    imported++
                }
            }
            imported
        } catch (_: Exception) {
            0
        }
    }

    fun delete(id: Long) {
        try { helper.writableDatabase.delete(HistoryDbHelper.TABLE_HISTORY, "${BaseColumns._ID}=?", arrayOf(id.toString())) } catch (_: Exception) { }
    }

    fun clear() {
        try { helper.writableDatabase.delete(HistoryDbHelper.TABLE_HISTORY, null, null) } catch (_: Exception) { }
    }

    fun setPinned(id: Long, pinned: Boolean) {
        try {
            val values = ContentValues().apply { put(HistoryDbHelper.COL_PINNED, if (pinned) 1 else 0) }
            helper.writableDatabase.update(HistoryDbHelper.TABLE_HISTORY, values, "${BaseColumns._ID}=?", arrayOf(id.toString()))
        } catch (_: Exception) { }
    }

    fun togglePin(id: Long): Boolean = try {
        val db = helper.writableDatabase
        var nowPinned = false
        db.rawQuery("SELECT ${HistoryDbHelper.COL_PINNED} FROM ${HistoryDbHelper.TABLE_HISTORY} WHERE ${BaseColumns._ID} = ?", arrayOf(id.toString())).use { c ->
            if (c.moveToFirst()) nowPinned = c.getInt(0) == 0
        }
        setPinned(id, nowPinned)
        nowPinned
    } catch (_: Exception) {
        false
    }

    fun count(): Int = try {
        helper.readableDatabase.rawQuery("SELECT COUNT(*) FROM ${HistoryDbHelper.TABLE_HISTORY}", null).use {
            if (it.moveToFirst()) it.getInt(0) else 0
        }
    } catch (_: Exception) {
        0
    }

    fun search(query: String): List<HistoryEntry> {
        if (query.isBlank()) return loadAll()
        val q = "%$query%"
        return try {
            helper.readableDatabase.query(
                HistoryDbHelper.TABLE_HISTORY, null, "${HistoryDbHelper.COL_EXPRESSION} LIKE ? OR ${HistoryDbHelper.COL_RESULT} LIKE ?",
                arrayOf(q, q), null, null, "${HistoryDbHelper.COL_TIMESTAMP} DESC", "500"
            ).use { c ->
                val out = ArrayList<HistoryEntry>()
                while (c.moveToNext()) {
                    out.add(
                        HistoryEntry(
                            c.getLong(c.getColumnIndexOrThrow(BaseColumns._ID)),
                            c.getString(c.getColumnIndexOrThrow(HistoryDbHelper.COL_EXPRESSION)) ?: "",
                            c.getString(c.getColumnIndexOrThrow(HistoryDbHelper.COL_RESULT)) ?: "",
                            c.getLong(c.getColumnIndexOrThrow(HistoryDbHelper.COL_TIMESTAMP)),
                            c.getInt(c.getColumnIndexOrThrow(HistoryDbHelper.COL_EXACT)) != 0,
                            c.getInt(c.getColumnIndexOrThrow(HistoryDbHelper.COL_PINNED)) != 0
                        )
                    )
                }
                out
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun close() = helper.close()

    companion object {
        const val DB_NAME = "Expressions.db"
    }
}

internal class HistoryDbHelper(context: Context) : SQLiteOpenHelper(context, HistoryRepository.DB_NAME, null, VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        createModernTable(db)
        createLegacyTable(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            createModernTable(db)
            createLegacyTable(db)
        }
    }

    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Never destroy data on downgrade; the legacy table layout is unchanged since v1.
    }

    private fun createModernTable(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS $TABLE_HISTORY (
                ${BaseColumns._ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_EXPRESSION TEXT NOT NULL,
                $COL_RESULT TEXT NOT NULL DEFAULT '',
                $COL_TIMESTAMP INTEGER NOT NULL,
                $COL_EXACT INTEGER NOT NULL DEFAULT 0,
                $COL_PINNED INTEGER NOT NULL DEFAULT 0)"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS history_ts ON $TABLE_HISTORY ($COL_TIMESTAMP)")
    }

    /** Table layout written by the previous application (must stay byte-compatible). */
    private fun createLegacyTable(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS $TABLE_LEGACY (
                ${BaseColumns._ID} INTEGER PRIMARY KEY,
                expression BLOB,
                flags INTEGER,
                timeStamp INTEGER)"""
        )
    }

    companion object {
        const val VERSION = 2
        const val TABLE_HISTORY = "history_entries"
        const val TABLE_LEGACY = "expressions"
        const val COL_EXPRESSION = "expression"
        const val COL_RESULT = "result"
        const val COL_TIMESTAMP = "timestamp"
        const val COL_EXACT = "exact_result"
        const val COL_PINNED = "pinned"
    }
}
