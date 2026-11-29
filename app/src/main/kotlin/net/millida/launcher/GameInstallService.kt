package net.millida.launcher

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import net.millida.launcher.core.i18n.tr

/**
 * Keeps the launcher process running while a game downloads: without a foreground service the system
 * freezes it seconds after the player switches to another app, and the download stands still.
 * The line in the shade is the one DownloadNotice updates.
 */
class GameInstallService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            end()
            return START_NOT_STICKY
        }
        DownloadNotice.prepareChannel(this)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        try {
            ServiceCompat.startForeground(this, DownloadNotice.NOTIFICATION_ID, notification(), type)
            holdAwake()
        } catch (denied: Exception) {
            Log.w(TAG, "служба загрузки игры не подтверждена: ${denied.message}")
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) = end()

    override fun onDestroy() {
        releaseAwake()
        super.onDestroy()
    }

    private fun end() {
        releaseAwake()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun holdAwake() {
        if (wakeLock?.isHeld == true) return
        val power = getSystemService(PowerManager::class.java) ?: return
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, TAG).apply {
            setReferenceCounted(false)
            acquire(AWAKE_MS)
        }
    }

    private fun releaseAwake() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    private fun notification(): Notification {
        val open = packageManager.getLaunchIntentForPackage(packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            ?.let { PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) }
        return NotificationCompat.Builder(this, DownloadNotice.CHANNEL_ID)
            .setSmallIcon(net.millida.launcher.runtime.R.drawable.ic_stat_millida)
            .setContentTitle(tr("Готовим игру"))
            .setProgress(0, 0, true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(open)
            .build()
    }

    companion object {
        private const val TAG = "millida:game-install"
        private const val ACTION_STOP = "net.millida.launcher.STOP_GAME_INSTALL"
        private const val AWAKE_MS = 30 * 60_000L

        fun start(context: Context) {
            try {
                context.startForegroundService(Intent(context, GameInstallService::class.java))
            } catch (refused: Exception) {
                Log.w(TAG, "служба загрузки игры не запущена: ${refused.message}")
            }
        }

        // Through the service's own queue, after its start: stopping it before startForeground ran
        // makes the system kill the app for a broken foreground promise.
        fun stop(context: Context) {
            val intent = Intent(context, GameInstallService::class.java).setAction(ACTION_STOP)
            try {
                context.startService(intent)
            } catch (refused: Exception) {
                context.stopService(Intent(context, GameInstallService::class.java))
            }
        }
    }
}
