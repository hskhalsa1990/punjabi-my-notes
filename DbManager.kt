package com.hussein.startup

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class DbManager(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "MyNotes", null, 3) {

    private val table = "Notes"

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS $table (ID INTEGER PRIMARY KEY, Title TEXT, " +
                "Description TEXT, Pinned INTEGER NOT NULL DEFAULT 0, " +
                "Updated INTEGER NOT NULL DEFAULT 0, Color INTEGER NOT NULL DEFAULT 0, " +
                "Deleted INTEGER NOT NULL DEFAULT 0)"
        )
    }

    // Add the new columns without losing existing notes
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE $table ADD COLUMN Pinned INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE $table ADD COLUMN Updated INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE $table ADD COLUMN Color INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE $table ADD COLUMN Deleted INTEGER NOT NULL DEFAULT 0")
        }
    }

    fun insert(values: ContentValues): Long = writableDatabase.insert(table, null, values)

    fun update(id: Int, values: ContentValues): Int =
        writableDatabase.update(table, values, "ID=?", arrayOf(id.toString()))

    fun delete(id: Int): Int =
        writableDatabase.delete(table, "ID=?", arrayOf(id.toString()))

    fun search(text: String, byTitle: Boolean, trash: Boolean = false): List<Note> {
        val order = if (byTitle) "Title COLLATE NOCASE" else "Updated DESC, ID DESC"
        val like = "%$text%"
        val notes = ArrayList<Note>()
        readableDatabase.query(
            table, arrayOf("ID", "Title", "Description", "Pinned", "Updated", "Color"),
            "Deleted = ? AND (Title LIKE ? OR Description LIKE ?)",
            arrayOf(if (trash) "1" else "0", like, like),
            null, null, "Pinned DESC, $order"
        ).use { c ->
            while (c.moveToNext()) {
                notes.add(
                    Note(c.getInt(0), c.getString(1) ?: "", c.getString(2) ?: "",
                        c.getInt(3) == 1, c.getLong(4), c.getInt(5))
                )
            }
        }
        return notes
    }
}
