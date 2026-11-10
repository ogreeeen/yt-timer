package com.ytimer.app

import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PlayActivity : Activity() {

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
            val videoId = try { fetchFirstVideoId(listId) } catch (e: Exception) { null }
            runOnUiThread { openYouTube(listId, videoId) }
        }.start()
    }

    private fun openYouTube(listId: String, videoId: String?) {
        val url = if (videoId != null)
            "https://www.youtube.com/watch?v=$videoId&list=$listId&index=1"
        else
            "https://www.youtube.com/watch?list=$listId"
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val yt = "com.google.android.youtube"
        if (packageManager.getLaunchIntentForPackage(yt) != null) i.setPackage(yt)
        val time = SimpleDateFormat("M/d HH:mm", Locale.JAPAN).format(Date())
        try {
            startActivity(i)
            lastResult = "$time 再生開始（1曲目: ${videoId ?: "取得失敗→プレイリスト先頭で再生"}）"
        } catch (e: Exception) {
            lastResult = "$time YouTubeを開けませんでした"
        }
        finish()
    }

    companion object {
        const val EXTRA_MANUAL = "manual"

        /** プレイリストのページから、その時点の1曲目の動画IDを取得する */
        fun fetchFirstVideoId(listId: String): String? {
            val page = get("https://www.youtube.com/playlist?list=$listId")
            if (page != null) {
                Regex("\"playlistVideoRenderer\":\\{\"videoId\":\"([\\w-]{11})\"")
                    .find(page)?.let { return it.groupValues[1] }
                Regex("\"playlistVideoRenderer\".{0,200}?\"videoId\":\"([\\w-]{11})\"")
                    .find(page)?.let { return it.groupValues[1] }
            }
            // 予備: RSSフィード
            val rss = get("https://www.youtube.com/feeds/videos.xml?playlist_id=$listId")
            if (rss != null) {
                Regex("<yt:videoId>([\\w-]{11})</yt:videoId>")
                    .find(rss)?.let { return it.groupValues[1] }
            }
            return null
        }

        private fun get(url: String): String? {
            val con = URL(url).openConnection() as HttpURLConnection
            return try {
                con.connectTimeout = 10_000
                con.readTimeout = 15_000
                con.setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36"
                )
                con.setRequestProperty("Accept-Language", "ja-JP,ja;q=0.9")
                if (con.responseCode != 200) null
                else con.inputStream.bufferedReader().use { it.readText() }
            } catch (e: Exception) {
                null
            } finally {
                con.disconnect()
            }
        }
    }
}
