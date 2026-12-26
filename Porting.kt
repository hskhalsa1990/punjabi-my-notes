package com.hussein.startup

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.text.SpannableStringBuilder
import android.text.style.BackgroundColorSpan
import androidx.appcompat.app.AlertDialog

const val PICK_EXPORT = 8
const val PICK_IMPORT = 9
private const val SPLIT = "\n\n---\n\n"
private var markdown = true

fun Context.isArchived(id: Int): Boolean = getSharedPreferences("archive", 0).contains("$id")

fun Context.setArchived(id: Int, on: Boolean) {
    val edit = getSharedPreferences("archive", 0).edit()
    if (on) edit.putBoolean("$id", true) else edit.remove("$id")
    edit.apply()
}

fun highlight(text: CharSequence, query: String): CharSequence {
    if (query.isEmpty()) return text
    val out = SpannableStringBuilder(text)
    var at = text.toString().indexOf(query, 0, true)
    while (at >= 0) {
        out.setSpan(BackgroundColorSpan(0x99FF9800.toInt()), at, at + query.length, 0)
        at = text.toString().indexOf(query, at + query.length, true)
    }
    return out
}

// Starts the preview near the first match so it can be seen
fun snippet(text: CharSequence, query: String): CharSequence {
    val at = if (query.isEmpty()) -1 else text.toString().indexOf(query, 0, true)
    return if (at > 80) SpannableStringBuilder("…").append(text.subSequence(at - 30, text.length)) else text
}

fun MainActivity.exportNotes() {
    if (Build.VERSION.SDK_INT < 19) return toast(R.string.failed)
    AlertDialog.Builder(this).setItems(arrayOf("Markdown (.md)", "Text (.txt)")) { _, w ->
        markdown = w == 0
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
        i.type = if (markdown) "text/markdown" else "text/plain"
        i.putExtra(Intent.EXTRA_TITLE, if (markdown) "notes.md" else "notes.txt")
        startActivityForResult(i, PICK_EXPORT)
    }.show()
}

// Locked notes are left out; the exported file is not encrypted
fun MainActivity.writeExport(uri: Uri) {
    try {
        val text = db.search("", true).filter { !isSecret(it) }.joinToString(SPLIT) {
            (if (markdown) "# " else "") + it.nodeName + "\n\n" + it.nodeDes
        }
        contentResolver.openOutputStream(uri)!!.use { it.write(text.toByteArray()) }
        toast(R.string.done)
    } catch (e: Exception) {
        toast(R.string.failed)
    }
}

fun MainActivity.importNotes() {
    val i = Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE)
    i.type = "*/*"
    startActivityForResult(i, PICK_IMPORT)
}

fun MainActivity.readImport(uri: Uri) {
    try {
        val bytes = contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        if (bytes.size > 2000000 || bytes.contains(0.toByte())) return toast(R.string.failed)
        String(bytes).replace("\r\n", "\n").split(SPLIT).filter { it.isNotBlank() }.forEach { part ->
            val lines = part.trim().lines()
            val values = ContentValues()
            values.put("Title", lines.first().removePrefix("# ").take(100))
            values.put("Description", lines.drop(1).joinToString("\n").trim())
            values.put("Updated", System.currentTimeMillis())
            db.insert(values)
        }
        loadNotes()
        toast(R.string.done)
    } catch (e: Exception) {
        toast(R.string.failed)
    }
}
