package com.roamly.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONObject

/** User-scoped local cache and durable outbox. */
class OfflineStore(context: Context) : SQLiteOpenHelper(context, "roamly.db", null, 2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE places_cache(user_id TEXT NOT NULL, id TEXT NOT NULL, payload TEXT NOT NULL, updated_at INTEGER NOT NULL, PRIMARY KEY(user_id,id))")
        db.execSQL("CREATE TABLE outbox(id INTEGER PRIMARY KEY AUTOINCREMENT, user_id TEXT NOT NULL, table_name TEXT NOT NULL, payload TEXT NOT NULL, created_at INTEGER NOT NULL, attempts INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE INDEX outbox_user_id_idx ON outbox(user_id,id)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS places_cache")
        db.execSQL("DROP TABLE IF EXISTS outbox")
        onCreate(db)
    }

    fun cachePlace(userId: String, id: String, payload: JSONObject) {
        val values = ContentValues().apply {
            put("user_id", userId); put("id", id); put("payload", payload.toString()); put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("places_cache", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }
    fun cachedPlaces(userId: String): List<JSONObject> {
        val rows = readableDatabase.rawQuery("SELECT payload FROM places_cache WHERE user_id=? ORDER BY updated_at DESC", arrayOf(userId))
        return rows.use { cursor -> buildList { while (cursor.moveToNext()) add(JSONObject(cursor.getString(0))) } }
    }
    fun enqueue(table: String, payload: JSONObject, userId: String = payload.optString("user_id").ifBlank {
        payload.optString("created_by").ifBlank { payload.optString("owner_id").ifBlank { payload.optString("actor_id") } }
    }) {
        require(userId.isNotBlank()) { "Offline writes must be linked to a signed-in user." }
        val values = ContentValues().apply {
            put("user_id", userId); put("table_name", table); put("payload", payload.toString()); put("created_at", System.currentTimeMillis())
        }
        writableDatabase.insert("outbox", null, values)
    }
    fun pending(userId: String): List<PendingWrite> {
        val cursor = readableDatabase.rawQuery("SELECT id,table_name,payload FROM outbox WHERE user_id=? ORDER BY id", arrayOf(userId))
        return cursor.use { c -> buildList { while (c.moveToNext()) add(PendingWrite(c.getLong(0), c.getString(1), JSONObject(c.getString(2)))) } }
    }
    fun markSynced(id: Long) { writableDatabase.delete("outbox", "id=?", arrayOf(id.toString())) }
    fun markFailed(id: Long) { writableDatabase.execSQL("UPDATE outbox SET attempts=attempts+1 WHERE id=?", arrayOf(id)) }
}
data class PendingWrite(val id: Long, val table: String, val payload: JSONObject)
