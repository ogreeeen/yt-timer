package com.ytimer.app

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri

object Prefs {
    fun sp(c: Context): SharedPreferences = c.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun playlistUrl(c: Context): String = sp(c).getString("url", "") ?: ""
    fun enabled(c: Context): Boolean = sp(c).getBoolean("enabled", false)
    fun startHour(c: Context): Int = sp(c).getInt("start", 0)
    fun endHour(c: Context): Int = sp(c).getInt("end", 23)
    fun maxMinute(c: Context): Int = sp(c).getInt("maxMin", 10)

    fun save(c: Context, url: String, enabled: Boolean, start: Int, end: Int, maxMin: Int) {
        sp(c).edit()
            .putString("url", url.trim())
            .putBoolean("enabled", enabled)
            .putInt("start", start)
            .putInt("end", end)
            .putInt("maxMin", maxMin)
            .apply()
    }

    /** URLからプレイリストID（list=…）を取り出す。IDだけ貼られた場合もそのまま使う */
    fun playlistId(c: Context): String? {
        val raw = playlistUrl(c)
        if (raw.isBlank()) return null
        if (!raw.contains("/") && !raw.contains("?")) return raw
        return try { Uri.parse(raw).getQueryParameter("list") } catch (e: Exception) { null }
    }
}

/** 次回の予約時刻（表示用） */
var Context.nextAt: Long
    get() = Prefs.sp(this).getLong("nextAt", 0L)
    set(v) { Prefs.sp(this).edit().putLong("nextAt", v).apply() }

/** 最後に再生した「時」（yyyyMMddHH）。同じ時間帯に2回鳴らさないため */
var Context.lastFiredHour: Long
    get() = Prefs.sp(this).getLong("lastHour", 0L)
    set(v) { Prefs.sp(this).edit().putLong("lastHour", v).apply() }

/** アラーム発火の印。PlayActivityが二重に開かないよう1回だけ消費する */
var Context.pendingFire: Long
    get() = Prefs.sp(this).getLong("pending", 0L)
    set(v) { Prefs.sp(this).edit().putLong("pending", v).commit() }

/** 最後の実行結果（表示用） */
var Context.lastResult: String
    get() = Prefs.sp(this).getString("lastResult", "") ?: ""
    set(v) { Prefs.sp(this).edit().putString("lastResult", v).apply() }
