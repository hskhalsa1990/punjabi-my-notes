package com.hussein.startup

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.*
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfDocument
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.text.StaticLayout
import android.text.Layout
import android.text.TextPaint
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AlertDialog
import java.io.File

const val PICK_PHOTO = 3
const val PICK_AUDIO = 4
const val PICK_PDF = 5
var pendingId = 0

fun Context.audioFile(id: Int) = File(filesDir, "audio_$id")

fun MainActivity.media(note: Note) {
    pendingId = note.nodeID
    val items = arrayOf(R.string.add_photo, R.string.view_photo, R.string.record, R.string.play, R.string.draw, R.string.camera)
    AlertDialog.Builder(this)
        .setItems(items.map { getString(it) }.toTypedArray()) { _, w ->
            try {
                when (w) {
                    0 -> startActivityForResult(Intent(if (Build.VERSION.SDK_INT >= 19) Intent.ACTION_OPEN_DOCUMENT
                        else Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), PICK_PHOTO)
                    1 -> showPhoto(note.nodeID)
                    2 -> startActivityForResult(Intent(MediaStore.Audio.Media.RECORD_SOUND_ACTION), PICK_AUDIO)
                    4 -> draw(note.nodeID)
                    5 -> takePhoto()
                    else -> {
                        val player = MediaPlayer()
                        player.setDataSource(audioFile(note.nodeID).path)
                        player.setOnCompletionListener { it.release() }
                        player.prepare()
                        player.start()
                    }
                }
            } catch (e: Exception) {
                toast(R.string.failed)
            }
        }.show()
}

fun Context.photos(id: Int): List<File> = filesDir.listFiles()
    ?.filter { it.name == "photo_$id" || it.name.startsWith("photo_${id}_") }
    ?.sortedBy { it.name } ?: emptyList()

private fun MainActivity.showPhoto(id: Int) {
    val files = photos(id)
    if (files.isEmpty()) return toast(R.string.failed)
    val list = LinearLayout(this)
    list.orientation = LinearLayout.VERTICAL
    val options = BitmapFactory.Options()
    options.inSampleSize = 4 // keep memory use low
    files.forEach { file ->
        val image = ImageView(this)
        image.adjustViewBounds = true
        image.setPadding(8, 8, 8, 8)
        image.setImageBitmap(BitmapFactory.decodeFile(file.path, options))
        // Long press removes one photo
        image.setOnLongClickListener {
            AlertDialog.Builder(this).setMessage(R.string.delete_photo)
                .setPositiveButton(R.string.delete) { _, _ ->
                    file.delete()
                    list.removeView(image)
                }
                .setNegativeButton(android.R.string.cancel, null).show()
            true
        }
        list.addView(image)
    }
    val scroll = ScrollView(this)
    scroll.addView(list)
    AlertDialog.Builder(this).setView(scroll).show()
}

fun MainActivity.saveAttachment(uri: Uri, target: File): Boolean {
    return try {
        contentResolver.openInputStream(uri)!!.use { input ->
            target.outputStream().use { input.copyTo(it) }
        }
        toast(R.string.done)
        target.length() > 0
    } catch (e: Exception) {
        target.delete()
        toast(R.string.failed)
        false
    }
}

// The copy in the app can be locked; the gallery original cannot, so offer to delete it
fun MainActivity.offerDeleteOriginal(uri: Uri) {
    if (Build.VERSION.SDK_INT < 19) return
    AlertDialog.Builder(this).setMessage(R.string.delete_original)
        .setPositiveButton(R.string.delete) { _, _ ->
            val deleted = try {
                android.provider.DocumentsContract.deleteDocument(contentResolver, uri)
            } catch (e: Exception) {
                false
            }
            toast(if (deleted) R.string.done else R.string.delete_manually)
        }
        .setNegativeButton(R.string.keep, null)
        .show()
}

fun MainActivity.pickPdf(note: Note) {
    if (Build.VERSION.SDK_INT < 19) return toast(R.string.failed)
    pendingId = note.nodeID
    val i = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
    i.type = "application/pdf"
    i.putExtra(Intent.EXTRA_TITLE, "note.pdf")
    startActivityForResult(i, PICK_PDF)
}

// A4 pages with wrapped text
fun MainActivity.writePdf(uri: Uri) {
    if (Build.VERSION.SDK_INT < 19) return
    val note = db.search("", false).find { it.nodeID == pendingId } ?: return toast(R.string.failed)
    try {
        val paint = TextPaint()
        paint.textSize = 14f
        val text = note.nodeName + "\n\n" + format(note.nodeDes).toString()
        val layout = StaticLayout(text, paint, 515, Layout.Alignment.ALIGN_NORMAL, 1f, 0f, false)
        val pdf = PdfDocument()
        var line = 0
        var number = 1
        while (line < layout.lineCount) {
            val top = layout.getLineTop(line)
            var end = line + 1
            while (end < layout.lineCount && layout.getLineBottom(end) - top <= 762) end++
            val page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, number++).create())
            page.canvas.translate(40f, 40f - top)
            page.canvas.clipRect(0, top, 515, layout.getLineBottom(end - 1))
            layout.draw(page.canvas)
            pdf.finishPage(page)
            line = end
        }
        contentResolver.openOutputStream(uri)!!.use { pdf.writeTo(it) }
        pdf.close()
        toast(R.string.done)
    } catch (e: Exception) {
        toast(R.string.failed)
    }
}

// Reminders are stored as "time,repeatDays" so they survive a restart
fun scheduleReminder(context: Context, id: Int, time: Long, days: Int) {
    context.getSharedPreferences("reminders", 0).edit().putString("$id", "$time,$days").apply()
    val intent = Intent(context, ReminderReceiver::class.java).putExtra("ID", id)
    val p = PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT)
    val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    if (Build.VERSION.SDK_INT >= 19) alarms.setExact(AlarmManager.RTC_WAKEUP, time, p)
    else alarms.set(AlarmManager.RTC_WAKEUP, time, p)
}

// After a notification: plan the next one, or forget a one-time reminder
fun nextReminder(context: Context, id: Int) {
    val prefs = context.getSharedPreferences("reminders", 0)
    val parts = prefs.getString("$id", null)?.split(",") ?: return
    val days = parts[1].toInt()
    if (days == 0) return prefs.edit().remove("$id").apply()
    val next = java.util.Calendar.getInstance()
    next.timeInMillis = parts[0].toLong()
    while (next.timeInMillis <= System.currentTimeMillis()) next.add(java.util.Calendar.DATE, days)
    scheduleReminder(context, id, next.timeInMillis, days)
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        context.getSharedPreferences("reminders", 0).all.forEach { (id, value) ->
            val parts = (value as String).split(",")
            // A time already passed fires right away
            scheduleReminder(context, id.toInt(), parts[0].toLong(), parts[1].toInt())
        }
    }
}

const val TAKE_PHOTO = 7

private fun Context.cameraFile() = File(cacheDir, "camera.jpg")

// The camera writes into the app's own folder, not the gallery
private fun MainActivity.takePhoto() {
    getSharedPreferences("app", 0).edit().putInt("cameraId", pendingId).apply()
    cameraFile().delete()
    val uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.files", cameraFile())
    val i = Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    i.clipData = android.content.ClipData.newRawUri("", uri)
    startActivityForResult(i, TAKE_PHOTO)
}

// Shrinks the photo and applies the camera's rotation
fun MainActivity.keepPhoto() {
    val source = cameraFile()
    try {
        val options = BitmapFactory.Options()
        options.inJustDecodeBounds = true
        BitmapFactory.decodeFile(source.path, options)
        options.inSampleSize = maxOf(1, maxOf(options.outWidth, options.outHeight) / 2000)
        options.inJustDecodeBounds = false
        var bitmap = BitmapFactory.decodeFile(source.path, options)!!
        val turn = when (android.media.ExifInterface(source.path)
            .getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
            3 -> 180f
            6 -> 90f
            8 -> 270f
            else -> 0f
        }
        val matrix = android.graphics.Matrix()
        matrix.postRotate(turn)
        bitmap = android.graphics.Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        val id = getSharedPreferences("app", 0).getInt("cameraId", 0)
        File(filesDir, "photo_${id}_${System.currentTimeMillis()}").outputStream().use {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it)
        }
        toast(R.string.done)
    } catch (e: Throwable) {
        toast(R.string.failed)
    } finally {
        source.delete()
    }
}
