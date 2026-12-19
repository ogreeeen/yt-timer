package com.ytimer.app

import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 時刻になったら起動：前回の動画の視聴回数を記録 → 次の1本を選んでYouTubeで開く */
class PlayActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        getSystemService(NotificationManager::class.java).cancel(AlarmReceiver.NOTIF_ID)

        val manual = intent.getBooleanExtra(EXTRA_MANUAL, false)
        if (!manual) {
            // オフなら絶対に再生しない。アラーム1回につき1度だけ動く
            if (!Prefs.enabled(this) || pendingFire == 0L) { pendingFire = 0L; finish(); return }
            pendingFire = 0L
        }
        setContentView(TextView(this).apply { text = "次の動画を準備中…"; textSize = 22f; gravity = Gravity.CENTER })

        Thread {
            val r = try { run() } catch (e: Exception) { Result(null, null, e.message ?: e.javaClass.simpleName) }
            runOnUiThread { open(r, manual) }
        }.start()
    }

    data class Result(val row: Row?, val today: String?, val note: String)

    private fun run(): Result {
        val notes = mutableListOf<String>()
        // ① 前回開いた動画の視聴回数をシートに書き戻す
        lastOpened.split("\t").takeIf { it.size == 3 }?.let { (row, url, vid) ->
            val info = Net.videoInfo(vid)
            val n = info.count
            if (n != null) {
                try { Sheet.setCount(this, row.toInt(), url, n, info.title); notes.add("前回分を更新 ${"%,d".format(n)}回") }
                catch (e: Exception) { notes.add("前回分の更新に失敗") }
            }
            lastOpened = ""
        }
        // ② シートを読み、今日まだ開いていない・目標に届いていない動画を選ぶ
        val list = Sheet.list(this)
        val cand = list.rows.filter {
            it.videoId != null && it.target > 0 && it.current < it.target &&
                it.lastOpened != list.today && openedOn(it.url) != list.today
        }.shuffled()
        if (cand.isEmpty()) { notes.add("対象の動画なし（全${list.rows.size}行）"); return Result(null, list.today, notes.joinToString(" / ")) }
        // ③ 開く直前に最新の視聴回数を確認し、目標を超えていたら記録して次へ
        for (r in cand.take(5)) {
            val n = Net.viewCount(r.videoId!!)
            if (n != null && n >= r.target) {
                try { Sheet.setCount(this, r.row, r.url, n) } catch (_: Exception) { }
                notes.add("${r.row}行目は目標達成済み")
                continue
            }
            if (n != null) try { Sheet.setCount(this, r.row, r.url, n) } catch (_: Exception) { }
            return Result(r, list.today, (notes + "${r.row}行目を再生（${n?.let { "%,d".format(it) } ?: "?"} / ${"%,d".format(r.target)}回）").joinToString(" / "))
        }
        return Result(null, list.today, notes.joinToString(" / "))
    }

    private fun open(res: Result, manual: Boolean) {
        val time = SimpleDateFormat("M/d HH:mm", Locale.JAPAN).format(Date())
        val r = res.row
        // オフに切り替えられていたら開かない
        if (r == null || (!manual && !Prefs.enabled(this))) {
            lastResult = "$time ${res.note}"; finish(); return
        }
        val i = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=${r.videoId}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val yt = "com.google.android.youtube"
        if (packageManager.getLaunchIntentForPackage(yt) != null) i.setPackage(yt)
        try {
            startActivity(i)
        } catch (e: Exception) {
            lastResult = "$time YouTubeを開けませんでした (${e.javaClass.simpleName})"; finish(); return
        }
        // 同じURLは1日1回まで：端末とシートの両方に記録
        markOpened(r.url, res.today ?: "")
        lastOpened = "${r.row}\t${r.url}\t${r.videoId}"
        lastResult = "$time ${res.note}"
        Thread { try { Sheet.markOpened(this, r) } catch (_: Exception) { } }.start()
        // YouTubeが一時停止のまま開くことがあるので、数回「再生」キーを送る
        for (sec in listOf(5, 9, 14)) handler.postDelayed({ sendPlayKey() }, sec * 1000L)
        handler.postDelayed({ finish() }, 16_000L)
    }

    private fun sendPlayKey() {
        val am = getSystemService(AudioManager::class.java)
        val t = SystemClock.uptimeMillis()
        am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY, 0))
        am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY, 0))
    }

    override fun onDestroy() { handler.removeCallbacksAndMessages(null); super.onDestroy() }

    companion object { const val EXTRA_MANUAL = "manual" }
}
