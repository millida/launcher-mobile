package net.millida.launcher

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import net.millida.launcher.core.i18n.tr

/** Calls the player back to a game that finished preparing while another app was on screen; the tap only opens the launcher. */
class GameReadyNotice(private val context: Context) {

    /** areNotificationsEnabled reflects the notification permission on Android 13 and later. */
    @SuppressLint("MissingPermission")
    fun show(buildName: String, held: HeldStart) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        prepareChannel()
        val server = held.serverName.ifBlank { held.serverAddress }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(net.millida.launcher.runtime.R.drawable.ic_stat_millida)
            .setContentTitle(tr("Игра готова"))
            .setContentText(
                if (server.isBlank()) tr("Нажми, чтобы запустить «{name}»", buildName) else tr("Нажми, чтобы зайти на «{server}»", server),
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setTimeoutAfter(HeldStart.KEEP_MS)
            .setContentIntent(openLauncher())
            .build()
        // Permission can be taken away between the check and the post; the start still waits for the player.
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    /** A build installed while another app was on screen: without this line the player learns of it only on coming back. */
    @SuppressLint("MissingPermission")
    fun showBuild(buildName: String) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        prepareChannel()
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(net.millida.launcher.runtime.R.drawable.ic_stat_millida)
            .setContentTitle(tr("Сборка «{name}» готова", buildName))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openLauncher())
            .build()
        runCatching { manager.notify(BUILD_NOTIFICATION_ID, notification) }
    }

    fun clear() {
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID) }
    }

    private fun openLauncher(): PendingIntent? = context.packageManager.getLaunchIntentForPackage(context.packageName)
        ?.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        ?.let { PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) }

    private fun prepareChannel() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, tr("Игра готова"), NotificationManager.IMPORTANCE_HIGH).also { it.setShowBadge(false) },
        )
    }

    private companion object {
        const val CHANNEL_ID = "millida-game-ready"
        const val NOTIFICATION_ID = 4512
        const val BUILD_NOTIFICATION_ID = 4513
    }
}
