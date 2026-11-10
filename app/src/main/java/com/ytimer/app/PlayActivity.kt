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
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PlayActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        getSystemService(NotificationManager::class.java).cancel(AlarmReceiver.NOTIF_ID)

        val manual = intent.getBooleanExtra(EXTRA_MANUAL, false)
        // アラーム1回につき1度だけ再生する（直接起動と通知の二重起動を防ぐ）
        if (!manual) {
            if (pendingFire == 0L) { finish(); return }
            pendingFire = 0L
        }

        setContentView(TextView(this).apply {
            text = "プレイリストを準備中…"
            textSize = 22f
            gravity = Gravity.CENTER
        })

        val listId = Prefs.playlistId(this)
        if (listId == null) {
            lastResult = "プレイリストURLが未設定"
            finish(); return
        }
        Thread {
            val r = try { fetchFirstVideoId(listId) } catch (e: Exception) {
                Fetch(null, "取得エラー ${e.javaClass.simpleName}")
            }
            runOnUiThread { openYouTube(listId, r) }
        }.start()
    }

    private fun openYouTube(listId: String, r: Fetch) {
        val videoId = r.videoId
        // t=0s で毎回先頭から。videoId が取れない時はプレイリスト1曲目を明示
        val url = if (videoId != null)
            "https://www.youtube.com/watch?v=$videoId&list=$listId&index=1&t=0s"
        else
            "https://www.youtube.com/watch?list=$listId&index=1&t=0s"
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            // YouTubeの既存画面（前回の続き）を破棄して、新しく開き直す
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val yt = "com.google.android.youtube"
        if (packageManager.getLaunchIntentForPackage(yt) != null) i.setPackage(yt)
        val time = SimpleDateFormat("M/d HH:mm", Locale.JAPAN).format(Date())
        try {
            startActivity(i)
            lastResult = "$time 起動 / 1曲目: ${videoId ?: "取得失敗"} / ${r.note}"
        } catch (e: Exception) {
            lastResult = "$time YouTubeを開けませんでした (${e.javaClass.simpleName})"
            finish(); return
        }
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

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    data class Fetch(val videoId: String?, val note: String)

    companion object {
        const val EXTRA_MANUAL = "manual"

        /** プレイリストのページから、その時点の1曲目の動画IDを取得する */
        fun fetchFirstVideoId(listId: String): Fetch {
            val notes = mutableListOf<String>()
            val (code, page) = get("https://www.youtube.com/playlist?list=$listId")
            notes.add("page:$code")
            if (page != null) {
                Regex("\"playlistVideoRenderer\":\\{\"videoId\":\"([\\w-]{11})\"")
                    .find(page)?.let { return Fetch(it.groupValues[1], "ページから取得") }
                Regex("\"playlistVideoRenderer\".{0,300}?\"videoId\":\"([\\w-]{11})\"")
                    .find(page)?.let { return Fetch(it.groupValues[1], "ページから取得") }
                Regex("\"playlistVideoListRenderer\".{0,3000}?\"videoId\":\"([\\w-]{11})\"")
                    .find(page)?.let { return Fetch(it.groupValues[1], "ページから取得(2)") }
                notes.add("ページに動画なし")
            }
            // 予備: RSSフィード
            val (rcode, rss) = get("https://www.youtube.com/feeds/videos.xml?playlist_id=$listId")
            notes.add("rss:$rcode")
            if (rss != null) {
                Regex("<yt:videoId>([\\w-]{11})</yt:videoId>")
                    .find(rss)?.let { return Fetch(it.groupValues[1], "RSSから取得") }
            }
            return Fetch(null, notes.joinToString(" "))
        }

        private fun get(url: String): Pair<Int, String?> {
            val con = URL(url).openConnection() as HttpURLConnection
            return try {
                con.connectTimeout = 10_000
                con.readTimeout = 15_000
                con.setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36"
                )
                con.setRequestProperty("Accept-Language", "ja-JP,ja;q=0.9")
                // 同意画面に飛ばされないように
                con.setRequestProperty("Cookie", "CONSENT=YES+1; SOCS=CAI")
                val code = con.responseCode
                if (code != 200) code to null
                else code to con.inputStream.bufferedReader().use { it.readText() }
            } catch (e: Exception) {
                -1 to null
            } finally {
                con.disconnect()
            }
        }
    }
}
