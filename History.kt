package com.hussein.startup

import android.content.ContentValues
import android.content.Context
import androidx.appcompat.app.AlertDialog
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.DateFormat
import java.util.Date

fun Context.historyFile(id: Int) = File(filesDir, "hist_$id")

private fun Context.versions(id: Int): JSONArray = try {
    JSONArray(historyFile(id).readText())
} catch (e: Exception) {
    JSONArray()
}

// Keeps the last 10 versions; locked notes are never stored
fun Context.keepVersion(note: Note) {
    if (isSecret(note)) return
    val old = versions(note.nodeID)
    val all = JSONArray()
    for (i in maxOf(0, old.length() - 9) until old.length()) all.put(old.get(i))
    all.put(JSONObject().put("t", note.updated).put("title", note.nodeName).put("des", note.nodeDes))
    historyFile(note.nodeID).writeText(all.toString())
}

fun MainActivity.showHistory(note: Note) {
    val all = versions(note.nodeID)
    if (all.length() == 0) return toast(R.string.no_history)
    val list = (all.length() - 1 downTo 0).map { all.getJSONObject(it) }
    val format = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    val names = list.map { format.format(Date(it.getLong("t"))) + "  " + it.getString("title") }
    AlertDialog.Builder(this).setTitle(R.string.history)
        .setItems(names.toTypedArray()) { _, i ->
            val version = list[i]
            AlertDialog.Builder(this).setTitle(version.getString("title")).setMessage(version.getString("des"))
                .setPositiveButton(R.string.restore) { _, _ ->
                    keepVersion(note)
                    val v = ContentValues()
                    v.put("Title", version.getString("title"))
                    v.put("Description", version.getString("des"))
                    v.put("Updated", System.currentTimeMillis())
                    db.update(note.nodeID, v)
                    loadNotes()
                }
                .setNegativeButton(android.R.string.cancel, null).show()
        }.show()
}
