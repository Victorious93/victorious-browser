package com.victorious.browser.filescan

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.victorious.browser.MainActivity

/** Shows a notification when an automatic scan finds a Suspicious or Known malware file. */
object ScanNotifier {
    private const val CHANNEL = "download_scan_warnings"

    fun warn(context: Context, scan: StoredScan) {
        if (scan.verdict != Verdict.SUSPICIOUS && scan.verdict != Verdict.KNOWN_MALWARE) return
        runCatching {
            if (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, "Download scan warnings", NotificationManager.IMPORTANCE_DEFAULT).apply {
                        description = "Warns when a downloaded file looks suspicious or is known malware"
                    },
                )
            }
            val open = PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val n = android.app.Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle(scan.verdict.label + ": " + scan.fileName)
                .setContentText("Open Downloads in Victorious Browser to see why.")
                .setStyle(android.app.Notification.BigTextStyle().bigText(scan.summary + " Open Downloads in Victorious Browser to see why."))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            nm.notify(scan.key.hashCode(), n)
        }
    }
}
