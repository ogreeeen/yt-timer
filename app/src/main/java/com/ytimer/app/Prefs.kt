package com.ytimer.app

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri

/** 再生枠（毎時 startMin〜startMin+width 分のランダムな時刻に再生） */
data class Slot(
    val index: Int,
    val enabled: Boolean,
    val url: String,
    val startMin: Int,
    val width: Int,
    val mode: String,   // MODE_WEIGHTED / MODE_NEWEST5 / MODE_FIRST
)

object Prefs {
    const val SLOTS = 3
    const val MODE_WEIGHTED = "weighted"   // ランダム（上位10本を優先）
    const val MODE_NEWEST5 = "newest5"     // 新しい順の上位5本からランダム
    const val MODE_FIRST = "first"         // 1本目から
    val MODE_NAMES = linkedMapOf(
        MODE_WEIGHTED to "ランダム（上位10本ほど出やすい）",
        MODE_NEWEST5 to "新しい順の上位5本からランダム",
        MODE_FIRST to "いつも1本目から",
    )

    private val DEFAULTS = listOf(
        Slot(0, true, "https://www.youtube.com/playlist?list=PLcg2vk2IO958", 0, 5, MODE_WEIGHTED),
        Slot(1, true, "https://www.youtube.com/playlist?list=PLcylqQzqJqfQ", 20, 5, MODE_WEIGHTED),
        Slot(2, true, "https://www.youtube.com/@MitoYutaBM/videos", 40, 5, MODE_NEWEST5),
    )

    fun sp(c: Context): SharedPreferences = c.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun enabled(c: Context): Boolean = sp(c).getBoolean("enabled", false)
    fun startHour(c: Context): Int = sp(c).getInt("start", 0)
    fun endHour(c: Context): Int = sp(c).getInt("end", 23)

    fun slot(c: Context, i: Int): Slot {
        val d = DEFAULTS[i]; val s = sp(c)
        return Slot(
            i,
            s.getBoolean("s${i}_on", d.enabled),
            s.getString("s${i}_url", d.url) ?: d.url,
            s.getInt("s${i}_min", d.startMin),
            s.getInt("s${i}_w", d.width),
            s.getString("s${i}_mode", d.mode) ?: d.mode,
        )
    }
    fun slots(c: Context): List<Slot> = (0 until SLOTS).map { slot(c, it) }

    fun saveCommon(c: Context, enabled: Boolean, start: Int, end: Int) {
        sp(c).edit().putBoolean("enabled", enabled).putInt("start", start).putInt("end", end).apply()
    }
    fun saveSlot(c: Context, s: Slot) {
        sp(c).edit()
            .putBoolean("s${s.index}_on", s.enabled)
            .putString("s${s.index}_url", s.url.trim())
            .putInt("s${s.index}_min", s.startMin)
            .putInt("s${s.index}_w", s.width)
            .putString("s${s.index}_mode", s.mode)
            .apply()
    }

    /** プレイリストURLなら list=… のID。チャンネルURLなら null */
    fun playlistId(url: String): String? {
        val raw = url.trim()
        if (raw.isBlank()) return null
        if (!raw.contains("/") && !raw.contains("?")) return raw
        return try { Uri.parse(raw).getQueryParameter("list") } catch (e: Exception) { null }
    }
    fun isChannel(url: String): Boolean =
        playlistId(url) == null && (url.contains("/@") || url.contains("/channel/") || url.contains("/c/") || url.contains("/user/"))
    fun valid(url: String): Boolean = playlistId(url) != null || isChannel(url)
}

/** 次回の予約時刻と枠（表示用・発火時に使う） */
var Context.nextAt: Long
    get() = Prefs.sp(this).getLong("nextAt", 0L)
    set(v) { Prefs.sp(this).edit().putLong("nextAt", v).apply() }
var Context.nextSlot: Int
    get() = Prefs.sp(this).getInt("nextSlot", 0)
    set(v) { Prefs.sp(this).edit().putInt("nextSlot", v).commit() }

/** 枠ごとに最後に再生した「時」（yyyyMMddHH）。同じ時間に2回鳴らさないため */
fun Context.lastFired(slot: Int): Long = Prefs.sp(this).getLong("last_$slot", 0L)
fun Context.setLastFired(slot: Int, v: Long) { Prefs.sp(this).edit().putLong("last_$slot", v).commit() }

/** アラーム発火の印。PlayActivityが二重に開かないよう1回だけ消費する */
var Context.pendingFire: Long
    get() = Prefs.sp(this).getLong("pending", 0L)
    set(v) { Prefs.sp(this).edit().putLong("pending", v).commit() }
var Context.pendingSlot: Int
    get() = Prefs.sp(this).getInt("pendingSlot", 0)
    set(v) { Prefs.sp(this).edit().putInt("pendingSlot", v).commit() }

/** 最後の実行結果（表示用） */
var Context.lastResult: String
    get() = Prefs.sp(this).getString("lastResult", "") ?: ""
    set(v) { Prefs.sp(this).edit().putString("lastResult", v).apply() }
