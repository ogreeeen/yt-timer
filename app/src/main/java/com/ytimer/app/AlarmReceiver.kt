package com.ytimer.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.util.Calendar

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        if (intent.action != Scheduler.ACTION_FIRE) {
            // 再起動・アプリ更新後は予約し直す
            Scheduler.scheduleNext(c)
            return
        }
        val slot = c.nextSlot
        c.setLastFired(slot, Scheduler.hourKey(Calendar.getInstance()))
        c.pendingSlot = slot
        c.pendingFire = System.currentTimeMillis()
        Scheduler.scheduleNext(c)
        launch(c, slot)
    }

    companion object {
        const val CHANNEL = "play"
        const val NOTIF_ID = 10

        fun launch(c: Context, slot: Int) {
            val open = Intent(c, PlayActivity::class.java)
                .putExtra(PlayActivity.EXTRA_SLOT, slot)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            // ①「他のアプリの上に重ねて表示」が許可されていれば直接起動できる
            try {
                c.startActivity(open)
            } catch (e: Exception) {
                c.lastResult = "直接起動に失敗: ${e.javaClass.simpleName}"
            }
            // ② 念のため全画面通知も出す（①が成功していればPlayActivityがすぐ消す）
            val nm = c.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "再生の開始", NotificationManager.IMPORTANCE_HIGH)
            )
            val pi = PendingIntent.getActivity(
                c, 3, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val n = Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("プレイリストを再生します")
                .setContentText("タップして再生")
                .setCategory(Notification.CATEGORY_ALARM)
                .setContentIntent(pi)
                .setFullScreenIntent(pi, true)
                .setAutoCancel(true)
                .build()
            try { nm.notify(NOTIF_ID, n) } catch (_: SecurityException) { }
        }
    }
}
