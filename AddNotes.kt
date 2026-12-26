package com.hussein.startup

import android.content.ActivityNotFoundException
import android.content.ContentValues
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_add_notes)

        id = savedInstanceState?.getInt("ID") ?: intent.getIntExtra("ID", 0)
        // After rotation Android restores the typed text itself
        if (savedInstanceState == null) {
            etTitle.setText(intent.getStringExtra("name"))
            etDes.setText(intent.getStringExtra("des"))
        }
        lastSaved = if (savedInstanceState == null) current() else ""
    }

    private var lastSaved = ""

    private fun current() = etTitle.text.toString().trim() + "\u0000" + etDes.text.toString().trim()

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("ID", id)
    }

    // Autosave whenever the screen is left
    override fun onPause() {
        save()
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
        } else db.update(id, values) > 0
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
