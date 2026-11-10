package com.ytimer.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.random.Random

object Scheduler {
    const val ACTION_FIRE = "com.ytimer.app.FIRE"

    fun hourKey(cal: Calendar): Long =
        SimpleDateFormat("yyyyMMddHH", Locale.US).format(cal.time).toLong()

    private fun inRange(h: Int, start: Int, end: Int): Boolean =
        if (start <= end) h in start..end else (h >= start || h <= end)

    private fun pending(c: Context): PendingIntent {
        val i = Intent(c, AlarmReceiver::class.java).setAction(ACTION_FIRE)
        return PendingIntent.getBroadcast(
            c, 1, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** 次の「指定時間帯の毎時 0〜N分のランダムな時刻」に予約する */
    fun scheduleNext(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java)
        am.cancel(pending(c))
        if (!Prefs.enabled(c) || Prefs.playlistId(c) == null) {
            c.nextAt = 0L
            return
        }
        val start = Prefs.startHour(c)
        val end = Prefs.endHour(c)
        val maxSec = Prefs.maxMinute(c) * 60
        val now = System.currentTimeMillis()

        val cal = Calendar.getInstance().apply {
            set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        var target = 0L
        for (i in 0 until 49) {
            val h = cal.get(Calendar.HOUR_OF_DAY)
            if (inRange(h, start, end) && hourKey(cal) != c.lastFiredHour) {
                val t = cal.timeInMillis + Random.nextInt(0, maxSec + 1) * 1000L
                if (t > now + 5_000) { target = t; break }
                // この時間帯のランダム枠の終わりがまだ先なら、残りの範囲から選び直す
                val windowEnd = cal.timeInMillis + maxSec * 1000L
                if (windowEnd > now + 5_000) {
                    target = Random.nextLong(now + 5_000, windowEnd + 1); break
                }
            }
            cal.add(Calendar.HOUR_OF_DAY, 1)
        }
        if (target == 0L) { c.nextAt = 0L; return }

        val canExact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        if (canExact) {
            // 目覚まし扱いで予約（省電力モード中でも確実に鳴る）
            val show = PendingIntent.getActivity(
                c, 2, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
            )
            am.setAlarmClock(AlarmManager.AlarmClockInfo(target, show), pending(c))
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target, pending(c))
        }
        c.nextAt = target
    }
}
