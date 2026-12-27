package com.hussein.startup

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import android.os.Bundle
import android.text.format.DateFormat
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SearchView
import androidx.core.view.ViewCompat
import kotlinx.android.synthetic.main.activity_main.*
import kotlinx.android.synthetic.main.ticcket.view.*
import java.util.Date

class MainActivity : AppCompatActivity() {

    lateinit var db: DbManager
    private var notes: List<Note> = emptyList()
    private var query = ""
    private var sortByTitle = false
    private var showTrash = false
    private var folder = ""
    private var showArchive = false
    private var menuRef: Menu? = null
    val colorValues = intArrayOf(
        0, 0xFFFFF59D.toInt(), 0xFFC8E6C9.toInt(), 0xFFBBDEFB.toInt(), 0xFFF8BBD0.toInt()
    )
    private val adapter = NotesAdapter()

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base.localized())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AppCompatDelegate.setDefaultNightMode(
            if (getSharedPreferences("app", 0).getBoolean("dark", false))
                AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        secure(false)
        setTitle(R.string.app_name)
        db = DbManager(this)
        sortByTitle = getPreferences(Context.MODE_PRIVATE).getBoolean("byTitle", false)
        lvNotes.numColumns = getPreferences(Context.MODE_PRIVATE).getInt("columns", 2)
        lvNotes.adapter = adapter
        findViewById<View>(R.id.fab).setOnClickListener {
            startActivity(Intent(this, AddNotes::class.java))
        }
    }

    override fun onStart() {
        super.onStart()
        if (mustLock()) unlocked = false
        lockIfNeeded()
    }

    override fun onPause() {
        markLeft()
        updateWidgets()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        cleanTrash()
        loadNotes()
        autoBackup()
    }

    override fun onDestroy() {
        db.close()
        super.onDestroy()
    }

    fun loadNotes() {
        notes = db.search(query, sortByTitle, showTrash)
            .filter { folder.isEmpty() || folderOf(it.nodeID) == folder }
            .filter { showTrash || isArchived(it.nodeID) == showArchive }
        adapter.notifyDataSetChanged()
        val empty = findViewById<android.widget.TextView>(R.id.tvEmpty)
        empty.visibility = if (notes.isEmpty()) View.VISIBLE else View.GONE
        empty.setText(if (showTrash || showArchive || query.isNotEmpty()) R.string.no_notes else R.string.empty_hint)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main_menu, menu)
        menuRef = menu
        val search = menu.findItem(R.id.app_bar_search).actionView as SearchView
        search.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(text: String): Boolean = true

            override fun onQueryTextChange(newText: String): Boolean {
                query = newText
                loadNotes()
                return true
            }
        })
        return super.onCreateOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.sortNotes -> {
                sortByTitle = !sortByTitle
                getPreferences(Context.MODE_PRIVATE).edit()
                    .putBoolean("byTitle", sortByTitle).apply()
                loadNotes()
            }
            R.id.trash -> {
                showTrash = !showTrash
                showArchive = false
                switched()
            }
            R.id.archive -> {
                showArchive = !showArchive
                showTrash = false
                switched()
            }
            R.id.exportNotes -> exportNotes()
            R.id.emptyTrash -> emptyTrash()
            R.id.importNotes -> importNotes()
            R.id.backup -> backup()
            R.id.saveFile -> pickBackupFile(true)
            R.id.restoreFile -> pickBackupFile(false)
            R.id.tags -> pickTag { query = it; loadNotes() }
            R.id.lock -> setPin()
            R.id.daily -> dailyReminders()
            R.id.chart -> showChart()
            R.id.font -> chooseFont()
            R.id.folders -> pickFolder { folder = it; loadNotes() }
            R.id.select -> selectMany()
            R.id.calendar -> showCalendar()
            R.id.reminders -> showReminders()
            R.id.backupPassword -> setBackupPassword()
            R.id.grid -> {
                val columns = if (getPreferences(Context.MODE_PRIVATE).getInt("columns", 2) == 2) 1 else 2
                getPreferences(Context.MODE_PRIVATE).edit().putInt("columns", columns).apply()
                lvNotes.numColumns = columns
            }
            R.id.autoBackup -> chooseBackupFolder()
            R.id.language -> chooseLanguage()
            R.id.dark -> {
                val prefs = getSharedPreferences("app", 0)
                prefs.edit().putBoolean("dark", !prefs.getBoolean("dark", false)).apply()
                recreate()
            }
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    private fun switched() {
        menuRef?.findItem(R.id.trash)?.setTitle(if (showTrash) R.string.all_notes else R.string.trash)
        menuRef?.findItem(R.id.archive)?.setTitle(if (showArchive) R.string.all_notes else R.string.archive_list)
        setTitle(if (showTrash) R.string.trash else if (showArchive) R.string.archive_list else R.string.app_name)
        loadNotes()
    }

    private fun toggleArchive(note: Note) {
        val archive = !isArchived(note.nodeID)
        setArchived(note.nodeID, archive)
        loadNotes()
        undoBar(if (archive) R.string.archived else R.string.unarchived) {
            setArchived(note.nodeID, !archive)
            loadNotes()
        }
    }

    // Swipe right pins, swipe left archives; taps and long presses work as before
    private fun swipe(view: View, note: Note) {
        var x = 0f
        var y = 0f
        view.setOnTouchListener { v, e ->
            val dx = e.x - x
            val sideways = Math.abs(dx) > 2 * Math.abs(e.y - y)
            val far = 70 * resources.displayMetrics.density
            when (e.action) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    x = e.x
                    y = e.y
                    false
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    if (sideways && Math.abs(dx) > far / 3) {
                        v.parent.requestDisallowInterceptTouchEvent(true)
                        v.cancelLongPress()
                    }
                    false
                }
                android.view.MotionEvent.ACTION_UP ->
                    if (!showTrash && sideways && Math.abs(dx) > far) {
                        v.isPressed = false
                        v.cancelLongPress()
                        if (dx > 0) {
                            togglePin(note)
                            undoBar(if (note.pinned) R.string.unpin else R.string.pin) {
                                togglePin(note.copy(pinned = !note.pinned))
                            }
                        } else toggleArchive(note)
                        true
                    } else false
                else -> false
            }
        }
    }

    private fun undoBar(message: Int, undo: () -> Unit) {
        com.google.android.material.snackbar.Snackbar
            .make(findViewById<View>(android.R.id.content), message, 5000)
            .setAction(R.string.undo) { undo() }
            .show()
    }

    // 3: deletes everything in the trash, after asking
    private fun emptyTrash() {
        val trash = db.search("", false, true)
        if (trash.isEmpty()) {
            Toast.makeText(this, R.string.no_notes, Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.empty_trash)
            .setMessage(R.string.confirm_empty)
            .setPositiveButton(R.string.delete) { _, _ ->
                trash.forEach { purge(it.nodeID) }
                loadNotes()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    fun edit(note: Note) {
        if (isSecret(note)) {
            openSecret(note)
            return
        }
        val intent = Intent(this, AddNotes::class.java)
        intent.putExtra("ID", note.nodeID)
        intent.putExtra("name", note.nodeName)
        intent.putExtra("des", note.nodeDes)
        startActivity(intent)
    }

    fun setFlag(note: Note, column: String, value: Int) {
        if (column == "Deleted") {
            val trashed = getSharedPreferences("trashed", 0).edit()
            if (value == 1) trashed.putLong("${note.nodeID}", System.currentTimeMillis())
            else trashed.remove("${note.nodeID}")
            trashed.apply()
        }
        val values = ContentValues()
        values.put(column, value)
        db.update(note.nodeID, values)
        loadNotes()
    }

    // Normal list: move to trash. Trash: delete for good, after asking.
    private fun remove(note: Note) {
        if (!showTrash) {
            setFlag(note, "Deleted", 1)
            Toast.makeText(this, R.string.moved_to_trash, Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setMessage(R.string.confirm_delete)
            .setPositiveButton(R.string.delete) { _, _ ->
                purge(note.nodeID)
                loadNotes()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showActions(note: Note) {
        // A locked note offers only actions that do not touch its text
        if (!showTrash && isSecret(note)) {
            val items = arrayOf(getString(R.string.unlock_note),
                getString(if (note.pinned) R.string.unpin else R.string.pin), getString(R.string.move_folder),
                getString(if (isArchived(note.nodeID)) R.string.unarchive else R.string.archive))
            AlertDialog.Builder(this).setItems(items) { _, w ->
                when (w) {
                    0 -> openSecret(note)
                    1 -> togglePin(note)
                    2 -> moveToFolder(note)
                    else -> toggleArchive(note)
                }
            }.show()
            return
        }
        val ids = if (showTrash) intArrayOf(R.string.restore, R.string.delete)
        else intArrayOf(if (note.pinned) R.string.unpin else R.string.pin, R.string.color, R.string.share, R.string.qr, R.string.checklist, R.string.reminder, R.string.media, R.string.pdf, R.string.total, R.string.move_folder, R.string.lock_note, R.string.history,
            if (isArchived(note.nodeID)) R.string.unarchive else R.string.archive)
        AlertDialog.Builder(this)
            .setItems(ids.map { getString(it) }.toTypedArray()) { _, which ->
                when (ids[which]) {
                    R.string.restore -> setFlag(note, "Deleted", 0)
                    R.string.delete -> remove(note)
                    R.string.color -> pickColor(note)
                    R.string.share -> share(note)
                    R.string.qr -> showQr(note)
                    R.string.checklist -> checklist(note)
                    R.string.reminder -> remind(note)
                    R.string.media -> media(note)
                    R.string.pdf -> pickPdf(note)
                    R.string.total -> showTotal(note)
                    R.string.move_folder -> moveToFolder(note)
                    R.string.lock_note -> lockNote(note)
                    R.string.history -> showHistory(note)
                    R.string.archive, R.string.unarchive -> toggleArchive(note)
                    else -> togglePin(note)
                }
            }
            .show()
    }

    private fun pickColor(note: Note) {
        AlertDialog.Builder(this)
            .setItems(R.array.color_names) { _, which -> setFlag(note, "Color", colorValues[which]) }
            .show()
    }

    // Shares every note (not the trash) as plain text
    private fun backup() {
        val all = db.search("", sortByTitle)
        if (all.isEmpty()) {
            Toast.makeText(this, R.string.no_notes, Toast.LENGTH_SHORT).show()
            return
        }
        val send = Intent(Intent.ACTION_SEND)
        send.type = "text/plain"
        send.putExtra(Intent.EXTRA_TEXT,
            all.joinToString("\n\n---\n\n") { it.nodeName + "\n" + format(it.nodeDes).toString() })
        startActivity(Intent.createChooser(send, getString(R.string.backup)))
    }

    private fun togglePin(note: Note) {
        val values = ContentValues()
        values.put("Pinned", if (note.pinned) 0 else 1)
        db.update(note.nodeID, values)
        loadNotes()
    }

    private fun share(note: Note) {
        val send = Intent(Intent.ACTION_SEND)
        send.type = "text/plain"
        send.putExtra(Intent.EXTRA_SUBJECT, note.nodeName)
        send.putExtra(Intent.EXTRA_TEXT, note.nodeName + "\n\n" + format(note.nodeDes).toString())
        startActivity(Intent.createChooser(send, getString(R.string.share)))
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PICK_FONT) {
            if (resultCode == android.app.Activity.RESULT_OK) data?.data?.let { saveFont(it) }
            return
        }
        if (requestCode == TAKE_PHOTO) {
            if (resultCode == RESULT_OK) keepPhoto()
            return
        }
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        if (requestCode == PICK_SAVE) writeBackup(uri)
        if (requestCode == PICK_EXPORT) writeExport(uri)
        if (requestCode == PICK_IMPORT) readImport(uri)
        if (requestCode == PICK_RESTORE) readBackup(uri)
        if (requestCode == PICK_PHOTO &&
            saveAttachment(uri, java.io.File(filesDir, "photo_${pendingId}_${System.currentTimeMillis()}"))) offerDeleteOriginal(uri)
        if (requestCode == PICK_AUDIO) saveAttachment(uri, audioFile(pendingId))
        if (requestCode == PICK_PDF) writePdf(uri)
        if (requestCode == PICK_FOLDER) setBackupFolder(uri)
    }

    inner class NotesAdapter : BaseAdapter() {
        override fun getCount(): Int = notes.size
        override fun getItem(position: Int): Any = notes[position]
        override fun getItemId(position: Int): Long = notes[position].nodeID.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val view = convertView ?: layoutInflater.inflate(R.layout.ticcket, parent, false)
            val note = notes[position]
            view.tvTitle.text = highlight(if (note.pinned) "\uD83D\uDCCC " + note.nodeName else note.nodeName, query)
            view.tvDes.typeface = appFont()
            view.tvDes.text = if (isSecret(note)) "🔒" else highlight(snippet(format(note.nodeDes), query), query)
            // Notes saved by the old version have no date
            view.tvDate.text = if (note.updated == 0L) "" else
                DateFormat.getMediumDateFormat(this@MainActivity).format(Date(note.updated))
            ViewCompat.setBackgroundTintList(
                view.card, if (note.color == 0) null else ColorStateList.valueOf(note.color))
            val textColor = if (note.color == 0)
                ContextCompat.getColor(this@MainActivity, R.color.noteText) else Color.BLACK
            view.tvTitle.setTextColor(textColor)
            view.tvDes.setTextColor(textColor)
            view.tvDate.setTextColor(textColor)
            view.ivEdit.visibility = if (showTrash) View.INVISIBLE else View.VISIBLE
            view.ivDelete.setOnClickListener { remove(note) }
            view.ivEdit.setOnClickListener { edit(note) }
            view.setOnClickListener { if (showTrash) showActions(note) else edit(note) }
            view.setOnLongClickListener {
                showActions(note)
                true
            }
            swipe(view, note)
            return view
        }
    }
}
