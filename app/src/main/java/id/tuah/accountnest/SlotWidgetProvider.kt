package id.tuah.accountnest

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews

/**
 * I-32: widget Home Screen — daftar akun favorit (maks. 4), ketuk
 * langsung membuka akun itu. Tanpa server, tanpa data keluar HP.
 * Widget diperbarui tiap kali daftar slot berubah di MainActivity.
 */
class SlotWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        updateWidgets(context)
    }

    companion object {
        private val ROW_IDS = intArrayOf(
            R.id.widgetRow1, R.id.widgetRow2, R.id.widgetRow3, R.id.widgetRow4,
        )
        private val TEXT_IDS = intArrayOf(
            R.id.widgetText1, R.id.widgetText2, R.id.widgetText3, R.id.widgetText4,
        )

        fun updateWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, SlotWidgetProvider::class.java),
            )
            if (ids.isEmpty()) return
            val repo = SlotRepository(context)
            val favorites = repo.loadSlots()
                .filter { it.favorite }
                .sortedBy { it.service.lowercase() }
                .take(4)
            for (appWidgetId in ids) {
                val views = RemoteViews(context.packageName, R.layout.widget_accountnest)
                for (i in ROW_IDS.indices) {
                    val slot = favorites.getOrNull(i)
                    if (slot == null) {
                        views.setViewVisibility(ROW_IDS[i], View.GONE)
                    } else {
                        views.setViewVisibility(ROW_IDS[i], View.VISIBLE)
                        views.setTextViewText(TEXT_IDS[i], "${slot.service} — ${slot.label}")
                        val intent = Intent(context, MainActivity::class.java).apply {
                            putExtra(MainActivity.EXTRA_OPEN_SLOT_ID, slot.id)
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                        }
                        val pending = PendingIntent.getActivity(
                            context, slot.id.toInt(), intent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                        )
                        views.setOnClickPendingIntent(ROW_IDS[i], pending)
                    }
                }
                views.setTextViewText(
                    R.id.widgetEmpty,
                    if (favorites.isEmpty()) "Belum ada akun favorit — tandai ★ di aplikasi." else "",
                )
                views.setViewVisibility(
                    R.id.widgetEmpty,
                    if (favorites.isEmpty()) View.VISIBLE else View.GONE,
                )
                val openApp = Intent(context, MainActivity::class.java)
                views.setOnClickPendingIntent(
                    R.id.widgetHeader,
                    PendingIntent.getActivity(
                        context, 0, openApp,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    ),
                )
                manager.updateAppWidget(appWidgetId, views)
            }
        }
    }
}
