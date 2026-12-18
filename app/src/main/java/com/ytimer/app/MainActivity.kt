package com.ytimer.app

import android.app.Activity
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var onSwitch: Switch
    private lateinit var gasEdit: EditText
    private lateinit var tokenEdit: EditText
    private lateinit var startEdit: EditText
    private lateinit var endEdit: EditText
    private lateinit var statusText: TextView
    private lateinit var listText: TextView
    private lateinit var permBox: LinearLayout

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(40))
        }

        // オン／オフ：切り替えた瞬間に反映。オフにすると予約もすべて消える
        onSwitch = Switch(this).apply {
            text = "自動視聴"
            textSize = 24f
            isChecked = Prefs.enabled(this@MainActivity)
            setOnCheckedChangeListener { _, on ->
                if (on && !saveSettings()) { isChecked = false; return@setOnCheckedChangeListener }
                Prefs.setEnabled(this@MainActivity, on)
                if (on) Scheduler.scheduleNext(this@MainActivity) else Scheduler.cancel(this@MainActivity)
                toast(if (on) "オンにしました" else "オフにしました。手動でオンにするまで再生しません")
                refresh()
            }
        }
        root.addView(onSwitch)
        statusText = TextView(this).apply { textSize = 15f; setPadding(0, dp(8), 0, dp(8)) }
        root.addView(statusText)

        root.addView(label("Apps ScriptのWebアプリURL"))
        gasEdit = EditText(this).apply {
            setText(Prefs.gasUrl(this@MainActivity)); textSize = 13f
            hint = "https://script.google.com/macros/s/…/exec"
            inputType = InputType.TYPE_TEXT_VARIATION_URI
        }
        root.addView(gasEdit)
        root.addView(label("合言葉（Apps Scriptの TOKEN と同じ）"))
        tokenEdit = EditText(this).apply { setText(Prefs.token(this@MainActivity)); textSize = 15f }
        root.addView(tokenEdit)

        root.addView(label("動かす時間帯（この間、10分に1回ランダムな時刻に1本開く）"))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        startEdit = numEdit(Prefs.startHour(this)); endEdit = numEdit(Prefs.endHour(this))
        row.addView(startEdit); row.addView(TextView(this).apply { text = " 時 〜 "; textSize = 16f })
        row.addView(endEdit); row.addView(TextView(this).apply { text = " 時"; textSize = 16f })
        root.addView(row)

        root.addView(Button(this).apply {
            text = "設定を保存"
            setOnClickListener { if (saveSettings()) { Scheduler.scheduleNext(this@MainActivity); refresh(); toast("保存しました") } }
        })
        root.addView(Button(this).apply {
            text = "シートを読み込んで確認"
            setOnClickListener { if (saveSettings()) checkSheet() }
        })
        listText = TextView(this).apply { textSize = 13f; setPadding(0, dp(4), 0, dp(8)) }
        root.addView(listText)
        root.addView(Button(this).apply {
            text = "今すぐ1本テスト再生（オフでも1回だけ）"
            setOnClickListener {
                if (!saveSettings()) return@setOnClickListener
                startActivity(Intent(this@MainActivity, PlayActivity::class.java).putExtra(PlayActivity.EXTRA_MANUAL, true))
            }
        })

        root.addView(label("必要な設定（赤いものを押して許可）"))
        permBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(permBox)

        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        onSwitch.isChecked = Prefs.enabled(this)
        if (Prefs.enabled(this)) Scheduler.scheduleNext(this)
        refresh()
    }

    private fun label(t: String) = TextView(this).apply {
        text = t; textSize = 14f; setTextColor(Color.DKGRAY); setPadding(0, dp(16), 0, dp(4))
    }

    private fun numEdit(v: Int) = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_NUMBER; setText(v.toString()); minEms = 2
    }

    private fun saveSettings(): Boolean {
        val s = startEdit.text.toString().toIntOrNull()
        val e = endEdit.text.toString().toIntOrNull()
        if (s == null || e == null || s !in 0..23 || e !in 0..23) { toast("時間帯は0〜23で入力してください"); return false }
        val gas = gasEdit.text.toString().trim()
        if (!gas.startsWith("https://script.google.com/")) { toast("Apps ScriptのWebアプリURLを入れてください"); return false }
        Prefs.save(this, gas, tokenEdit.text.toString(), s, e)
        return true
    }

    /** シートの中身と、それぞれが今日の対象かどうかを表示 */
    private fun checkSheet() {
        listText.text = "読み込み中…"
        Thread {
            val text = try {
                val l = Sheet.list(this)
                if (l.rows.isEmpty()) "シートにURLがありません" else l.rows.joinToString("\n") {
                    val st = when {
                        it.videoId == null -> "×URLが動画ではない"
                        it.target <= 0 -> "×目標が未記入"
                        it.current >= it.target -> "済 目標達成"
                        it.lastOpened == l.today || openedOn(it.url) == l.today -> "今日は済み"
                        else -> "○対象"
                    }
                    "${it.row}行目 $st（${"%,d".format(it.current)} / ${"%,d".format(it.target)}）"
                }
            } catch (e: Exception) { "読み込み失敗：${e.message}" }
            runOnUiThread { listText.text = text }
        }.start()
    }

    private fun refresh() {
        val fmt = SimpleDateFormat("M/d HH:mm:ss", Locale.JAPAN)
        val sb = StringBuilder()
        sb.append(if (!Prefs.enabled(this)) "オフ（手動でオンにするまで再生しません）"
                  else if (nextAt > 0) "オン　次回: ${fmt.format(Date(nextAt))}" else "オン　次回: 予約なし（時間帯・URLを確認）")
        if (lastResult.isNotEmpty()) sb.append("\n前回: $lastResult")
        statusText.text = sb.toString()

        permBox.removeAllViews()
        val pkg = Uri.parse("package:$packageName")
        val am = getSystemService(AlarmManager::class.java)
        val nm = getSystemService(NotificationManager::class.java)
        val pm = getSystemService(PowerManager::class.java)

        addPerm(
            "他のアプリの上に重ねて表示（YouTubeを自動で開くのに必須）",
            Settings.canDrawOverlays(this)
        ) { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg)) }

        if (Build.VERSION.SDK_INT >= 31) addPerm(
            "アラームとリマインダー（正確な時刻に鳴らす）",
            am.canScheduleExactAlarms()
        ) { startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg)) }

        if (Build.VERSION.SDK_INT >= 34) addPerm(
            "全画面通知（予備の起動手段）",
            nm.canUseFullScreenIntent()
        ) { startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg)) }

        addPerm("通知", nm.areNotificationsEnabled()) {
            startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            )
        }

        addPerm(
            "電池の最適化から除外（省電力で止められないように）",
            pm.isIgnoringBatteryOptimizations(packageName)
        ) { startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg)) }
    }

    private fun addPerm(name: String, ok: Boolean, open: () -> Unit) {
        val b = Button(this).apply {
            text = (if (ok) "OK  " else "要設定  ") + name
            isAllCaps = false
            setTextColor(if (ok) Color.rgb(30, 130, 60) else Color.rgb(200, 40, 40))
            setOnClickListener {
                try { open() } catch (e: Exception) {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                }
            }
        }
        permBox.addView(b)
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()
}
