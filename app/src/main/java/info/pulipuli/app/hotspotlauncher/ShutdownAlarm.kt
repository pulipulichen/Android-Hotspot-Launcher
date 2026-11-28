package info.pulipuli.app.hotspotlauncher

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.launch

internal class ShutdownAlarm(private val context: Context) {
    private val alarm = context.getSystemService(AlarmManager::class.java)!!
    private fun pending(deadline: Long, flags: Int): PendingIntent? = PendingIntent.getBroadcast(
        context, 0,
        Intent(context, ShutdownReceiver::class.java).setData(Uri.fromParts("hotspot-timer", deadline.toString(), null)),
        PendingIntent.FLAG_IMMUTABLE or flags
    )

    fun canScheduleExactly(): Boolean = Build.VERSION.SDK_INT < 31 || alarm.canScheduleExactAlarms()

    fun schedule(deadline: Long) {
        val pending = checkNotNull(pending(deadline, 0))
        if (canScheduleExactly()) {
            try {
                alarm.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, deadline, pending)
                return
            } catch (_: SecurityException) {
                // The special access can change between checking it and setting the alarm.
            }
        }
        alarm.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, deadline, pending)
    }

    fun cancel(deadline: Long) {
        pending(deadline, PendingIntent.FLAG_NO_CREATE)?.let {
            alarm.cancel(it)
            it.cancel()
        }
    }
}

class ShutdownReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val deadline = intent.data?.schemeSpecificPart?.toLongOrNull() ?: return
        val controller = (context.applicationContext as HotspotApplication).controller
        val pending = goAsync()
        controller.scope.launch {
            try {
                controller.expire(deadline)
            } finally {
                pending.finish()
            }
        }
    }
}
