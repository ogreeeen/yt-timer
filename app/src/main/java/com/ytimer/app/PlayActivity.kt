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
        val slot = Prefs.slot(this, intent.getIntExtra(EXTRA_SLOT, pendingSlot))

        setContentView(TextView(this).apply {
            text = "枠${slot.index + 1} を準備中…"
            textSize = 22f
            gravity = Gravity.CENTER
        })

        if (!Prefs.valid(slot.url)) {
            lastResult = "枠${slot.index + 1}: URLが読み取れません"
            finish(); return
        }
        Thread {
            val r = try { pickVideo(slot) } catch (e: Exception) {
                Pick(null, null, null, "取得エラー ${e.javaClass.simpleName}")
            }
            runOnUiThread { openYouTube(slot, r) }
        }.start()
    }

    private fun openYouTube(slot: Slot, r: Pick) {
        // 選んだ動画から開き、リストがあればその続きを流す。動画が取れない時はリストの先頭から
        val url = when {
            r.videoId != null && r.listId != null ->
                "https://www.youtube.com/watch?v=${r.videoId}&list=${r.listId}" + (r.index?.let { "&index=$it" } ?: "") + "&t=0s"
            r.videoId != null -> "https://www.youtube.com/watch?v=${r.videoId}&t=0s"
            r.listId != null -> "https://www.youtube.com/watch?list=${r.listId}&index=1&t=0s"
            else -> slot.url
        }
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            // YouTubeの既存画面（前回の続き）を破棄して、新しく開き直す
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val yt = "com.google.android.youtube"
        if (packageManager.getLaunchIntentForPackage(yt) != null) i.setPackage(yt)
        val time = SimpleDateFormat("M/d HH:mm", Locale.JAPAN).format(Date())
        try {
            startActivity(i)
            lastResult = "$time 枠${slot.index + 1} 起動 / ${r.videoId ?: "動画取得失敗"}${r.index?.let { "（${it}本目）" } ?: ""} / ${r.note}"
        } catch (e: Exception) {
            lastResult = "$time 枠${slot.index + 1} YouTubeを開けませんでした (${e.javaClass.simpleName})"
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

    /** videoId：最初に流す動画 / listId：続けて流すリスト / index：リスト内の位置（1始まり） */
    data class Pick(val videoId: String?, val listId: String?, val index: Int?, val note: String)

    companion object {
        const val EXTRA_MANUAL = "manual"
        const val EXTRA_SLOT = "slot"

        /** 上位10本は他の4倍選ばれやすい重み付きランダム */
        fun weightedIndex(n: Int): Int {
            val w = IntArray(n) { if (it < 10) 4 else 1 }
            var r = kotlin.random.Random.nextInt(w.sum())
            for (k in 0 until n) { r -= w[k]; if (r < 0) return k }
            return 0
        }

        fun choose(n: Int, mode: String): Int = when (mode) {
            Prefs.MODE_WEIGHTED -> weightedIndex(n)
            Prefs.MODE_NEWEST5 -> kotlin.random.Random.nextInt(minOf(5, n))
            else -> 0
        }

        private fun ids(re: Regex, text: String): List<String> =
            re.findAll(text).map { it.groupValues[1] }.distinct().toList()

        fun pickVideo(slot: Slot): Pick {
            val notes = mutableListOf<String>()
            val listId = Prefs.playlistId(slot.url)
            if (listId != null) {
                // プレイリスト：ページに並んでいる順（最大100本ほど）
                val (code, page) = get("https://www.youtube.com/playlist?list=$listId")
                notes.add("page:$code")
                var list = if (page != null) ids(Regex("\"playlistVideoRenderer\":\\{\"videoId\":\"([\\w-]{11})\""), page) else emptyList()
                if (list.isEmpty() && page != null)
                    list = ids(Regex("\"playlistVideoRenderer\".{0,300}?\"videoId\":\"([\\w-]{11})\""), page)
                if (list.isEmpty()) {
                    val (rcode, rss) = get("https://www.youtube.com/feeds/videos.xml?playlist_id=$listId")
                    notes.add("rss:$rcode")
                    if (rss != null) list = ids(Regex("<yt:videoId>([\\w-]{11})</yt:videoId>"), rss)
                }
                if (list.isEmpty()) return Pick(null, listId, null, notes.joinToString(" "))
                val k = choose(list.size, slot.mode)
                return Pick(list[k], listId, k + 1, "${list.size}本中 ${k + 1}本目")
            }
            // チャンネル：動画タブ（新しい順）
            var url = slot.url.trim().substringBefore("?").trimEnd('/')
            if (!url.endsWith("/videos")) url += "/videos"
            val (code, page) = get(url)
            notes.add("ch:$code")
            var list = emptyList<String>()
            var uploads: String? = null
            if (page != null) {
                list = ids(Regex("\"videoRenderer\":\\{\"videoId\":\"([\\w-]{11})\""), page)
                if (list.isEmpty()) list = ids(Regex("\"richItemRenderer\".{0,400}?\"videoId\":\"([\\w-]{11})\""), page)
                Regex("\"(?:externalId|channelId)\":\"UC([\\w-]{22})\"").find(page)?.let { uploads = "UU" + it.groupValues[1] }
            }
            if (list.isEmpty() && uploads != null) {
                val (rcode, rss) = get("https://www.youtube.com/feeds/videos.xml?channel_id=UC" + uploads!!.substring(2))
                notes.add("rss:$rcode")
                if (rss != null) list = ids(Regex("<yt:videoId>([\\w-]{11})</yt:videoId>"), rss)
            }
            if (list.isEmpty()) return Pick(null, uploads, null, notes.joinToString(" "))
            val k = choose(list.size, slot.mode)
            // 続きはチャンネルのアップロード一覧（新しい順）で流す
            return Pick(list[k], uploads, null, "新しい順 ${k + 1}本目")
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
