package com.hussein.startup

import android.content.ContentValues
import android.content.Context
import android.graphics.Typeface
import android.os.Build
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.style.BackgroundColorSpan
import android.text.style.StyleSpan
import android.util.Base64
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

// Folders are kept by note ID
fun Context.folderOf(id: Int): String =
    getSharedPreferences("folders", 0).getString("$id", "") ?: ""

fun Context.setFolder(id: Int, name: String) {
    val edit = getSharedPreferences("folders", 0).edit()
    if (name.isEmpty()) edit.remove("$id") else edit.putString("$id", name)
    edit.apply()
}

private fun MainActivity.ask(title: Int, password: Boolean, ok: (String) -> Unit) {
    val input = EditText(this)
    if (password) input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    AlertDialog.Builder(this).setTitle(title).setView(input)
        .setPositiveButton(android.R.string.ok) { _, _ -> ok(input.text.toString()) }
        .setNegativeButton(android.R.string.cancel, null).show()
}

private fun Context.folderNames(): List<String> =
    getSharedPreferences("folders", 0).all.values.map { it.toString() }.distinct().sorted()

fun MainActivity.pickFolder(onPick: (String) -> Unit) {
    val items = (listOf(getString(R.string.all_notes)) + folderNames()).toTypedArray()
    AlertDialog.Builder(this).setTitle(R.string.folders)
        .setItems(items) { _, i -> onPick(if (i == 0) "" else items[i]) }.show()
}

fun MainActivity.moveToFolder(note: Note) {
    val items = (listOf(getString(R.string.new_folder), getString(R.string.all_notes)) + folderNames()).toTypedArray()
    AlertDialog.Builder(this).setItems(items) { _, i ->
        if (i == 0) ask(R.string.new_folder, false) { setFolder(note.nodeID, it.trim()); loadNotes() }
        else {
            setFolder(note.nodeID, if (i == 1) "" else items[i])
            loadNotes()
        }
    }.show()
}

// Secret notes: the text is stored as "enc:" + base64(salt, iv, AES-GCM data)
fun isSecret(note: Note) = note.nodeDes.startsWith("enc:")

fun crypt(mode: Int, password: String, salt: ByteArray, iv: ByteArray, data: ByteArray): ByteArray {
    val spec = PBEKeySpec(password.toCharArray(), salt, 20000, 256)
    val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
    return cipher.doFinal(data)
}

private val MAGIC = "ENC1".toByteArray()

// Writes temp copies first, so a failure leaves the originals untouched
private fun MainActivity.cryptFiles(id: Int, password: String, lock: Boolean) {
    val files = photos(id) + listOf(audioFile(id)).filter { it.exists() }
    val done = ArrayList<Pair<java.io.File, java.io.File>>()
    files.forEach { file ->
        val data = file.readBytes()
        val locked = data.size > 32 && data.copyOfRange(0, 4).contentEquals(MAGIC)
        if (locked != lock) {
            val out = if (lock) {
                val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
                val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
                MAGIC + salt + iv + crypt(Cipher.ENCRYPT_MODE, password, salt, iv, data)
            } else crypt(Cipher.DECRYPT_MODE, password, data.copyOfRange(4, 20),
                data.copyOfRange(20, 32), data.copyOfRange(32, data.size))
            val temp = java.io.File(filesDir, "tmp_" + file.name)
            temp.writeBytes(out)
            done.add(temp to file)
        }
    }
    done.forEach { (temp, file) -> if (!temp.renameTo(file)) throw java.io.IOException(file.name) }
}

private fun MainActivity.setText(id: Int, text: String, title: String) {
    val v = ContentValues()
    v.put("Title", title)
    v.put("Description", text)
    db.update(id, v)
    loadNotes()
}

fun MainActivity.lockNote(note: Note) {
    if (Build.VERSION.SDK_INT < 19) return toast(R.string.failed)
    ask(R.string.password, true) { first ->
        if (first.length < 4) toast(R.string.short_password)
        else ask(R.string.repeat_password, true) { second ->
            if (first != second) toast(R.string.wrong_pin)
            else {
                val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
                val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
                val data = crypt(Cipher.ENCRYPT_MODE, first, salt, iv, ("\u0001" + note.nodeName + "\u0000" + note.nodeDes).toByteArray())
                try { cryptFiles(note.nodeID, first, true) }
                catch (e: Exception) { return@ask toast(R.string.failed) }
                historyFile(note.nodeID).delete()
                setText(note.nodeID, "enc:" + Base64.encodeToString(salt + iv + data, Base64.NO_WRAP), "🔒")
            }
        }
    }
}

// Shows the text; "remove lock" makes it editable again
fun MainActivity.openSecret(note: Note) = ask(R.string.password, true) { password ->
    try {
        val all = Base64.decode(note.nodeDes.substring(4), Base64.NO_WRAP)
        val secret = String(crypt(Cipher.DECRYPT_MODE, password,
            all.copyOfRange(0, 16), all.copyOfRange(16, 28), all.copyOfRange(28, all.size)))
        // Notes locked by older versions have no title inside
        val inside = secret.startsWith("\u0001")
        val title = if (inside) secret.substring(1).substringBefore('\u0000') else note.nodeName
        val plain = if (inside) secret.substringAfter('\u0000') else secret
        secure(true)
        val dialog = AlertDialog.Builder(this).setTitle(title).setMessage(plain)
            .setPositiveButton(android.R.string.ok, null)
            .setNeutralButton(R.string.unlock_note) { _, _ ->
                try {
                    cryptFiles(note.nodeID, password, false)
                    setText(note.nodeID, plain, title)
                } catch (e: Exception) {
                    toast(R.string.failed)
                }
            }
            .create()
        dialog.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        dialog.setOnDismissListener { secure(false) }
        dialog.show()
    } catch (e: Exception) {
        toast(R.string.wrong_pin)
    }
}

// **bold**, ~italic~, ==highlight==
fun format(text: String): CharSequence {
    val out = SpannableStringBuilder(text)
    val styles = listOf("\\*\\*" to 0, "~" to 1, "==" to 2)
    for ((mark, kind) in styles) {
        val regex = Regex("$mark(.+?)$mark")
        var m = regex.find(out)
        while (m != null) {
            val inner = out.subSequence(m.range.first, m.range.last + 1)
            val cut = if (kind == 1) 1 else 2
            val start = m.range.first
            out.replace(start, m.range.last + 1, inner.subSequence(cut, inner.length - cut))
            val span: Any = when (kind) {
                0 -> StyleSpan(Typeface.BOLD)
                1 -> StyleSpan(Typeface.ITALIC)
                else -> BackgroundColorSpan(0x66FFC107)
            }
            out.setSpan(span, start, start + inner.length - 2 * cut, 0)
            m = regex.find(out)
        }
    }
    return out
}

// Removes everything stored for a note that is deleted for good
fun MainActivity.purge(id: Int) {
    db.delete(id)
    photos(id).forEach { it.delete() }
    audioFile(id).delete()
    historyFile(id).delete()
    setArchived(id, false)
    setFolder(id, "")
    getSharedPreferences("reminders", 0).edit().remove("$id").apply()
    getSharedPreferences("trashed", 0).edit().remove("$id").apply()
}

// Trash is emptied 30 days after a note is moved there
fun MainActivity.cleanTrash() {
    val prefs = getSharedPreferences("trashed", 0)
    val now = System.currentTimeMillis()
    db.search("", false, true).forEach {
        val since = prefs.getLong("${it.nodeID}", 0)
        if (since == 0L) prefs.edit().putLong("${it.nodeID}", now).apply()
        else if (now - since > 30L * 24 * 60 * 60 * 1000) purge(it.nodeID)
    }
}

fun MainActivity.selectMany() {
    val notes = db.search("", false)
    if (notes.isEmpty()) return toast(R.string.no_notes)
    val names = notes.map { it.nodeName.ifEmpty { if (isSecret(it)) "🔒" else it.nodeDes.take(30) } }
    val on = BooleanArray(notes.size)
    AlertDialog.Builder(this).setTitle(R.string.select)
        .setMultiChoiceItems(names.toTypedArray(), on) { _, i, v -> on[i] = v }
        .setPositiveButton(android.R.string.ok) { _, _ ->
            val chosen = notes.filterIndexed { i, _ -> on[i] }
            if (chosen.isNotEmpty()) actOn(chosen)
        }
        .setNegativeButton(android.R.string.cancel, null).show()
}

private fun MainActivity.actOn(chosen: List<Note>) {
    val actions = arrayOf(getString(R.string.delete), getString(R.string.color), getString(R.string.share))
    AlertDialog.Builder(this).setItems(actions) { _, w ->
        when (w) {
            0 -> chosen.forEach { setFlag(it, "Deleted", 1) }
            1 -> AlertDialog.Builder(this).setItems(R.array.color_names) { _, c ->
                chosen.forEach { setFlag(it, "Color", colorValues[c]) }
            }.show()
            else -> {
                val text = chosen.filter { !isSecret(it) }
                    .joinToString("\n\n---\n\n") { it.nodeName + "\n" + format(it.nodeDes).toString() }
                val send = android.content.Intent(android.content.Intent.ACTION_SEND)
                send.type = "text/plain"
                send.putExtra(android.content.Intent.EXTRA_TEXT, text)
                startActivity(android.content.Intent.createChooser(send, getString(R.string.share)))
            }
        }
    }.show()
}
