package com.ytimer.app

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri

object Prefs {
    fun sp(c: Context): SharedPreferences = c.getSharedPreferences("v2", Context.MODE_PRIVATE)

    /** オン／オフ。オフの間は何があっても再生しない（手動でオンにするまで） */
    fun enabled(c: Context): Boolean = sp(c).getBoolean("enabled", false)
    fun setEnabled(c: Context, on: Boolean) { sp(c).edit().putBoolean("enabled", on).commit() }

    fun gasUrl(c: Context): String = sp(c).getString("gas", "") ?: ""
    fun token(c: Context): String = sp(c).getString("token", "") ?: ""
    fun startHour(c: Context): Int = sp(c).getInt("start", 0)
    fun endHour(c: Context): Int = sp(c).getInt("end", 23)
    fun save(c: Context, gas: String, token: String, start: Int, end: Int) {
        sp(c).edit().putString("gas", gas.trim()).putString("token", token.trim())
            .putInt("start", start).putInt("end", end).apply()
    }

    /** YouTubeの動画URLから動画IDを取り出す（watch / youtu.be / shorts / live） */
    fun videoId(url: String): String? {
        val u = url.trim()
        Regex("(?:v=|youtu\\.be/|/shorts/|/live/|/embed/)([\\w-]{11})").find(u)?.let { return it.groupValues[1] }
        return null
    }
}

/** 次回の予約時刻（表示用） */
var Context.nextAt: Long
    get() = Prefs.sp(this).getLong("nextAt", 0L)
    set(v) { Prefs.sp(this).edit().putLong("nextAt", v).apply() }

/** 最後に再生した10分枠（同じ枠で2回鳴らさない） */
var Context.lastBlock: Long
    get() = Prefs.sp(this).getLong("lastBlock", 0L)
    set(v) { Prefs.sp(this).edit().putLong("lastBlock", v).commit() }

/** アラーム発火の印。PlayActivityが二重に開かないよう1回だけ消費する */
var Context.pendingFire: Long
    get() = Prefs.sp(this).getLong("pending", 0L)
    set(v) { Prefs.sp(this).edit().putLong("pending", v).commit() }

/** 前回開いた動画（次の実行時に視聴回数を取ってシートを更新する） */
var Context.lastOpened: String
    get() = Prefs.sp(this).getString("lastOpened", "") ?: ""
    set(v) { Prefs.sp(this).edit().putString("lastOpened", v).commit() }

/** 端末側でも「今日開いたURL」を覚えておく（シートが更新できなかった時の保険） */
fun Context.openedOn(url: String): String = Prefs.sp(this).getString("day_" + url.trim(), "") ?: ""
fun Context.markOpened(url: String, day: String) { Prefs.sp(this).edit().putString("day_" + url.trim(), day).commit() }

/** 最後の実行結果（表示用） */
var Context.lastResult: String
    get() = Prefs.sp(this).getString("lastResult", "") ?: ""
    set(v) { Prefs.sp(this).edit().putString("lastResult", v).apply() }
