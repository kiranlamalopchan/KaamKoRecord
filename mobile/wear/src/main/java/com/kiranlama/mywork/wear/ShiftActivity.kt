package com.kiranlama.mywork.wear

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import java.time.Instant

/** The watch face and Recents can return to a shift after the clock screen closes. */
object ShiftActivity {
  private const val CHANNEL = "shift_timer"
  private const val NOTIFICATION_ID = 1

  fun hasPermission(context: Context): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

  @Synchronized
  fun update(context: Context) {
    runCatching { syncNotification(context) }.onFailure { Failures.report(it) }
  }

  private fun syncNotification(context: Context) {
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    val clock = Face.read(context)
    val state = clock.state
    val shift = state?.shift
    if (!clock.signedIn || state == null || shift == null) {
      manager.cancel(NOTIFICATION_ID)
      return
    }
    if (!hasPermission(context)) return

    val language = Link.lang(context)
    val title = Words.translate(language, "Shift timer")
    val onBreak = shift.status == "ON_BREAK"
    val label = Words.translate(language, if (onBreak) "On break" else "Working")
    val start = if (onBreak) Face.breakStart(state, clock.skew) else Face.workStart(state, clock.skew)
    val returnToShift = PendingIntent.getActivity(
      context, 0, Intent(context, MainActivity::class.java),
      PendingIntent.FLAG_IMMUTABLE,
    )
    manager.createNotificationChannel(NotificationChannel(CHANNEL, title, NotificationManager.IMPORTANCE_LOW))
    val notification = NotificationCompat.Builder(context, CHANNEL)
      .setSmallIcon(R.drawable.ic_complication)
      .setContentTitle(title)
      .setContentText(label)
      .setContentIntent(returnToShift)
      .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
      .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setShowWhen(false)
    val status = Status.Builder().addPart("state", Status.TextPart(label))
    if (start != null) {
      val now = Instant.now().toEpochMilli()
      val startedAt = minOf(start.toEpochMilli(), now)
      notification.setWhen(startedAt).setShowWhen(true).setUsesChronometer(true)
      status.addPart("time", Status.StopwatchPart(SystemClock.elapsedRealtime() - (now - startedAt)))
        .addTemplate("#state# · #time#")
    }
    status.addTemplate("#state#")

    OngoingActivity.Builder(context, NOTIFICATION_ID, notification)
      .setStaticIcon(R.drawable.ic_complication)
      .setTouchIntent(returnToShift)
      .setContentDescription(label)
      .setStatus(status.build())
      .build()
      .apply(context)
    manager.notify(NOTIFICATION_ID, notification.build())
  }
}
