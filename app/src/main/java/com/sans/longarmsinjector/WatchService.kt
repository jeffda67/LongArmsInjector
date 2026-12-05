package com.sans.longarmsinjector

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder

/**
 * AUTO watch: a foreground service that polls for the selected game
 * every 2 s and injects liblongarms.so v2 the moment its process
 * appears. Injects once per game launch (tracked by PID) — relaunch
 * the game and it injects again by itself. Status lines go to
 * [Injector.WATCH_LOG]; the activity shows them with VERIFY.
 * Head is never touched — the .so only scales hands.
 */
class WatchService : Service() {

    companion object {
        const val CHANNEL_ID = "longarms-injector-watch"
        const val NOTIF_ID = 1
        const val PREFS = "longarmsinjector"
        const val KEY_AUTO = "auto_on"
        const val KEY_PKG = "selected_pkg"
        const val KEY_SCALE = "arm_scale"
    }

    @Volatile
    private var running = false
    private var lastPid: String? = null
    private var lastPkg: String? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID, "LongArms auto-inject",
                NotificationManager.IMPORTANCE_LOW
            )
        )
        startForeground(NOTIF_ID, buildNotif("Watching for your game..."))
        running = true
        Thread {
            val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            while (running) {
                try {
                    val pkg = prefs.getString(KEY_PKG, Injector.DEFAULT_PKG)
                        ?: Injector.DEFAULT_PKG
                    val scale = prefs.getFloat(KEY_SCALE, 2.0f)
                    val pid = Injector.findPid(pkg)
                    if (pid != null && (pid != lastPid || pkg != lastPkg)) {
                        lastPid = pid
                        lastPkg = pkg
                        val lines = StringBuilder()
                        val ok = Injector.inject(
                            applicationContext, pkg, scale
                        ) { lines.append(it).append("\n") }
                        val stamp = java.text.SimpleDateFormat(
                            "HH:mm:ss", java.util.Locale.US
                        ).format(java.util.Date())
                        try {
                            val tmp = java.io.File(cacheDir, "watch-status.txt")
                            tmp.writeText("[$stamp] auto-inject $pkg pid=$pid ok=$ok\n$lines")
                            Injector.runSu("cat '${tmp.absolutePath}' >> ${Injector.WATCH_LOG}")
                        } catch (e: Throwable) {
                        }
                        updateNotif(if (ok) "Injected long arms into $pkg (pid $pid)" else "Auto-inject failed — open the app")
                    } else if (pid == null) {
                        lastPid = null
                        lastPkg = null
                    }
                } catch (e: Throwable) {
                    // Never let the watch thread die on one bad poll.
                }
                Thread.sleep(2000)
            }
        }.start()
    }

    private fun buildNotif(text: String): Notification {
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("LongArms Injector — AUTO on")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .build()
    }

    private fun updateNotif(text: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotif(text))
    }

    override fun onDestroy() {
        running = false
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_AUTO, false).apply()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }
}
