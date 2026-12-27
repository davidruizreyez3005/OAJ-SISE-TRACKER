package mx.sisetracker.data.check

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import mx.sisetracker.MainActivity
import mx.sisetracker.R
import mx.sisetracker.data.net.PortalError
import mx.sisetracker.ui.components.messageRes

/** Tells the user which cases the automatic check couldn't update. */
fun interface FailedUpdatesNotifier {
    /** [expedientes] that weren't updated and the last [error], if one explains it. None clears the notice. */
    fun notifyFailedUpdates(expedientes: List<String>, error: PortalError?)
}

/**
 * One notification for the whole check, replaced by the next one's and
 * cleared by one that updates everything. Hard rule 6: only expediente
 * numbers and the reason, and VISIBILITY_PRIVATE.
 */
class SystemFailedUpdatesNotifier(private val context: Context) : FailedUpdatesNotifier {

    override fun notifyFailedUpdates(expedientes: List<String>, error: PortalError?) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (expedientes.isEmpty()) {
            manager.cancel(NOTIFICATION_ID)
            return
        }
        if (!context.canPostNotifications()) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.failed_channel), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = context.getString(R.string.failed_channel_description)
                lockscreenVisibility = NotificationCompat.VISIBILITY_PRIVATE
            },
        )
        val open = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val list = failedList(context, expedientes)
        val details = listOfNotNull(
            list,
            context.getString(error?.messageRes() ?: R.string.failed_reason_not_found),
            context.getString(R.string.failed_next),
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.resources.getQuantityString(R.plurals.failed_title, expedientes.size, expedientes.size))
            .setContentText(list)
            .setStyle(NotificationCompat.BigTextStyle().bigText(details.joinToString("\n")))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        context.postNotification(NOTIFICATION_ID, notification)
    }

    companion object {
        const val CHANNEL_ID = "actualizaciones_fallidas"
        const val NOTIFICATION_ID = 2
    }
}

/** "1183/2025, 293/2026 y 5 más". */
fun failedList(context: Context, expedientes: List<String>, shown: Int = 8): String {
    val list = expedientes.take(shown).joinToString(", ")
    val rest = expedientes.size - shown
    return if (rest > 0) context.getString(R.string.failed_and_more, list, rest) else list
}
