package com.hussein.startup

import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.text.Editable
import android.text.TextWatcher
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
            override fun afterTextChanged(s: Editable) {}
        })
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
                } else false
            }
        }
    }

    private var lastSaved = ""
    private lateinit var history: History

    private fun count() {
        val text = etDes.text.toString()
        val words = text.split(Regex("\\s+")).count { it.isNotEmpty() }
        findViewById<TextView>(R.id.tvCount).text = getString(R.string.words, words, text.length)
    }

    // Puts marks around the selected text
    private fun wrap(mark: String) {
        val a = minOf(etDes.selectionStart, etDes.selectionEnd)
        val b = maxOf(etDes.selectionStart, etDes.selectionEnd)
        etDes.text.replace(a, b, mark + etDes.text.substring(a, b) + mark)
        etDes.setSelection(if (a == b) a + mark.length else b + 2 * mark.length)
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
        val text = (etTitle.text.toString() + ". " + etDes.text.toString()).trim()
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
