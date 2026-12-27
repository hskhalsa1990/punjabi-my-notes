package com.hussein.startup

import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ReplacementSpan
import android.graphics.Canvas
import android.graphics.Paint
import android.text.style.StyleSpan
import android.graphics.Typeface
import android.widget.TextView
import android.speech.tts.TextToSpeech
import java.util.Locale
import android.content.Intent
import android.speech.RecognizerIntent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import kotlinx.android.synthetic.main.activity_add_notes.*

class AddNotes : AppCompatActivity() {

    private var id = 0

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base.localized())
    }

    private var tts: TextToSpeech? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_add_notes)
        secure(false)
        etDes.typeface = appFont()
        etTitle.typeface = appFont()
        setTitle(R.string.app_name)
        applySize(getSharedPreferences("app", 0).getFloat("size", 18f))

        id = savedInstanceState?.getInt("ID") ?: intent.getIntExtra("ID", 0)
        // After rotation Android restores the typed text itself
        if (savedInstanceState == null) {
            etTitle.setText(intent.getStringExtra("name"))
            etDes.setText(intent.getStringExtra("des"))
        }
        lastSaved = if (savedInstanceState == null && id != 0) current() else ""
        history = History(etDes)
        etDes.addTextChangedListener(history)
        etDes.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence, a: Int, b: Int, c: Int) = count()
            override fun afterTextChanged(s: Editable) = style(s)
        })
        style(etDes.text)
        count()
        // A tap on [ ] at the start of a line ticks it
        etDes.setOnTouchListener { _, e ->
            if (e.action != android.view.MotionEvent.ACTION_UP) false else {
                val at = etDes.getOffsetForPosition(e.x, e.y)
                val text = etDes.text.toString()
                val start = text.lastIndexOf('\n', at - 1) + 1
                val tick = text.startsWith("[ ]", start)
                if (at - start <= 3 && (tick || text.startsWith("[x]", start))) {
                    etDes.text.replace(start, start + 3, if (tick) "[x]" else "[ ]")
                    true
                } else openLink(text, at)
            }
        }
    }

    // Tapping the name inside [[ ]] opens that note
    private fun openLink(text: String, at: Int): Boolean {
        val link = Regex("\\[\\[(.+?)\\]\\]").findAll(text)
            .find { at > it.range.first + 1 && at < it.range.last - 1 } ?: return false
        val db = DbManager(this)
        val note = db.search("", false).find { it.nodeName.equals(link.groupValues[1].trim(), true) }
        db.close()
        if (note == null || isSecret(note)) {
            Toast.makeText(this, R.string.link_missing, Toast.LENGTH_SHORT).show()
        } else if (note.nodeID != id) {
            startActivity(Intent(this, AddNotes::class.java).putExtra("ID", note.nodeID)
                .putExtra("name", note.nodeName).putExtra("des", note.nodeDes))
        }
        return true
    }

    private var lastSaved = ""
    private lateinit var history: History

    private fun count() {
        val text = etDes.text.toString()
        val words = text.split(Regex("\\s+")).count { it.isNotEmpty() }
        findViewById<TextView>(R.id.tvCount).text = getString(R.string.words, words, text.length)
    }

    // Formats the selection, or the word at the cursor; pressing again removes it
    private fun wrap(mark: String) {
        val text = etDes.text
        var a = maxOf(0, minOf(etDes.selectionStart, etDes.selectionEnd))
        var b = maxOf(0, maxOf(etDes.selectionStart, etDes.selectionEnd))
        fun part(c: Char) = !c.isWhitespace() && c !in "*~="
        if (a == b) {
            while (a > 0 && part(text[a - 1])) a--
            while (b < text.length && part(text[b])) b++
        }
        if (a == b) {
            Toast.makeText(this, R.string.select_text, Toast.LENGTH_SHORT).show()
            return
        }
        val n = mark.length
        if (a >= n && text.substring(a - n, a) == mark && text.substring(b).startsWith(mark)) {
            text.delete(b, b + n)
            text.delete(a - n, a)
        } else {
            // Each line is marked on its own
            val marked = text.substring(a, b).split("\n")
                .joinToString("\n") { if (it.isBlank()) it else mark + it + mark }
            text.replace(a, b, marked)
        }
    }

    // Shows bold, italic and highlight while typing; the marks are hidden
    private fun style(s: Editable) {
        s.getSpans(0, s.length, Any::class.java)
            .filter { it is Bold || it is Mark || it is Hide || it is Link }
            .forEach { s.removeSpan(it) }
        Regex("\\[\\[(.+?)\\]\\]").findAll(s).forEach {
            s.setSpan(Link(), it.range.first + 2, it.range.last - 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        for ((pattern, kind) in listOf("\\*\\*(.+?)\\*\\*" to 0, "~(.+?)~" to 1, "==(.+?)==" to 2)) {
            Regex(pattern).findAll(s).forEach { m ->
                val n = if (kind == 1) 1 else 2
                val start = m.range.first
                val end = m.range.last + 1
                val look: Any = if (kind == 2) Mark() else Bold(if (kind == 0) Typeface.BOLD else Typeface.ITALIC)
                s.setSpan(look, start + n, end - n, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                for (at in intArrayOf(start, end - n)) {
                    s.setSpan(Hide(), at, at + n, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
        }
    }

    private class Link : android.text.style.UnderlineSpan()
    private class Bold(kind: Int) : StyleSpan(kind)
    private class Mark : BackgroundColorSpan(0x66FFC107)
    // Takes no space and draws nothing
    private class Hide : ReplacementSpan() {
        override fun getSize(p: Paint, t: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?) = 0
        override fun draw(c: Canvas, t: CharSequence, start: Int, end: Int, x: Float,
                          top: Int, y: Int, bottom: Int, p: Paint) {}
    }

    fun buBold(view: View) = wrap("**")
    fun buItalic(view: View) = wrap("~")
    fun buMark(view: View) = wrap("==")
    fun buBullet(view: View) {
        AlertDialog.Builder(this).setItems(arrayOf("•", "[ ]")) { _, w ->
            etDes.text.insert(etDes.selectionStart, if (w == 0) "\n• " else "\n[ ] ")
        }.show()
    }

    fun buTemplate(view: View) {
        val bodies = resources.getStringArray(R.array.template_bodies)
        AlertDialog.Builder(this)
            .setItems(R.array.template_names) { _, i ->
                etDes.append((if (etDes.text.isEmpty()) "" else "\n") + bodies[i])
            }.show()
    }

    fun buUndo(view: View) {
        history.undo()
    }

    fun buRedo(view: View) {
        history.redo()
    }

    private fun current() = etTitle.text.toString().trim() + "\u0000" + etDes.text.toString().trim()

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("ID", id)
    }

    override fun onStart() {
        super.onStart()
        if (id != 0 && mustLock()) {
            unlocked = false
            finish()
        }
    }

    // Autosave whenever the screen is left
    override fun onPause() {
        save()
        markLeft()
        updateWidgets()
        super.onPause()
    }

    private fun save(): Boolean {
        val title = etTitle.text.toString().trim()
        val description = etDes.text.toString().trim()
        if (current() == lastSaved || (id == 0 && title.isEmpty() && description.isEmpty())) return true

        val values = ContentValues()
        values.put("Title", title)
        values.put("Description", description)
        values.put("Updated", System.currentTimeMillis())

        val db = DbManager(this)
        val saved = if (id == 0) {
            id = db.insert(values).toInt()
            id > 0
        } else {
            db.search("", false).find { it.nodeID == id }?.let { keepVersion(it) }
            db.update(id, values) > 0
        }
        db.close()
        if (id < 0) id = 0
        if (saved) lastSaved = current()
        else Toast.makeText(this, R.string.save_failed, Toast.LENGTH_LONG).show()
        return saved
    }

    fun buAdd(view: View) {
        if (id == 0 && etTitle.text.isBlank() && etDes.text.isBlank()) {
            etTitle.error = getString(R.string.empty_note)
            return
        }
        if (save()) finish()
    }

    private fun applySize(size: Float) {
        etDes.textSize = size
        etTitle.textSize = size + 4
    }

    fun buSize(view: View) {
        AlertDialog.Builder(this)
            .setItems(R.array.size_names) { _, w ->
                val size = floatArrayOf(14f, 18f, 24f, 30f)[w]
                getSharedPreferences("app", 0).edit().putFloat("size", size).apply()
                applySize(size)
            }.show()
    }

    // Read the note aloud; pressing again stops it
    fun buRead(view: View) {
        val text = (etTitle.text.toString() + ". " + format(etDes.text.toString()).toString()).trim()
        val engine = tts
        if (engine != null) {
            if (engine.isSpeaking) engine.stop() else read(text)
            return
        }
        tts = TextToSpeech(this, TextToSpeech.OnInitListener { status ->
            if (status == TextToSpeech.SUCCESS) read(text)
            else Toast.makeText(this, R.string.no_voice, Toast.LENGTH_LONG).show()
        })
    }

    @Suppress("DEPRECATION")
    private fun read(text: String) {
        val engine = tts ?: return
        val punjabi = text.any { it in '\u0A00'..'\u0A7F' }
        if (engine.setLanguage(Locale(if (punjabi) "pa" else "en", "IN")) < 0) {
            Toast.makeText(this, R.string.no_voice, Toast.LENGTH_LONG).show()
            return
        }
        text.chunked(3500).forEach { engine.speak(it, TextToSpeech.QUEUE_ADD, null) }
    }

    override fun onDestroy() {
        tts?.shutdown()
        super.onDestroy()
    }

    // Speech to text
    fun buVoice(view: View) {
        AlertDialog.Builder(this)
            .setItems(arrayOf("ਪੰਜਾਬੀ", "English")) { _, w ->
                val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (w == 0) "pa-IN" else "en-IN")
                try {
                    startActivityForResult(i, 1)
                } catch (e: ActivityNotFoundException) {
                    Toast.makeText(this, R.string.failed, Toast.LENGTH_LONG).show()
                }
            }.show()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val words = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: return
        etDes.append((if (etDes.text.isEmpty()) "" else " ") + words)
    }
}
