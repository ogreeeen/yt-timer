package com.ytimer.app

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** スプレッドシートの1行 */
data class Row(val row: Int, val url: String, val target: Long, val current: Long, val lastOpened: String) {
    val videoId: String? get() = Prefs.videoId(url)
}

/** Apps Script（Webアプリ）経由でシートを読み書きする */
object Sheet {
    data class ListResult(val today: String, val rows: List<Row>)

    private fun call(c: Context, params: Map<String, String>): JSONObject {
        val base = Prefs.gasUrl(c)
        val q = (params + ("token" to Prefs.token(c))).entries.joinToString("&") {
            it.key + "=" + URLEncoder.encode(it.value, "UTF-8")
        }
        val (code, body) = Net.get(base + (if (base.contains("?")) "&" else "?") + q, browser = false)
        if (body == null) throw RuntimeException("シートに接続できません（$code）")
        val o = try { JSONObject(body) } catch (e: Exception) { throw RuntimeException("シートの応答が読めません（デプロイ設定を確認）") }
        if (!o.optBoolean("ok")) throw RuntimeException(o.optString("error", "シートでエラー"))
        return o
    }

    fun list(c: Context): ListResult {
        val o = call(c, mapOf("action" to "list"))
        val arr = o.getJSONArray("rows")
        val rows = (0 until arr.length()).map {
            val r = arr.getJSONObject(it)
            Row(r.getInt("row"), r.getString("url"), r.optLong("target"), r.optLong("current"), r.optString("lastOpened"))
        }
        return ListResult(o.getString("today"), rows)
    }

    fun markOpened(c: Context, r: Row) { call(c, mapOf("action" to "opened", "row" to r.row.toString(), "url" to r.url)) }
    fun setCount(c: Context, row: Int, url: String, count: Long, title: String? = null) {
        val p = mutableMapOf("action" to "count", "row" to row.toString(), "url" to url, "count" to count.toString())
        if (!title.isNullOrBlank()) p["title"] = title
        call(c, p)
    }
}

object Net {
    /** GETして (ステータス, 本文)。リダイレクトは自動でたどる */
    fun get(url: String, browser: Boolean = true): Pair<Int, String?> {
        var u = url
        repeat(5) {
            val con = URL(u).openConnection() as HttpURLConnection
            try {
                con.instanceFollowRedirects = false
                con.connectTimeout = 15_000; con.readTimeout = 20_000
                if (browser) {
                    con.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36")
                    con.setRequestProperty("Accept-Language", "ja-JP,ja;q=0.9")
                    con.setRequestProperty("Cookie", "CONSENT=YES+1; SOCS=CAI")
                }
                val code = con.responseCode
                if (code in 300..399) { u = con.getHeaderField("Location") ?: return code to null; return@repeat }
                if (code != 200) return code to null
                return code to con.inputStream.bufferedReader().use { it.readText() }
            } catch (e: Exception) {
                return -1 to null
            } finally { con.disconnect() }
        }
        return -2 to null
    }

    data class Info(val count: Long?, val title: String?)

    /** YouTubeの動画ページから、今の視聴回数とタイトルを取る */
    fun videoInfo(videoId: String): Info {
        val (_, page) = get("https://www.youtube.com/watch?v=$videoId")
        if (page == null) return Info(null, null)
        val count = (Regex("\"videoDetails\":\\{.*?\"viewCount\":\"(\\d+)\"").find(page)
            ?: Regex("\"viewCount\":\"(\\d+)\"").find(page))?.groupValues?.get(1)?.toLongOrNull()
        var title: String? = Regex("\"videoDetails\":\\{.*?\"title\":\"((?:[^\"\\\\]|\\\\.)*)\"").find(page)?.groupValues?.get(1)?.let {
            try { org.json.JSONObject("{\"t\":\"$it\"}").getString("t") } catch (e: Exception) { null }
        }
        if (title.isNullOrBlank()) title = Regex("<meta name=\"title\" content=\"([^\"]*)\"").find(page)?.groupValues?.get(1)
            ?.replace("&amp;", "&")?.replace("&quot;", "\"")?.replace("&#39;", "'")?.replace("&lt;", "<")?.replace("&gt;", ">")
        return Info(count, title)
    }
    fun viewCount(videoId: String): Long? = videoInfo(videoId).count
}
