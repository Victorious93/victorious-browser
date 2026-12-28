package com.victorious.browser.victorlinux

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.victorious.browser.MainActivity
import com.victorious.browser.R

/**
 * Home-screen widget: the last Check PC result for the saved VictorLinux PC. It reads only the
 * non-secret status cache and never touches the network or the key; a tap opens
 * Tools → VictorLinux PC, where Check PC runs.
 */
class VictorLinuxPcWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { appWidgetManager.updateAppWidget(it, views(context)) }
    }

    companion object {
        const val EXTRA_OPEN = "com.victorious.browser.extra.OPEN_VICTORLINUX"

        fun updateAll(context: Context) {
            runCatching {
                val mgr = AppWidgetManager.getInstance(context)
                val ids = mgr.getAppWidgetIds(ComponentName(context, VictorLinuxPcWidget::class.java))
                if (ids.isNotEmpty()) ids.forEach { mgr.updateAppWidget(it, views(context)) }
            }
        }

        private fun views(context: Context): RemoteViews {
            val v = RemoteViews(context.packageName, R.layout.widget_victorlinux_pc)
            val paired = PcStore(context).load() != null
            val entry = if (paired) PcStatusCache.read(context) else null
            val copy = PcWidgetCopy.lines(paired, entry?.label, entry?.headline, entry?.tone, entry?.atMs, System.currentTimeMillis())
            v.setTextViewText(R.id.vl_title, copy.title)
            v.setTextViewText(R.id.vl_state, copy.state)
            v.setTextColor(R.id.vl_state, copy.toneArgb)
            v.setTextViewText(R.id.vl_when, copy.whenLine)
            val open =
                Intent(context, MainActivity::class.java)
                    .setAction("com.victorious.browser.action.OPEN_VICTORLINUX")
                    .putExtra(EXTRA_OPEN, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            v.setOnClickPendingIntent(
                R.id.vl_root,
                PendingIntent.getActivity(context, 7301, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE),
            )
            return v
        }
    }
}
