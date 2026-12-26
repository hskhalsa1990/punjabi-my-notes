package com.hussein.startup

import android.app.*
import android.content.*
import android.hardware.fingerprint.FingerprintManager
import android.net.Uri
import android.os.CancellationSignal
import android.os.Build
import android.text.InputType
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Calendar
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

const val PICK_SAVE = 1
const val PICK_RESTORE = 2
var unlocked = false
private var leftAt = 0L
private var lockDialog: AlertDialog? = null

fun markLeft() { if (unlocked) leftAt = android.os.SystemClock.elapsedRealtime() }

fun Context.mustLock(): Boolean = getSharedPreferences("app", 0).contains("pin") &&
    (!unlocked || android.os.SystemClock.elapsedRealtime() - leftAt > 60000)

fun MainActivity.toast(id: Int) = Toast.makeText(this, id, Toast.LENGTH_LONG).show()

// Backup and restore (JSON file)
fun MainActivity.pickBackupFile(save: Boolean) {
    if (save && Build.VERSION.SDK_INT < 19) return toast(R.string.failed)
    val i = Intent(if (save) Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_GET_CONTENT)
    i.addCategory(Intent.CATEGORY_OPENABLE)
    i.type = if (save) "application/zip" else "*/*"
    if (save) i.putExtra(Intent.EXTRA_TITLE, "notes-backup.zip")
    startActivityForResult(i, if (save) PICK_SAVE else PICK_RESTORE)
}

fun MainActivity.writeBackup(uri: Uri) {
    try {
        val all = JSONArray()
        val files = ArrayList<java.io.File>()
        db.search("", false).forEach {
            all.put(JSONObject().put("ID", it.nodeID).put("Title", it.nodeName)
                .put("Description", it.nodeDes).put("Pinned", if (it.pinned) 1 else 0)
                .put("Folder", folderOf(it.nodeID)).put("Color", it.color).put("Updated", it.updated)
                .put("Archived", isArchived(it.nodeID))
                .put("Reminder", getSharedPreferences("reminders", 0).getString("${it.nodeID}", "")))
            files.addAll(photos(it.nodeID))
            if (audioFile(it.nodeID).exists()) files.add(audioFile(it.nodeID))
        }
        val buffer = java.io.ByteArrayOutputStream()
        ZipOutputStream(buffer).use { zip ->
            zip.putNextEntry(ZipEntry("notes.json"))
            zip.write(all.toString().toByteArray())
            files.forEach { file ->
                zip.putNextEntry(ZipEntry(file.name))
                file.inputStream().use { it.copyTo(zip) }
            }
        }
        val password = backupPassword()
        val data = buffer.toByteArray()
        val out = if (password.isEmpty()) data else {
            val salt = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }
            val iv = ByteArray(12).also { java.security.SecureRandom().nextBytes(it) }
            BACKUP_MAGIC + salt + iv + crypt(javax.crypto.Cipher.ENCRYPT_MODE, password, salt, iv, data)
        }
        contentResolver.openOutputStream(uri)!!.use { it.write(out) }
        toast(R.string.done)
    } catch (e: Throwable) {
        toast(R.string.failed)
    }
}

// notes.json is the first entry; attachments follow and get the new note IDs
fun MainActivity.readBackup(uri: Uri) {
    try {
        val data = contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        if (data.size < 32 || !data.copyOfRange(0, 4).contentEquals(BACKUP_MAGIC)) return readZip(data)
        askPassword(R.string.backup_password) { password ->
            try {
                readZip(crypt(javax.crypto.Cipher.DECRYPT_MODE, password, data.copyOfRange(4, 20),
                    data.copyOfRange(20, 32), data.copyOfRange(32, data.size)))
            } catch (e: Throwable) {
                toast(R.string.wrong_pin)
            }
        }
    } catch (e: Throwable) {
        toast(R.string.failed)
    }
}

private fun MainActivity.readZip(data: ByteArray) {
    try {
        val ids = HashMap<String, Int>()
        val have = HashMap<Pair<String, String>, Int>()
        db.search("", false).forEach { have[it.nodeName to it.nodeDes] = it.nodeID }
        ZipInputStream(data.inputStream()).use { zip ->
            var entry = zip.nextEntry ?: throw java.io.IOException("not a backup")
            while (true) {
                if (entry.name == "notes.json") {
                    val all = JSONArray(zip.readBytes().toString(Charsets.UTF_8))
                    for (n in 0 until all.length()) {
                        val o = all.getJSONObject(n)
                        val key = o.getString("Title") to o.getString("Description")
                        val newId = have[key] ?: run {
                            val v = ContentValues()
                            v.put("Title", key.first)
                            v.put("Description", key.second)
                            v.put("Pinned", o.optInt("Pinned"))
                            v.put("Color", o.optInt("Color"))
                            v.put("Updated", o.optLong("Updated"))
                            db.insert(v).toInt().also { setFolder(it, o.optString("Folder")) }
                        }
                        ids[o.getString("ID")] = newId
                        restoreReminder(newId, o.optString("Reminder"))
                        if (o.optBoolean("Archived")) setArchived(newId, true)
                    }
                } else {
                    // Only names like photo_5_123 or audio_5 are accepted
                    val m = Regex("(photo|audio)_(\\d+)(_\\d+)?").matchEntire(entry.name)
                    val id = m?.let { ids[it.groupValues[2]] }
                    if (m != null && id != null) {
                        val target = java.io.File(filesDir, "${m.groupValues[1]}_$id${m.groupValues[3]}")
                        if (!target.exists()) target.outputStream().use { zip.copyTo(it) }
                    }
                }
                entry = zip.nextEntry ?: break
            }
        }
        loadNotes()
        toast(R.string.done)
    } catch (e: Exception) {
        toast(R.string.failed)
    }
}

// Tags are #words written inside a note
fun MainActivity.pickTag(onPick: (String) -> Unit) {
    val tags = db.search("", true)
        .flatMap { (it.nodeName + " " + it.nodeDes).split(Regex("\\s+")) }
        .filter { it.length > 1 && it.startsWith("#") }.distinct()
    val items = (listOf(getString(R.string.all_notes)) + tags).toTypedArray()
    AlertDialog.Builder(this)
        .setTitle(R.string.tags)
        .setItems(items) { _, w -> onPick(if (w == 0) "" else items[w]) }
        .show()
}

// Each line of the note becomes a tickable item
fun MainActivity.checklist(note: Note) {
    val lines = note.nodeDes.lines().filter { it.isNotBlank() }
    val text = lines.map { it.removePrefix("[x] ").removePrefix("[ ] ") }.toTypedArray()
    val done = BooleanArray(lines.size) { lines[it].startsWith("[x] ") }
    AlertDialog.Builder(this)
        .setTitle(R.string.checklist)
        .setMultiChoiceItems(text, done) { _, i, on -> done[i] = on }
        .setPositiveButton(android.R.string.ok) { _, _ ->
            val v = ContentValues()
            v.put("Description", text.indices.joinToString("\n") {
                (if (done[it]) "[x] " else "[ ] ") + text[it]
            })
            db.update(note.nodeID, v)
            loadNotes()
        }
        .setNegativeButton(android.R.string.cancel, null)
        .show()
}

fun MainActivity.remind(note: Note) {
    val c = Calendar.getInstance()
    DatePickerDialog(this, DatePickerDialog.OnDateSetListener { _, y, m, d ->
        TimePickerDialog(this, TimePickerDialog.OnTimeSetListener { _, h, min ->
            c.set(y, m, d, h, min, 0)
            if (c.timeInMillis <= System.currentTimeMillis()) {
                toast(R.string.past_time)
            } else {
                AlertDialog.Builder(this)
                    .setItems(R.array.repeat_names) { _, w ->
                        scheduleReminder(this, note.nodeID, c.timeInMillis, intArrayOf(0, 1, 7)[w])
                        toast(R.string.done)
                    }.show()
            }
        }, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), false).show()
    }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show()
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra("ID", 0)
        nextReminder(context, id)
        val db = DbManager(context)
        val note = db.search("", false).find { it.nodeID == id }
        db.close()
        if (note == null) return
        val words = context.localized()
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
            NotificationChannel("notes", "Notes", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), 0)
        // With the app lock on, do not show note text in the notification
        val locked = context.getSharedPreferences("app", 0).contains("pin")
        manager.notify(id, NotificationCompat.Builder(context, "notes")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(if (locked) words.getString(R.string.app_name) else note.nodeName)
            .setContentText(if (locked) words.getString(R.string.reminder) else if (isSecret(note)) "🔒" else note.nodeDes)
            .setContentIntent(open).setAutoCancel(true).build())
    }
}

// App lock with a PIN
private fun hash(pin: String) = MessageDigest.getInstance("SHA-256")
    .digest(pin.toByteArray()).joinToString("") { "%02x".format(it) }

private fun MainActivity.askPin(title: Int, cancel: () -> Unit, ok: (String) -> Unit): AlertDialog {
    val input = EditText(this)
    input.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
    return AlertDialog.Builder(this)
        .setTitle(title).setView(input).setCancelable(false)
        .setPositiveButton(android.R.string.ok) { _, _ -> ok(input.text.toString()) }
        .setNegativeButton(android.R.string.cancel) { _, _ -> cancel() }
        .show()
}

fun MainActivity.lockIfNeeded() {
    val saved = getSharedPreferences("app", 0).getString("pin", null)
    if (saved == null || unlocked || lockDialog?.isShowing == true) return
    findViewById<android.view.View>(R.id.lvNotes).visibility = android.view.View.INVISIBLE
    val dialog = askPin(R.string.enter_pin, { finish() }) {
        lockDialog = null
        if (hash(it) == saved) {
            unlocked = true
            recreate()
        } else {
            toast(R.string.wrong_pin)
            lockIfNeeded()
        }
    }
    lockDialog = dialog
    fingerprint(dialog)
}

// Android 6+ with an enrolled finger; the PIN always works too
@Suppress("DEPRECATION")
private fun MainActivity.fingerprint(dialog: AlertDialog) {
    if (Build.VERSION.SDK_INT < 23) return
    val reader = getSystemService(FingerprintManager::class.java) ?: return
    if (!reader.isHardwareDetected || !reader.hasEnrolledFingerprints()) return
    dialog.setMessage(getString(R.string.touch_sensor))
    val cancel = CancellationSignal()
    dialog.setOnDismissListener { cancel.cancel() }
    reader.authenticate(null, cancel, 0, object : FingerprintManager.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: FingerprintManager.AuthenticationResult?) {
            unlocked = true
            dialog.dismiss()
            recreate()
        }
    }, null)
}

// Sets a new PIN; leaving it empty turns the lock off
fun MainActivity.setPin() = askPin(R.string.set_pin, {}) {
    val edit = getSharedPreferences("app", 0).edit()
    if (it.isEmpty()) edit.remove("pin") else edit.putString("pin", hash(it))
    edit.apply()
    unlocked = true
    toast(R.string.done)
}

// Keeps a reminder already set; skips a one-time reminder that has passed
private fun MainActivity.restoreReminder(id: Int, saved: String) {
    val parts = saved.split(",")
    if (parts.size != 2 || getSharedPreferences("reminders", 0).contains("$id")) return
    var time = parts[0].toLong()
    val days = parts[1].toInt()
    while (days > 0 && time <= System.currentTimeMillis()) time += days * 86400000L
    if (time > System.currentTimeMillis()) scheduleReminder(this, id, time, days)
}

fun MainActivity.showReminders() {
    val prefs = getSharedPreferences("reminders", 0)
    val list = db.search("", false).mapNotNull { note ->
        prefs.getString("${note.nodeID}", null)?.let { note to it.substringBefore(",").toLong() }
    }.sortedBy { it.second }
    if (list.isEmpty()) return toast(R.string.no_reminders)
    val format = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
    val names = list.map { (note, time) ->
        (if (note.nodeName.isEmpty()) "#${note.nodeID}" else note.nodeName) + "\n" + format.format(java.util.Date(time))
    }
    AlertDialog.Builder(this).setTitle(R.string.reminders_list)
        .setItems(names.toTypedArray()) { _, i ->
            val note = list[i].first
            AlertDialog.Builder(this)
                .setItems(arrayOf(getString(R.string.change_time), getString(R.string.cancel_reminder))) { _, w ->
                    if (w == 0) remind(note) else cancelReminder(note.nodeID)
                }.show()
        }.show()
}

private fun MainActivity.cancelReminder(id: Int) {
    val intent = Intent(this, ReminderReceiver::class.java)
    val p = PendingIntent.getBroadcast(this, id, intent, PendingIntent.FLAG_UPDATE_CURRENT)
    (getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(p)
    getSharedPreferences("reminders", 0).edit().remove("$id").apply()
    toast(R.string.done)
}

private val BACKUP_MAGIC = "MNB1".toByteArray()

// Kept in app-private storage so that auto backup can use it too
fun Context.backupPassword(): String = getSharedPreferences("secret", 0).getString("backup", "") ?: ""

fun MainActivity.askPassword(title: Int, ok: (String) -> Unit) {
    val input = EditText(this)
    input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    AlertDialog.Builder(this).setTitle(title).setView(input)
        .setPositiveButton(android.R.string.ok) { _, _ -> ok(input.text.toString()) }
        .setNegativeButton(android.R.string.cancel, null).show()
}

// Empty turns encryption off
fun MainActivity.setBackupPassword() = askPassword(R.string.backup_password) { first ->
    if (first.isNotEmpty() && first.length < 6) toast(R.string.weak_backup)
    else askPassword(R.string.repeat_password) { second ->
        if (first != second) toast(R.string.wrong_pin)
        else {
            getSharedPreferences("secret", 0).edit().putString("backup", first).apply()
            toast(R.string.done)
        }
    }
}
