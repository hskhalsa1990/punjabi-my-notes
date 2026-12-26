package com.hussein.startup

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

// Shows up to 3 pinned titles; titles are hidden when the app PIN is on
class NotesWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val words = context.localized()
        val db = DbManager(context)
        val pinned = db.search("", false).filter { it.pinned }.take(3)
        db.close()
        val text = if (context.getSharedPreferences("app", 0).contains("pin")) "🔒"
            else pinned.joinToString("\n") { "📌 " + it.nodeName }
        val views = RemoteViews(context.packageName, R.layout.widget)
        views.setTextViewText(R.id.widgetNotes, if (text.isEmpty()) words.getString(R.string.app_name) else text)
        views.setTextViewText(R.id.widgetAdd, "+ " + words.getString(R.string.new_note).removePrefix("+ "))
        views.setOnClickPendingIntent(R.id.widgetNotes,
            PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), 0))
        views.setOnClickPendingIntent(R.id.widgetAdd,
            PendingIntent.getActivity(context, 1, Intent(context, ShareActivity::class.java), 0))
        manager.updateAppWidget(ids, views)
    }
}

fun Context.updateWidgets() {
    val manager = AppWidgetManager.getInstance(this) ?: return
    val ids = manager.getAppWidgetIds(ComponentName(this, NotesWidget::class.java))
    if (ids.isNotEmpty()) NotesWidget().onUpdate(this, manager, ids)
}
