package info.pulipuli.app.hotspotlauncher

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import kotlinx.coroutines.launch

internal class ShutdownAlarm(private val context: Context) {
    private val alarm = context.getSystemService(AlarmManager::class.java)!!
    private val pending = PendingIntent.getBroadcast(
        context, 0, Intent(context, ShutdownReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    fun canScheduleExactly(): Boolean = Build.VERSION.SDK_INT < 31 || alarm.canScheduleExactAlarms()

    fun schedule(deadline: Long) {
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

    fun cancel() = alarm.cancel(pending)
}

class ShutdownReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val controller = (context.applicationContext as HotspotApplication).controller
        val pending = goAsync()
        controller.scope.launch {
            try {
                controller.expire()
            } finally {
                pending.finish()
            }
        }
    }
}
