package com.hussein.startup

import android.app.*
import android.content.*
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.view.WindowManager
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.core.app.NotificationCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// Hide from screenshots and the recent apps preview
fun Activity.secure(on: Boolean) {
    val always = getSharedPreferences("app", 0).contains("pin")
    if (on || always) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
}

fun MainActivity.showQr(note: Note) {
    val text = (note.nodeName + "\n" + format(note.nodeDes).toString()).trim()
    if (text.isEmpty() || text.toByteArray().size > 900) return toast(R.string.qr_too_long)
    val size = 600
    val bits = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size,
        mapOf(EncodeHintType.CHARACTER_SET to "UTF-8"))
    val pixels = IntArray(size * size) { if (bits.get(it % size, it / size)) Color.BLACK else Color.WHITE }
    val image = ImageView(this)
    image.adjustViewBounds = true
    image.setImageBitmap(Bitmap.createBitmap(pixels, size, size, Bitmap.Config.RGB_565))
    AlertDialog.Builder(this).setView(image).setPositiveButton(android.R.string.ok, null).show()
}

// Monthly totals of notes tagged #expense, #kharcha or #ਖਰਚਾ
fun MainActivity.showChart() {
    val tag = Regex("#(expense|kharcha|ਖਰਚਾ|ਖ਼ਰਚਾ)", RegexOption.IGNORE_CASE)
    val number = Regex("\\d+(\\.\\d+)?")
    val month = SimpleDateFormat("yyyy-MM", Locale.US)
    val totals = sortedMapOf<String, Double>()
    db.search("", false).filter { !isSecret(it) && tag.containsMatchIn(it.nodeName + " " + it.nodeDes) }
        .forEach { note ->
            val sum = note.nodeDes.lines().sumOf {
                number.findAll(it.replace(",", "")).lastOrNull()?.value?.toDouble() ?: 0.0
            }
            val key = month.format(Date(note.updated))
            totals[key] = (totals[key] ?: 0.0) + sum
        }
    val max = totals.values.maxOrNull() ?: 0.0
    if (max <= 0) return toast(R.string.chart_empty)
    val list = LinearLayout(this)
    list.orientation = LinearLayout.VERTICAL
    list.setPadding(40, 20, 40, 20)
    totals.forEach { (name, value) ->
        val label = TextView(this)
        label.text = "$name: ${String.format(Locale.US, "%.2f", value)}"
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        bar.max = 1000
        bar.progress = (value / max * 1000).toInt()
        list.addView(label)
        list.addView(bar)
    }
    val scroll = ScrollView(this)
    scroll.addView(list)
    AlertDialog.Builder(this).setTitle(R.string.chart).setView(scroll)
        .setPositiveButton(android.R.string.ok, null).show()
}

// Daily reminders: 0 = diary, 1 = nitnem
private fun dailyIntent(context: Context, kind: Int) = PendingIntent.getBroadcast(context, 9000 + kind,
    Intent(context, DailyReceiver::class.java).putExtra("kind", kind), PendingIntent.FLAG_UPDATE_CURRENT)

private fun scheduleDaily(context: Context, kind: Int) {
    val minutes = context.getSharedPreferences("daily", 0).getInt("$kind", -1)
    if (minutes < 0) return
    val next = Calendar.getInstance()
    next.set(Calendar.HOUR_OF_DAY, minutes / 60)
    next.set(Calendar.MINUTE, minutes % 60)
    next.set(Calendar.SECOND, 0)
    if (next.timeInMillis <= System.currentTimeMillis()) next.add(Calendar.DATE, 1)
    val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    alarms.setInexactRepeating(AlarmManager.RTC_WAKEUP, next.timeInMillis,
        AlarmManager.INTERVAL_DAY, dailyIntent(context, kind))
}

fun MainActivity.dailyReminders() {
    val items = arrayOf(getString(R.string.diary), getString(R.string.nitnem))
    AlertDialog.Builder(this).setItems(items) { _, kind ->
        val prefs = getSharedPreferences("daily", 0)
        val picker = TimePickerDialog(this, TimePickerDialog.OnTimeSetListener { _, h, m ->
            prefs.edit().putInt("$kind", h * 60 + m).apply()
            scheduleDaily(this, kind)
            toast(R.string.done)
        }, 6, 0, false)
        picker.setButton(DialogInterface.BUTTON_NEUTRAL, getString(R.string.turn_off)) { _, _ ->
            prefs.edit().remove("$kind").apply()
            (getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(dailyIntent(this, kind))
        }
        picker.show()
    }.show()
}

class DailyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            scheduleDaily(context, 0)
            scheduleDaily(context, 1)
            return
        }
        val kind = intent.getIntExtra("kind", 0)
        val words = context.localized()
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (android.os.Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
            NotificationChannel("notes", "Notes", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), 0)
        manager.notify(9000 + kind, NotificationCompat.Builder(context, "notes")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(words.getString(if (kind == 0) R.string.diary else R.string.nitnem))
            .setContentIntent(open).setAutoCancel(true).build())
    }
}

// Fonts: two system ones, or the person's own Gurmukhi .ttf file
const val PICK_FONT = 4040

fun Context.appFont(): Typeface {
    return when (getSharedPreferences("app", 0).getInt("font", 0)) {
        1 -> Typeface.SERIF
        2 -> try { Typeface.createFromFile(File(filesDir, "font.ttf")) } catch (e: Exception) { Typeface.DEFAULT }
        else -> Typeface.DEFAULT
    }
}

fun MainActivity.chooseFont() {
    val items = arrayOf(getString(R.string.font_default), "Serif", getString(R.string.font_file))
    AlertDialog.Builder(this).setTitle(R.string.font).setItems(items) { _, w ->
        if (w == 2) startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK_FONT)
        else {
            getSharedPreferences("app", 0).edit().putInt("font", w).apply()
            recreate()
        }
    }.show()
}

fun MainActivity.saveFont(uri: Uri) {
    try {
        val temp = File(filesDir, "font.tmp")
        contentResolver.openInputStream(uri)!!.use { input -> temp.outputStream().use { input.copyTo(it) } }
        // Reject files that are not fonts
        if (android.os.Build.VERSION.SDK_INT >= 26 && !Typeface.Builder(temp).build().let { it != null })
            return toast(R.string.failed)
        Typeface.createFromFile(temp)
        temp.renameTo(File(filesDir, "font.ttf"))
        getSharedPreferences("app", 0).edit().putInt("font", 2).apply()
        recreate()
    } catch (e: Exception) {
        toast(R.string.failed)
    }
}
