package com.roamly.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONObject

/** Local cache and durable outbox. Pending rows remain until the server confirms sync. */
class OfflineStore(context: Context) : SQLiteOpenHelper(context, "roamly.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE places_cache(id TEXT PRIMARY KEY, payload TEXT NOT NULL, updated_at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE outbox(id INTEGER PRIMARY KEY AUTOINCREMENT, table_name TEXT NOT NULL, payload TEXT NOT NULL, created_at INTEGER NOT NULL, attempts INTEGER NOT NULL DEFAULT 0)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun cachePlace(id: String, payload: JSONObject) {
        val values = ContentValues().apply { put("id", id); put("payload", payload.toString()); put("updated_at", System.currentTimeMillis()) }
        writableDatabase.insertWithOnConflict("places_cache", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }
    fun cachedPlaces(): List<JSONObject> {
        val rows = readableDatabase.rawQuery("SELECT payload FROM places_cache ORDER BY updated_at DESC", null)
        return rows.use { cursor -> buildList { while (cursor.moveToNext()) add(JSONObject(cursor.getString(0))) } }
    }
    fun enqueue(table: String, payload: JSONObject) {
        val values = ContentValues().apply { put("table_name", table); put("payload", payload.toString()); put("created_at", System.currentTimeMillis()) }
        writableDatabase.insert("outbox", null, values)
    }
    fun pending(): List<PendingWrite> {
        val cursor = readableDatabase.rawQuery("SELECT id,table_name,payload FROM outbox ORDER BY id", null)
        return cursor.use { c -> buildList { while (c.moveToNext()) add(PendingWrite(c.getLong(0), c.getString(1), JSONObject(c.getString(2)))) } }
    }
    fun markSynced(id: Long) { writableDatabase.delete("outbox", "id=?", arrayOf(id.toString())) }
    fun markFailed(id: Long) { writableDatabase.execSQL("UPDATE outbox SET attempts=attempts+1 WHERE id=?", arrayOf(id)) }
}
data class PendingWrite(val id: Long, val table: String, val payload: JSONObject)
