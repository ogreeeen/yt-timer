package com.ytimer.app

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.View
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

    private lateinit var urlEdit: EditText
    private lateinit var startEdit: EditText
    private lateinit var endEdit: EditText
    private lateinit var maxEdit: EditText
    private lateinit var enableSwitch: Switch
    private lateinit var statusText: TextView
    private lateinit var permBox: LinearLayout

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(40))
        }

        root.addView(label("YouTubeのプレイリストURL"))
        urlEdit = EditText(this).apply {
            hint = "https://youtube.com/playlist?list=…"
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            setText(Prefs.playlistUrl(this@MainActivity))
        }
        root.addView(urlEdit)

        root.addView(label("再生する時間帯（時）"))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        startEdit = numEdit(Prefs.startHour(this))
        endEdit = numEdit(Prefs.endHour(this))
        row.addView(startEdit); row.addView(TextView(this).apply { text = " 時 〜 "; textSize = 16f })
        row.addView(endEdit); row.addView(TextView(this).apply { text = " 時の毎時"; textSize = 16f })
        root.addView(row)

        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        maxEdit = numEdit(Prefs.maxMinute(this))
        row2.addView(TextView(this).apply { text = "0分 〜 "; textSize = 16f })
        row2.addView(maxEdit)
        row2.addView(TextView(this).apply { text = " 分のランダムな時刻に開始"; textSize = 16f })
        root.addView(row2)

        enableSwitch = Switch(this).apply {
            text = "タイマーを有効にする"
            textSize = 18f
            isChecked = Prefs.enabled(this@MainActivity)
            setPadding(0, dp(16), 0, dp(8))
        }
        root.addView(enableSwitch)

        root.addView(Button(this).apply {
            text = "保存して予約"
            setOnClickListener { saveAndSchedule() }
        })
        root.addView(Button(this).apply {
            text = "今すぐテスト再生"
            setOnClickListener {
                startActivity(
                    Intent(this@MainActivity, PlayActivity::class.java)
                        .putExtra(PlayActivity.EXTRA_MANUAL, true)
                )
            }
        })

        statusText = TextView(this).apply { textSize = 15f; setPadding(0, dp(12), 0, dp(12)) }
        root.addView(statusText)

        root.addView(label("必要な許可（すべて「OK」にしてください）"))
        permBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(permBox)

        setContentView(ScrollView(this).apply { addView(root) })

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    override fun onResume() {
        super.onResume()
        Scheduler.scheduleNext(this)
        refresh()
    }

    private fun label(t: String) = TextView(this).apply {
        text = t; textSize = 14f; setTextColor(Color.DKGRAY); setPadding(0, dp(16), 0, dp(4))
    }

    private fun numEdit(v: Int) = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_NUMBER
        setText(v.toString())
        minEms = 2
    }

    private fun saveAndSchedule() {
        val s = startEdit.text.toString().toIntOrNull()
        val e = endEdit.text.toString().toIntOrNull()
        val m = maxEdit.text.toString().toIntOrNull()
        if (s == null || e == null || s !in 0..23 || e !in 0..23) {
            toast("時間帯は0〜23で入力してください"); return
        }
        if (m == null || m !in 0..59) { toast("分は0〜59で入力してください"); return }
        Prefs.save(this, urlEdit.text.toString(), enableSwitch.isChecked, s, e, m)
        if (enableSwitch.isChecked && Prefs.playlistId(this) == null) {
            toast("URLからプレイリストIDを読み取れませんでした")
        }
        Scheduler.scheduleNext(this)
        refresh()
        toast("保存しました")
    }

    private fun refresh() {
        val fmt = SimpleDateFormat("M/d HH:mm:ss", Locale.JAPAN)
        val next = nextAt
        val sb = StringBuilder()
        sb.append(if (next > 0) "次回の再生: ${fmt.format(Date(next))}" else "次回の再生: 予約なし")
        Prefs.playlistId(this)?.let { sb.append("\nプレイリストID: $it") }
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
