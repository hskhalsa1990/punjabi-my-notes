package com.hussein.startup

import android.app.Activity
import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.text.Editable
import android.text.TextWatcher
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// Entry point for the icon shortcut and for text shared from other apps
class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val open = Intent(this, AddNotes::class.java)
        if (intent.action == Intent.ACTION_SEND) {
            open.putExtra("name", intent.getStringExtra(Intent.EXTRA_SUBJECT) ?: "")
            open.putExtra("des", intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() ?: "")
        }
        startActivity(open)
        finish()
    }
}

class History(private val field: EditText) : TextWatcher {
    private val past = ArrayList<String>()
    private val future = ArrayList<String>()
    private var moving = false

    override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {
        if (moving) return
        past.add(s.toString())
        if (past.size > 100) past.removeAt(0)
        future.clear()
    }

    override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {}
    override fun afterTextChanged(s: Editable) {}

    fun undo() = move(past, future)
    fun redo() = move(future, past)

    private fun move(from: ArrayList<String>, to: ArrayList<String>) {
        if (from.isEmpty()) return
        to.add(field.text.toString())
        moving = true
        field.setText(from.removeAt(from.lastIndex))
        field.setSelection(field.text.length)
        moving = false
    }
}

// The last number on every line is added up
fun MainActivity.showTotal(note: Note) {
    val number = Regex("\\d+(\\.\\d+)?")
    val total = note.nodeDes.lines().sumByDouble {
        number.findAll(it.replace(",", "")).lastOrNull()?.value?.toDouble() ?: 0.0
    }
    AlertDialog.Builder(this)
        .setTitle(R.string.total)
        .setMessage(String.format(Locale.US, "%.2f", total))
        .setPositiveButton(android.R.string.ok, null)
        .show()
}

// Notes saved on the chosen day, or with a reminder on that day
fun MainActivity.showCalendar() {
    val now = Calendar.getInstance()
    DatePickerDialog(this, DatePickerDialog.OnDateSetListener { _, y, m, d ->
        val format = SimpleDateFormat("yyyyMMdd", Locale.US)
        val day = String.format(Locale.US, "%04d%02d%02d", y, m + 1, d)
        val reminders = getSharedPreferences("reminders", 0)
        val found = db.search("", false).filter { note ->
            val at = reminders.getString("${note.nodeID}", null)?.substringBefore(",")?.toLong()
            format.format(Date(note.updated)) == day || (at != null && format.format(Date(at)) == day)
        }
        if (found.isEmpty()) toast(R.string.no_notes)
        else AlertDialog.Builder(this)
            .setItems(found.map { it.nodeName.ifEmpty { it.nodeDes.take(30) } }.toTypedArray()) { _, i ->
                edit(found[i])
            }.show()
    }, now.get(Calendar.YEAR), now.get(Calendar.MONTH), now.get(Calendar.DAY_OF_MONTH)).show()
}

const val PICK_FOLDER = 6

fun MainActivity.chooseBackupFolder() {
    if (Build.VERSION.SDK_INT < 21) return toast(R.string.failed)
    startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), PICK_FOLDER)
}

fun MainActivity.setBackupFolder(uri: Uri) {
    if (Build.VERSION.SDK_INT < 21) return
    contentResolver.takePersistableUriPermission(uri,
        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    getSharedPreferences("app", 0).edit().putString("folder", uri.toString()).remove("lastBackup").apply()
    autoBackup()
}

// Runs when the app is opened and 7 days have passed
fun MainActivity.autoBackup() {
    if (Build.VERSION.SDK_INT < 21) return
    val prefs = getSharedPreferences("app", 0)
    val folder = prefs.getString("folder", null) ?: return
    val now = System.currentTimeMillis()
    if (now - prefs.getLong("lastBackup", 0) < 7L * 24 * 60 * 60 * 1000) return
    if (db.search("", false).isEmpty()) return
    try {
        val tree = Uri.parse(folder)
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val name = "notes-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date(now)) + ".zip"
        val file = DocumentsContract.createDocument(contentResolver, parent, "application/zip", name)!!
        writeBackup(file)
        prefs.edit().putLong("lastBackup", now).apply()
    } catch (e: Exception) {
        Toast.makeText(this, R.string.failed, Toast.LENGTH_LONG).show()
    }
}

class DrawView(context: Context) : View(context) {
    var bitmap: Bitmap? = null
    private var canvas: Canvas? = null
    private var x0 = 0f
    private var y0 = 0f
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        strokeWidth = 8f
        strokeCap = Paint.Cap.ROUND
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w == 0 || h == 0 || bitmap != null) return
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        b.eraseColor(Color.WHITE)
        bitmap = b
        canvas = Canvas(b)
    }

    override fun onDraw(c: Canvas) {
        bitmap?.let { c.drawBitmap(it, 0f, 0f, null) }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_DOWN) {
            parent.requestDisallowInterceptTouchEvent(true)
            x0 = e.x
            y0 = e.y
        }
        canvas?.drawLine(x0, y0, e.x, e.y, pen)
        x0 = e.x
        y0 = e.y
        invalidate()
        return true
    }
}

fun MainActivity.draw(id: Int) {
    val view = DrawView(this)
    view.minimumHeight = (380 * resources.displayMetrics.density).toInt()
    AlertDialog.Builder(this)
        .setView(view)
        .setCancelable(false)
        .setPositiveButton(R.string.save) { _, _ ->
            val file = java.io.File(filesDir, "photo_${id}_${System.currentTimeMillis()}")
            view.bitmap?.let { b -> file.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            toast(R.string.done)
        }
        .setNegativeButton(android.R.string.cancel, null)
        .show()
}
