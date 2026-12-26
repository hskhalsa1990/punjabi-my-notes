package com.hussein.startup

import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.util.Locale

// The context in the language chosen inside the app
fun Context.localized(): Context {
    val code = getSharedPreferences("app", 0).getString("lang", "") ?: ""
    if (code.isEmpty()) return this
    val config = Configuration(resources.configuration)
    config.setLocale(Locale(code))
    return createConfigurationContext(config)
}

fun AppCompatActivity.chooseLanguage() {
    val codes = arrayOf("", "pa", "en", "fr")
    val names = arrayOf(getString(R.string.phone_language), "ਪੰਜਾਬੀ", "English", "Français")
    AlertDialog.Builder(this)
        .setTitle(R.string.language)
        .setItems(names) { _, w ->
            getSharedPreferences("app", 0).edit().putString("lang", codes[w]).apply()
            recreate()
        }
        .show()
}
