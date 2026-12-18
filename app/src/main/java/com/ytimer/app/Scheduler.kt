package com.ytimer.app

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.Calendar
import kotlin.random.Random

object Scheduler {
    const val ACTION_FIRE = "com.ytimer.app.FIRE"
    const val BLOCK = 10 * 60_000L   // 10分ごと

    private fun inRange(h: Int, start: Int, end: Int): Boolean =
        if (start <= end) h in start..end else (h >= start || h <= end)

    private fun pending(c: Context): PendingIntent {
        val i = Intent(c, AlarmReceiver::class.java).setAction(ACTION_FIRE)
        return PendingIntent.getBroadcast(c, 1, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** 予約をすべて取り消す（オフにした時） */
    fun cancel(c: Context) {
        c.getSystemService(AlarmManager::class.java).cancel(pending(c))
        c.getSystemService(NotificationManager::class.java).cancel(AlarmReceiver.NOTIF_ID)
        c.pendingFire = 0L
        c.nextAt = 0L
    }

    /** 10分ごとの枠のどこかランダムな時刻に、次の1回を予約する */
    fun scheduleNext(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java)
        am.cancel(pending(c))
        if (!Prefs.enabled(c) || Prefs.gasUrl(c).isBlank()) { c.nextAt = 0L; return }
        val start = Prefs.startHour(c); val end = Prefs.endHour(c)
        val now = System.currentTimeMillis()
        var block = now - now % BLOCK
        var target = 0L
        for (i in 0 until 6 * 25) {
            val h = Calendar.getInstance().apply { timeInMillis = block }.get(Calendar.HOUR_OF_DAY)
            if (inRange(h, start, end) && c.lastBlock != block) {
                val from = maxOf(block, now + 5_000)
                val to = block + BLOCK - 1_000
                if (to > from) { target = Random.nextLong(from, to); break }
            }
            block += BLOCK
        }
        if (target == 0L) { c.nextAt = 0L; return }
        val canExact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        if (canExact) {
            val show = PendingIntent.getActivity(c, 2, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            am.setAlarmClock(AlarmManager.AlarmClockInfo(target, show), pending(c))
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target, pending(c))
        }
        c.nextAt = target
    }
}
