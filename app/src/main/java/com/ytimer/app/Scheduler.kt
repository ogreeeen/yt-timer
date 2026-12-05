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

    /** 有効な枠の中で、いちばん近い「毎時 開始分〜開始分+幅 のランダムな時刻」に予約する */
    fun scheduleNext(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java)
        am.cancel(pending(c))
        val slots = Prefs.slots(c).filter { it.enabled && Prefs.valid(it.url) }.sortedBy { it.startMin }
        if (!Prefs.enabled(c) || slots.isEmpty()) { c.nextAt = 0L; return }
        val start = Prefs.startHour(c)
        val end = Prefs.endHour(c)
        val now = System.currentTimeMillis()

        val cal = Calendar.getInstance().apply {
            set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        var target = 0L; var slotIdx = -1
        outer@ for (i in 0 until 49) {
            val h = cal.get(Calendar.HOUR_OF_DAY)
            if (inRange(h, start, end)) {
                val key = hourKey(cal)
                for (s in slots) {
                    if (c.lastFired(s.index) == key) continue
                    val winStart = cal.timeInMillis + s.startMin * 60_000L
                    val winEnd = winStart + s.width * 60_000L
                    val t = winStart + Random.nextLong(0, s.width * 60_000L + 1)
                    if (t > now + 5_000) { target = t; slotIdx = s.index; break@outer }
                    // 枠の途中なら、残りの範囲から選び直す
                    if (winEnd > now + 5_000) {
                        target = Random.nextLong(now + 5_000, winEnd + 1); slotIdx = s.index; break@outer
                    }
                }
            }
            cal.add(Calendar.HOUR_OF_DAY, 1)
        }
        if (target == 0L) { c.nextAt = 0L; return }
        c.nextSlot = slotIdx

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
